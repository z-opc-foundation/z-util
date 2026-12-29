package com.zifang.util.db.sharding;

import com.zifang.util.db.sharding.algorithm.ComplexShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.HashModShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.HintInlineShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.HintManager;
import com.zifang.util.db.sharding.algorithm.InlineShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ModShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.RangeShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ShardingValue;
import com.zifang.util.db.sharding.config.KeyGenerateStrategyConfiguration;
import com.zifang.util.db.sharding.config.ShardingRuleConfiguration;
import com.zifang.util.db.sharding.config.ShardingStrategyConfiguration;
import com.zifang.util.db.sharding.config.TableRuleConfiguration;
import com.zifang.util.db.sharding.jdbc.ShardingBinder;
import com.zifang.util.db.sharding.jdbc.ShardingJdbcDataSource;
import com.zifang.util.db.sharding.jdbc.ShardingJdbcExecutor;
import com.zifang.util.db.sharding.keygen.KeyGenerators;
import com.zifang.util.db.sharding.merge.QueryResult;
import com.zifang.util.db.sharding.route.ShardingRouter;
import com.zifang.util.db.sharding.rule.ActualDataNode;
import com.zifang.util.db.sharding.rule.ShardingRule;
import com.zifang.util.db.sharding.sql.SqlStatement;
import com.zifang.util.db.sharding.sql.SqlStatementParser;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分库分表（ShardingSphere 风格）：SQL 解析、算法、路由改写、主键生成、广播表、Hint、
 * 结果归并（聚合/GROUP BY/ORDER BY/LIMIT/AVG）以及 JDBC 门面读写。
 */
public class ShardingJdbcTest {

    private static JdbcDataSource h2(String name) {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");
        return ds;
    }

    private static void exec(DataSource ds, String... sqls) throws Exception {
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            for (String sql : sqls) {
                st.execute(sql);
            }
        }
    }

    private static TableRuleConfiguration orderTableRule(String actualNodes) {
        return new TableRuleConfiguration("t_order")
                .actualDataNodes(actualNodes)
                .tableStrategy(ShardingStrategyConfiguration.standard("order_id", new ModShardingAlgorithm()));
    }

    // ------------------------------------------------------------------ 元数据/解析

    @Test
    public void actualDataNodesExpandsNestedRanges() {
        List<ActualDataNode> nodes = ActualDataNode.parse("t_order", "ds_${0..1}.t_order_${0..2}");
        Assertions.assertEquals(6, nodes.size());
        Assertions.assertEquals("ds_0", nodes.get(0).getDataSourceName());
        Assertions.assertEquals("t_order_0", nodes.get(0).getActualTable());
        Assertions.assertEquals("ds_1", nodes.get(5).getDataSourceName());
        Assertions.assertEquals("t_order_2", nodes.get(5).getActualTable());
        // 零填充
        List<ActualDataNode> padded = ActualDataNode.parse("t", "ds_${00..01}.t");
        Assertions.assertEquals("ds_00", padded.get(0).getDataSourceName());
        Assertions.assertEquals("ds_01", padded.get(1).getDataSourceName());
    }

    @Test
    public void parserExtractsWhereTreeAndParameters() {
        ShardingBinder binder = new ShardingBinder();
        binder.set(0, 7L);
        binder.set(1, 8L);
        binder.set(2, 9L);
        SqlStatement stmt = SqlStatementParser.parse(
                "SELECT id, SUM(amount) AS total FROM t_order WHERE (user_id = ? OR user_id = ?) AND order_id IN (?, 3) "
                        + "GROUP BY id ORDER BY id DESC LIMIT 5 OFFSET 2", binder);
        Assertions.assertTrue(stmt.isSelect());
        Assertions.assertEquals("t_order", stmt.getPrimaryTable());
        Assertions.assertTrue(stmt.hasAggregation());
        Assertions.assertTrue(stmt.hasGroupBy());
        Assertions.assertTrue(stmt.hasOrderBy());
        Assertions.assertTrue(stmt.isHasLimit());
        Assertions.assertEquals(Integer.valueOf(5), stmt.getLimit());
        Assertions.assertEquals(Integer.valueOf(2), stmt.getOffset());
        SqlStatement.Condition where = stmt.getWhere();
        Assertions.assertEquals(SqlStatement.ConditionKind.LOGICAL, where.getKind());
        Assertions.assertEquals("AND", where.getLogical());
        SqlStatement.Condition orCond = where.getChildren().get(0);
        Assertions.assertEquals("OR", orCond.getLogical());
        Assertions.assertEquals(7L, orCond.getChildren().get(0).getValues().get(0));
        Assertions.assertEquals(8L, orCond.getChildren().get(1).getValues().get(0));
        SqlStatement.Condition inCond = where.getChildren().get(1);
        Assertions.assertEquals(SqlStatement.ConditionKind.IN, inCond.getKind());
        Assertions.assertEquals(Arrays.<Object>asList(9L, 3L), inCond.getValues());
    }

    @Test
    public void parserSupportsNamedParamsAndUntouchedInsertSpans() {
        ShardingBinder binder = new ShardingBinder();
        binder.set("uid", 12L);
        SqlStatement select = SqlStatementParser.parse(
                "SELECT * FROM t_order WHERE user_id = :uid", binder);
        Assertions.assertEquals(12L, select.getWhere().getValues().get(0));

        SqlStatement insert = SqlStatementParser.parse(
                "INSERT INTO t_order (user_id, order_id, amount) VALUES (?, 2, -3.5), (4, 5, NULL)", new ShardingBinder());
        Assertions.assertTrue(insert.isInsert());
        Assertions.assertTrue(insert.isBatchInsert());
        Assertions.assertEquals(Arrays.asList("user_id", "order_id", "amount"), insert.getInsertColumns());
        Assertions.assertEquals(2, insert.getInsertValues().size());
        Assertions.assertEquals(2, insert.getInsertValueSpans().size());
        Assertions.assertEquals(SqlStatement.UNRESOLVED, insert.getInsertValues().get(0).get(0));
        Assertions.assertEquals(2L, insert.getInsertValues().get(0).get(1));
        Assertions.assertEquals(new BigDecimal("-3.5"), insert.getInsertValues().get(0).get(2));
        Assertions.assertNull(insert.getInsertValues().get(1).get(2));
    }

    // ------------------------------------------------------------------ 算法

    @Test
    public void algorithmsRouteValuesRangesAndHints() {
        List<String> tables = Arrays.asList("t_order_0", "t_order_1", "t_order_2", "t_order_3");
        ModShardingAlgorithm mod = new ModShardingAlgorithm();
        Assertions.assertEquals(Collections.singletonList("t_order_1"),
                mod.doSharding(tables, ShardingValue.ofValue("order_id", 5L)));
        // 区间保守全路由
        Assertions.assertEquals(4, mod.doSharding(tables, ShardingValue.ofRange("order_id", 1L, true, 3L, true)).size());

        HashModShardingAlgorithm hashMod = new HashModShardingAlgorithm();
        String hashTarget = hashMod.doSharding(tables, ShardingValue.ofValue("order_id", "abc")).iterator().next();
        Assertions.assertEquals("t_order_" + Math.floorMod("abc".hashCode(), 4), hashTarget);

        InlineShardingAlgorithm inline = new InlineShardingAlgorithm("t_order_${order_id % 4}");
        Assertions.assertEquals(Collections.singletonList("t_order_2"),
                inline.doSharding(tables, ShardingValue.ofValue("order_id", 6L)));

        RangeShardingAlgorithm range = new RangeShardingAlgorithm();
        java.util.Properties props = new java.util.Properties();
        props.setProperty("t_order_0.range-lower", "0");
        props.setProperty("t_order_0.range-upper", "100");
        props.setProperty("t_order_1.range-lower", "100");
        props.setProperty("t_order_1.range-upper", "200");
        range.init(props);
        Collection<String> rangeHit = range.doSharding(Arrays.asList("t_order_0", "t_order_1"),
                ShardingValue.ofValue("order_id", 150L));
        Assertions.assertEquals(Collections.singletonList("t_order_1"), new java.util.ArrayList<String>(rangeHit));
        // BETWEEN 区间与目标范围求交
        Collection<String> overlap = range.doSharding(Arrays.asList("t_order_0", "t_order_1"),
                ShardingValue.ofRange("order_id", 90L, true, 110L, true));
        Assertions.assertEquals(2, overlap.size());

        ComplexShardingAlgorithm complex = new ComplexShardingAlgorithm();
        Map<String, List<Object>> cols = new LinkedHashMap<String, List<Object>>();
        cols.put("user_id", Collections.<Object>singletonList(4L));
        cols.put("order_id", Collections.<Object>singletonList(8L));
        Collection<String> complexHit = complex.doSharding(tables, ShardingValue.ofColumns(cols));
        Assertions.assertEquals(Collections.singletonList("t_order_0"), new java.util.ArrayList<String>(complexHit));

        HintInlineShardingAlgorithm hint = new HintInlineShardingAlgorithm();
        Collection<String> hintHit = hint.doSharding(tables, Collections.<Object>singletonList("3"));
        Assertions.assertEquals(Collections.singletonList("t_order_3"), new java.util.ArrayList<String>(hintHit));
    }

    // ------------------------------------------------------------------ 路由

    @Test
    public void routerProducesShardUnitsForSelectInsertAndBroadcast() {
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0", "ds_1")
                .addTable(orderTableRule("ds_${0..1}.t_order_${0..1}")
                        .databaseStrategy(ShardingStrategyConfiguration.standard("user_id", new ModShardingAlgorithm())))
                .broadcastTables("t_dict");
        ShardingRule rule = ShardingRule.build(cfg);
        Assertions.assertTrue(rule.isBroadcastTable("t_dict"));
        Assertions.assertFalse(rule.hasTableRule("t_dict"));
        ShardingRouter router = new ShardingRouter(rule);

        // 库 = user_id % 2，表 = order_id % 2
        SqlStatement select = SqlStatementParser.parse("SELECT * FROM t_order WHERE user_id = 7 AND order_id = 3");
        List<ShardingRouter.RouteUnit> units = router.route(select, null, null);
        Assertions.assertEquals(1, units.size());
        Assertions.assertEquals("ds_1", units.get(0).getDataSourceName());
        Assertions.assertEquals("t_order_1", units.get(0).getActualTable());
        Assertions.assertTrue(units.get(0).getSql().contains("t_order_1"));

        // 无分片条件：全库全表
        SqlStatement all = SqlStatementParser.parse("SELECT * FROM t_order");
        Assertions.assertEquals(4, router.route(all, null, null).size());

        // IN 跨分片
        SqlStatement inStmt = SqlStatementParser.parse("SELECT * FROM t_order WHERE user_id = 2 AND order_id IN (0, 1)");
        Assertions.assertEquals(2, router.route(inStmt, null, null).size());

        // 广播表写入走全部数据源
        SqlStatement dictInsert = SqlStatementParser.parse("INSERT INTO t_dict (k, v) VALUES ('a', 1)");
        List<ShardingRouter.RouteUnit> dictUnits = router.route(dictInsert, null, null);
        Assertions.assertEquals(2, dictUnits.size());

        // INSERT 按分片列值路由
        SqlStatement insert = SqlStatementParser.parse(
                "INSERT INTO t_order (user_id, order_id, amount) VALUES (3, 1, 10)");
        List<ShardingRouter.RouteUnit> insertUnits = router.route(insert, null, null);
        Assertions.assertEquals(1, insertUnits.size());
        Assertions.assertEquals("ds_1", insertUnits.get(0).getDataSourceName());
        Assertions.assertEquals("t_order_1", insertUnits.get(0).getActualTable());
    }

    @Test
    public void hintRoutingOverridesSqlShardingValue() throws Exception {
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0")
                .addTable(new TableRuleConfiguration("t_order")
                        .actualDataNodes("ds_0.t_order_${0..3}")
                        .tableStrategy(ShardingStrategyConfiguration.hint(new HintInlineShardingAlgorithm())));
        ShardingRouter router = new ShardingRouter(ShardingRule.build(cfg));
        SqlStatement stmt = SqlStatementParser.parse("SELECT * FROM t_order WHERE order_id = 1");
        // 无 hint：全表
        Assertions.assertEquals(4, router.route(stmt, null, null).size());
        try (HintManager hint = HintManager.getInstance()) {
            hint.addTableShardingValue("t_order", 2);
            List<ShardingRouter.RouteUnit> units = router.route(stmt, null, null);
            Assertions.assertEquals(1, units.size());
            Assertions.assertEquals("t_order_2", units.get(0).getActualTable());
        }
        // 关闭后清理
        Assertions.assertEquals(4, router.route(stmt, null, null).size());
    }

    @Test
    public void rangeWhereRoutesOnlyOverlappingShard() {
        RangeShardingAlgorithm range = new RangeShardingAlgorithm();
        java.util.Properties props = new java.util.Properties();
        props.setProperty("t_order_0.range-lower", "0");
        props.setProperty("t_order_0.range-upper", "100");
        props.setProperty("t_order_1.range-lower", "100");
        props.setProperty("t_order_1.range-upper", "200");
        range.init(props);
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0")
                .addTable(new TableRuleConfiguration("t_order")
                        .actualDataNodes("ds_0.t_order_${0..1}")
                        .tableStrategy(ShardingStrategyConfiguration.standard("order_id", range)));
        ShardingRouter router = new ShardingRouter(ShardingRule.build(cfg));
        SqlStatement stmt = SqlStatementParser.parse(
                "SELECT * FROM t_order WHERE order_id BETWEEN 120 AND 130");
        List<ShardingRouter.RouteUnit> units = router.route(stmt, null, null);
        Assertions.assertEquals(1, units.size());
        Assertions.assertEquals("t_order_1", units.get(0).getActualTable());
    }

    // ------------------------------------------------------------------ JDBC 单库多表

    @Test
    public void tableShardingInsertQueryAggregateMergeOrderLimit() throws Exception {
        JdbcDataSource ds0 = h2("shard_single_ds0");
        exec(ds0,
                "CREATE TABLE t_order_0 (id BIGINT PRIMARY KEY, user_id BIGINT, order_id BIGINT, amount DECIMAL(10,2))",
                "CREATE TABLE t_order_1 (id BIGINT PRIMARY KEY, user_id BIGINT, order_id BIGINT, amount DECIMAL(10,2))",
                "CREATE TABLE t_order_2 (id BIGINT PRIMARY KEY, user_id BIGINT, order_id BIGINT, amount DECIMAL(10,2))",
                "CREATE TABLE t_order_3 (id BIGINT PRIMARY KEY, user_id BIGINT, order_id BIGINT, amount DECIMAL(10,2))");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0")
                .addTable(orderTableRule("ds_0.t_order_${0..3}")
                        .keyGenerateStrategy(new KeyGenerateStrategyConfiguration("id", KeyGenerators.snowflake(1))));
        ShardingJdbcDataSource sharding = new ShardingJdbcDataSource(cfg, sources);

        String insertSql = "INSERT INTO t_order (user_id, order_id, amount) VALUES (?, ?, ?)";
        insert(sharding, insertSql, 1L, 1L, "10.00");
        insert(sharding, insertSql, 1L, 5L, "20.00");
        insert(sharding, insertSql, 2L, 2L, "30.00");
        insert(sharding, insertSql, 2L, 6L, "40.00");

        // 分片落点：order_id % 4（1,5 -> t_order_1；2,6 -> t_order_2）
        Assertions.assertEquals(2L, countDirect(ds0, "SELECT COUNT(*) FROM t_order_1"));
        Assertions.assertEquals(2L, countDirect(ds0, "SELECT COUNT(*) FROM t_order_2"));
        Assertions.assertEquals(0L, countDirect(ds0, "SELECT COUNT(*) FROM t_order_0"));
        Assertions.assertEquals(0L, countDirect(ds0, "SELECT COUNT(*) FROM t_order_3"));
        // 主键已由 Snowflake 注入
        Assertions.assertEquals(0L, countDirect(ds0, "SELECT COUNT(*) FROM t_order_0 WHERE id IS NULL"));

        // 命中单个分片
        try (Connection c = sharding.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT order_id, amount FROM t_order WHERE order_id = ?")) {
            ps.setLong(1, 5L);
            try (ResultSet rs = ps.executeQuery()) {
                Assertions.assertTrue(rs.next());
                Assertions.assertEquals(5L, rs.getLong("order_id"));
                Assertions.assertEquals(new BigDecimal("20.00"), rs.getBigDecimal("amount"));
                Assertions.assertFalse(rs.next());
            }
        }

        // 无分片键：全路由 + ORDER BY + LIMIT 归并
        QueryResult ordered = sharding.query(
                "SELECT order_id, amount FROM t_order ORDER BY amount DESC LIMIT 2",
                Collections.<Integer, Object>emptyMap());
        Assertions.assertEquals(2, ordered.rowCount());
        Assertions.assertEquals(new BigDecimal("40.00"), ordered.getRows().get(0).get(1));
        Assertions.assertEquals(new BigDecimal("30.00"), ordered.getRows().get(1).get(1));

        // 聚合跨分片归并
        QueryResult agg = sharding.query(
                "SELECT COUNT(*) AS cnt, SUM(amount) AS total, AVG(amount) AS avg_amount, "
                        + "MIN(amount) AS min_amount, MAX(amount) AS max_amount FROM t_order",
                Collections.<Integer, Object>emptyMap());
        Assertions.assertEquals(1, agg.rowCount());
        Assertions.assertEquals(4L, agg.getRows().get(0).get(0));
        Assertions.assertEquals(0, new BigDecimal("100.00").compareTo(new BigDecimal(agg.getRows().get(0).get(1).toString())));
        Assertions.assertEquals(0, new BigDecimal("25").compareTo(new BigDecimal(agg.getRows().get(0).get(2).toString())));
        Assertions.assertEquals(0, new BigDecimal("10.00").compareTo(new BigDecimal(agg.getRows().get(0).get(3).toString())));
        Assertions.assertEquals(0, new BigDecimal("40.00").compareTo(new BigDecimal(agg.getRows().get(0).get(4).toString())));

        // GROUP BY 跨分片归并
        QueryResult grouped = sharding.query(
                "SELECT user_id, COUNT(*) AS cnt, SUM(amount) AS total FROM t_order GROUP BY user_id ORDER BY user_id",
                Collections.<Integer, Object>emptyMap());
        Assertions.assertEquals(2, grouped.rowCount());
        Assertions.assertEquals(1L, grouped.getRows().get(0).get(0));
        Assertions.assertEquals(2L, grouped.getRows().get(0).get(1));
        Assertions.assertEquals(0, new BigDecimal("30.00").compareTo(new BigDecimal(grouped.getRows().get(0).get(2).toString())));
        Assertions.assertEquals(2L, grouped.getRows().get(1).get(0));
        Assertions.assertEquals(2L, grouped.getRows().get(1).get(1));
        Assertions.assertEquals(0, new BigDecimal("70.00").compareTo(new BigDecimal(grouped.getRows().get(1).get(2).toString())));

        // UPDATE / DELETE 按分片键路由
        try (Connection c = sharding.getConnection();
             PreparedStatement ps = c.prepareStatement("UPDATE t_order SET amount = ? WHERE order_id = ?")) {
            ps.setBigDecimal(1, new BigDecimal("55.50"));
            ps.setLong(2, 6L);
            Assertions.assertEquals(1, ps.executeUpdate());
        }
        try (Connection c = sharding.getConnection();
             PreparedStatement ps = c.prepareStatement("DELETE FROM t_order WHERE order_id = ?")) {
            ps.setLong(1, 1L);
            Assertions.assertEquals(1, ps.executeUpdate());
        }
        Assertions.assertEquals(0L, countDirect(ds0, "SELECT COUNT(*) FROM t_order_1 WHERE order_id = 1"));
        Assertions.assertEquals(1L, countDirect(ds0, "SELECT COUNT(*) FROM t_order_1"));
        Assertions.assertEquals(0, new BigDecimal("55.50")
                .compareTo(querySingleDecimal(ds0, "SELECT amount FROM t_order_2 WHERE order_id = 6")));
    }

    // ------------------------------------------------------------------ JDBC 分库分表 + 广播表

    @Test
    public void databaseAndTableShardingWithBroadcastTable() throws Exception {
        JdbcDataSource ds0 = h2("shard_db0");
        JdbcDataSource ds1 = h2("shard_db1");
        for (JdbcDataSource ds : Arrays.asList(ds0, ds1)) {
            exec(ds,
                    "CREATE TABLE t_order_0 (id VARCHAR(64) PRIMARY KEY, user_id BIGINT, order_id BIGINT, amount INT)",
                    "CREATE TABLE t_order_1 (id VARCHAR(64) PRIMARY KEY, user_id BIGINT, order_id BIGINT, amount INT)",
                    "CREATE TABLE t_dict (k VARCHAR(32) PRIMARY KEY, v VARCHAR(32))");
        }
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        sources.put("ds_1", ds1);
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0", "ds_1")
                .addTable(new TableRuleConfiguration("t_order")
                        .actualDataNodes("ds_${0..1}.t_order_${0..1}")
                        .databaseStrategy(ShardingStrategyConfiguration.standard("user_id", new ModShardingAlgorithm()))
                        .tableStrategy(ShardingStrategyConfiguration.standard("order_id", new ModShardingAlgorithm()))
                        .keyGenerateStrategy(new KeyGenerateStrategyConfiguration("id", KeyGenerators.uuid())))
                .broadcastTables("t_dict");
        ShardingJdbcDataSource sharding = new ShardingJdbcDataSource(cfg, sources);

        // 广播表写入两个库
        try (Connection c = sharding.getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO t_dict (k, v) VALUES (?, ?)")) {
            ps.setString(1, "level");
            ps.setString(2, "gold");
            // 两个物理库各受影响 1 行
            Assertions.assertEquals(2, ps.executeUpdate());
        }
        Assertions.assertEquals(1L, countDirect(ds0, "SELECT COUNT(*) FROM t_dict"));
        Assertions.assertEquals(1L, countDirect(ds1, "SELECT COUNT(*) FROM t_dict"));

        // 分库分表写入：user_id=7→ds_1，order_id=3→t_order_1
        try (Connection c = sharding.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO t_order (user_id, order_id, amount) VALUES (?, ?, ?)")) {
            ps.setLong(1, 7L);
            ps.setLong(2, 3L);
            ps.setInt(3, 100);
            Assertions.assertEquals(1, ps.executeUpdate());
            ps.setLong(1, 2L);
            ps.setLong(2, 2L);
            ps.setInt(3, 200);
            Assertions.assertEquals(1, ps.executeUpdate());
        }
        Assertions.assertEquals(1L, countDirect(ds1, "SELECT COUNT(*) FROM t_order_1"));
        Assertions.assertEquals(1L, countDirect(ds0, "SELECT COUNT(*) FROM t_order_0"));

        // 单分片精确查询
        QueryResult one = sharding.query(
                "SELECT user_id, order_id, amount FROM t_order WHERE user_id = ? AND order_id = ?",
                map(0, 7L, 1, 3L));
        Assertions.assertEquals(1, one.rowCount());
        Assertions.assertEquals(100, ((Number) one.getRows().get(0).get(2)).intValue());

        // 跨库聚合
        QueryResult sum = sharding.query(
                "SELECT COUNT(*) AS cnt, SUM(amount) AS total FROM t_order",
                Collections.<Integer, Object>emptyMap());
        Assertions.assertEquals(2L, sum.getRows().get(0).get(0));
        Assertions.assertEquals(300L, ((Number) sum.getRows().get(0).get(1)).longValue());
    }

    // ------------------------------------------------------------------ 执行器直调

    @Test
    public void executorSupportsDirectQueryAndUpdate() throws Exception {
        JdbcDataSource ds0 = h2("shard_exec_ds0");
        exec(ds0,
                "CREATE TABLE t_item_0 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))",
                "CREATE TABLE t_item_1 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0")
                .addTable(new TableRuleConfiguration("t_item")
                        .actualDataNodes("ds_0.t_item_${0..1}")
                        .tableStrategy(ShardingStrategyConfiguration.standard("item_id", new ModShardingAlgorithm())));
        ShardingJdbcExecutor executor = new ShardingJdbcExecutor(ShardingRule.build(cfg), sources);
        ShardingBinder insertBinder = new ShardingBinder();
        insertBinder.set(0, 1L);
        insertBinder.set(1, 11L);
        insertBinder.set(2, "a");
        Assertions.assertEquals(1, executor.executeUpdate(
                "INSERT INTO t_item (id, item_id, name) VALUES (?, ?, ?)", insertBinder));

        ShardingBinder selectBinder = new ShardingBinder();
        selectBinder.set(0, 11L);
        QueryResult result = executor.executeQuery(
                "SELECT name FROM t_item WHERE item_id = ?", selectBinder);
        Assertions.assertEquals(1, result.rowCount());
        Assertions.assertEquals("a", result.getRows().get(0).get(0));
        Assertions.assertEquals(1L, countDirect(ds0, "SELECT COUNT(*) FROM t_item_1"));
    }

    // ------------------------------------------------------------------ 辅助

    private static Map<Integer, Object> map(Object... kv) {
        Map<Integer, Object> map = new LinkedHashMap<Integer, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put((Integer) kv[i], kv[i + 1]);
        }
        return map;
    }

    private static void insert(ShardingJdbcDataSource sharding, String sql, long userId, long orderId, String amount)
            throws Exception {
        try (Connection c = sharding.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.setLong(2, orderId);
            ps.setBigDecimal(3, amount == null ? null : new BigDecimal(amount));
            ps.executeUpdate();
        }
    }

    private static long countDirect(DataSource ds, String sql) throws Exception {
        try (Connection c = ds.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            Assertions.assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private static BigDecimal querySingleDecimal(DataSource ds, String sql) throws Exception {
        try (Connection c = ds.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            Assertions.assertTrue(rs.next());
            return rs.getBigDecimal(1);
        }
    }
}
