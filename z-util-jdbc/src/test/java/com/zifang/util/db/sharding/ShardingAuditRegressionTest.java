package com.zifang.util.db.sharding;

import com.zifang.util.db.sharding.ShardingException;
import com.zifang.util.db.sharding.algorithm.ModShardingAlgorithm;
import com.zifang.util.db.sharding.config.ShardingRuleConfiguration;
import com.zifang.util.db.sharding.config.ShardingStrategyConfiguration;
import com.zifang.util.db.sharding.config.TableRuleConfiguration;
import com.zifang.util.db.sharding.jdbc.ShardingBinder;
import com.zifang.util.db.sharding.jdbc.ShardingJdbcDataSource;
import com.zifang.util.db.sharding.jdbc.ShardingJdbcExecutor;
import com.zifang.util.db.sharding.merge.QueryResult;
import com.zifang.util.db.sharding.merge.ResultMerger;
import com.zifang.util.db.sharding.route.ShardingRouter;
import com.zifang.util.db.sharding.rule.ActualDataNode;
import com.zifang.util.db.sharding.rule.ShardingRule;
import com.zifang.util.db.sharding.sql.SqlStatement;
import com.zifang.util.db.sharding.sql.SqlStatementParser;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 审计 P1 10/11/12/15 回归：分页下推、单分片分页、MERGE 聚合与 GROUP BY 表达式、
 * 命名参数、未知数据源、setNull/setXxx/batch、JOIN 表引用、schema INSERT、子查询扫描。
 */
public class ShardingAuditRegressionTest {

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

    private static ShardingRule shardingRule(String nodes, boolean broadcast) {
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration().dataSourceNames("ds_0");
        cfg.addTable(new TableRuleConfiguration("t_item")
                .actualDataNodes(nodes)
                .tableStrategy(ShardingStrategyConfiguration.standard("item_id", new ModShardingAlgorithm())));
        if (broadcast) {
            cfg.broadcastTables("t_dict");
        }
        return ShardingRule.build(cfg);
    }

    @Test
    public void limitOffsetPushedDownForMultiShardAndAppliedOnce() throws Exception {
        JdbcDataSource ds0 = h2("audit_limit_multi");
        exec(ds0,
                "CREATE TABLE t_item_0 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))",
                "CREATE TABLE t_item_1 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingRule rule = shardingRule("ds_0.t_item_${0..1}", false);
        ShardingJdbcExecutor executor = new ShardingJdbcExecutor(rule, sources);
        for (int i = 1; i <= 10; i++) {
            ShardingBinder b = new ShardingBinder();
            b.set(0, (long) i).set(1, (long) i).set(2, "n" + i);
            executor.executeUpdate("INSERT INTO t_item (id, item_id, name) VALUES (?, ?, ?)", b);
        }
        ShardingBinder q = new ShardingBinder();
        q.set(0, 3);
        q.set(1, 2);
        QueryResult result = executor.executeQuery(
                "SELECT id FROM t_item ORDER BY id LIMIT ? OFFSET ?", q);
        Assertions.assertEquals(3, result.rowCount());
        Assertions.assertEquals(Arrays.<Object>asList(3L), result.getRows().get(0));
        Assertions.assertEquals(Arrays.<Object>asList(4L), result.getRows().get(1));
        Assertions.assertEquals(Arrays.<Object>asList(5L), result.getRows().get(2));

        // 路由层检查：多分片 SQL 被改写为 LIMIT offset+limit
        ShardingRouter router = new ShardingRouter(rule);
        SqlStatement stmt = SqlStatementParser.parse(
                "SELECT * FROM t_item WHERE item_id IN (1, 2) ORDER BY id LIMIT 3 OFFSET 2", new ShardingBinder());
        List<ShardingRouter.RouteUnit> units = router.route(stmt, null, null);
        Assertions.assertEquals(2, units.size());
        for (ShardingRouter.RouteUnit u : units) {
            Assertions.assertTrue(u.getSql().contains("LIMIT 5"), u.getSql());
            Assertions.assertFalse(u.getSql().toUpperCase().contains("OFFSET"), u.getSql());
        }
    }

    @Test
    public void singleShardLimitOffsetIsNotTruncatedTwice() throws Exception {
        JdbcDataSource ds0 = h2("audit_limit_single");
        exec(ds0, "CREATE TABLE t_item_0 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingJdbcExecutor executor = new ShardingJdbcExecutor(shardingRule("ds_0.t_item_0", false), sources);
        for (int i = 1; i <= 10; i++) {
            ShardingBinder b = new ShardingBinder();
            b.set(0, (long) i).set(1, (long) i).set(2, "n" + i);
            executor.executeUpdate("INSERT INTO t_item (id, item_id, name) VALUES (?, ?, ?)", b);
        }
        QueryResult result = executor.executeQuery(
                "SELECT id FROM t_item ORDER BY id LIMIT 3 OFFSET 5", new ShardingBinder());
        Assertions.assertEquals(3, result.rowCount(), "单分片不得在归并阶段再次 OFFSET 造成空集");
        Assertions.assertEquals(Arrays.<Object>asList(6L), result.getRows().get(0));
        Assertions.assertEquals(Arrays.<Object>asList(7L), result.getRows().get(1));
        Assertions.assertEquals(Arrays.<Object>asList(8L), result.getRows().get(2));
    }

    @Test
    public void namedParametersAreConvertedAndBound() throws Exception {
        JdbcDataSource ds0 = h2("audit_named_params");
        exec(ds0,
                "CREATE TABLE t_item_0 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))",
                "CREATE TABLE t_item_1 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingJdbcExecutor executor = new ShardingJdbcExecutor(
                shardingRule("ds_0.t_item_${0..1}", false), sources);
        ShardingBinder insert = new ShardingBinder();
        insert.set(0, 1L).set(1, 2L).set(2, "named");
        executor.executeUpdate("INSERT INTO t_item (id, item_id, name) VALUES (?, ?, ?)", insert);

        ShardingBinder query = new ShardingBinder();
        query.set("iid", 2L);
        query.set("nm", "named");
        QueryResult result = executor.executeQuery(
                "SELECT name FROM t_item WHERE item_id = :iid AND name = :nm", query);
        Assertions.assertEquals(1, result.rowCount());
        Assertions.assertEquals("named", result.getRows().get(0).get(0));

        Assertions.assertThrows(SQLException.class, () -> executor.executeQuery(
                "SELECT name FROM t_item WHERE item_id = :missing", new ShardingBinder()));
    }

    @Test
    public void unknownDataSourceThrowsInsteadOfSilentFallback() throws Exception {
        JdbcDataSource ds0 = h2("audit_unknown_ds");
        exec(ds0, "CREATE TABLE t_item_0 (id BIGINT PRIMARY KEY, item_id BIGINT)");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration().dataSourceNames("ds_missing");
        cfg.addTable(new TableRuleConfiguration("t_item")
                .actualDataNodes("ds_missing.t_item_0")
                .tableStrategy(ShardingStrategyConfiguration.standard("item_id", new ModShardingAlgorithm())));
        ShardingJdbcExecutor executor = new ShardingJdbcExecutor(ShardingRule.build(cfg), sources);
        Assertions.assertThrows(ShardingException.class, () -> executor.executeQuery(
                "SELECT * FROM t_item", new ShardingBinder()));
    }

    @Test
    public void jdbcSettersAndBatchOperationsAreSupported() throws Exception {
        JdbcDataSource ds0 = h2("audit_jdbc_set_batch");
        exec(ds0, "CREATE TABLE t_item_0 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32), "
                + "payload VARBINARY(32), created TIME)");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingJdbcDataSource sharding = new ShardingJdbcDataSource(
                shardingRule("ds_0.t_item_0", false), sources);

        try (Connection c = sharding.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO t_item (id, item_id, name, payload, created) VALUES (?, ?, ?, ?, ?)")) {
            ps.setLong(1, 1L);
            ps.setLong(2, 1L);
            ps.setNull(3, Types.VARCHAR);
            ps.setBytes(4, new byte[]{1, 2, 3});
            ps.setTime(5, Time.valueOf("12:34:56"));
            Assertions.assertEquals(1, ps.executeUpdate());
        }
        try (Connection raw = ds0.getConnection(); Statement st = raw.createStatement();
             ResultSet rs = st.executeQuery("SELECT name, payload, created FROM t_item_0 WHERE id = 1")) {
            Assertions.assertTrue(rs.next());
            Assertions.assertNull(rs.getString("name"), "setNull 不应把 sqlType 整数当作值绑定");
            Assertions.assertEquals(3, rs.getBytes("payload").length);
            Assertions.assertNotNull(rs.getTime("created"));
        }

        try (Connection c = sharding.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO t_item (id, item_id, name) VALUES (?, ?, ?)")) {
            ps.setLong(1, 2L);
            ps.setLong(2, 2L);
            ps.setString(3, "b1");
            ps.addBatch();
            ps.setLong(1, 3L);
            ps.setLong(2, 3L);
            ps.setString(3, "b2");
            ps.addBatch();
            int[] counts = ps.executeBatch();
            Assertions.assertArrayEquals(new int[]{1, 1}, counts);
        }
        try (Connection raw = ds0.getConnection(); Statement st = raw.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM t_item_0 WHERE id IN (2, 3)")) {
            Assertions.assertTrue(rs.next());
            Assertions.assertEquals(2L, rs.getLong(1));
        }

        try (Connection c = sharding.getConnection(); Statement st = c.createStatement()) {
            st.addBatch("UPDATE t_item SET name = 'u1' WHERE item_id = 2");
            st.addBatch("UPDATE t_item SET name = 'u2' WHERE item_id = 3");
            int[] counts = st.executeBatch();
            Assertions.assertArrayEquals(new int[]{1, 1}, counts);
        }
        try (Connection raw = ds0.getConnection(); Statement st = raw.createStatement();
             ResultSet rs = st.executeQuery("SELECT name FROM t_item_0 WHERE id = 3")) {
            Assertions.assertTrue(rs.next());
            Assertions.assertEquals("u2", rs.getString(1));
        }
    }

    @Test
    public void parserHandlesJoinRefsSchemaInsertSubqueryAndLimitParams() {
        SqlStatement join = SqlStatementParser.parse(
                "SELECT * FROM t_item i JOIN t_user u ON i.item_id = u.id WHERE i.item_id = 1");
        List<String> joinTables = new ArrayList<String>();
        for (SqlStatement.TableRef ref : join.getTableRefs()) {
            joinTables.add(ref.getTableName());
        }
        Assertions.assertEquals(Arrays.asList("t_item", "t_user"), joinTables);

        SqlStatement insert = SqlStatementParser.parse(
                "INSERT INTO app.t_item (id, item_id) VALUES (1, 2)", new ShardingBinder());
        Assertions.assertEquals("t_item", insert.getPrimaryTable());
        Assertions.assertEquals(1, insert.getTableRefs().size());
        Assertions.assertEquals("t_item", insert.getTableRefs().get(0).getTableName());
        Assertions.assertEquals(2, insert.getInsertValues().get(0).size());
        Assertions.assertEquals(1L, ((Number) insert.getInsertValues().get(0).get(0)).longValue());
        Assertions.assertEquals(2L, ((Number) insert.getInsertValues().get(0).get(1)).longValue());

        SqlStatement sub = SqlStatementParser.parse(
                "SELECT * FROM t_item WHERE item_id IN (SELECT item_id FROM t_item WHERE item_id = 2) AND id = 3",
                new ShardingBinder());
        Assertions.assertTrue(sub.isHasSubqueryInWhere());

        ShardingBinder limitBinder = new ShardingBinder();
        limitBinder.set(0, 5);
        limitBinder.set(1, 2);
        SqlStatement limit = SqlStatementParser.parse(
                "SELECT * FROM t_item LIMIT ? OFFSET ?", limitBinder);
        Assertions.assertTrue(limit.isHasLimit());
        Assertions.assertEquals(Integer.valueOf(5), limit.getLimit());
        Assertions.assertEquals(Integer.valueOf(2), limit.getOffset());
    }

    @Test
    public void resultMergerHandlesAvgDistinctGroupByExpressionDistinctAggregatesAndGroupConcat() {
        SqlStatement avg = SqlStatementParser.parse("SELECT AVG(DISTINCT amount) AS a FROM t_item",
                new ShardingBinder());
        QueryResult one = new QueryResult(Collections.singletonList("A"),
                Collections.singletonList(Collections.<Object>singletonList(10)));
        QueryResult two = new QueryResult(Collections.singletonList("A"),
                Collections.singletonList(Collections.<Object>singletonList(20)));
        Assertions.assertEquals(10, ResultMerger.merge(avg, Collections.singletonList(one)).getRows().get(0).get(0));
        Assertions.assertThrows(ShardingException.class,
                () -> ResultMerger.merge(avg, Arrays.asList(one, two)),
                "多分片 AVG(DISTINCT) 无法精确归并时必须显式报错");

        SqlStatement countDistinct = SqlStatementParser.parse("SELECT COUNT(DISTINCT amount) FROM t_item",
                new ShardingBinder());
        QueryResult c1 = new QueryResult(Collections.singletonList("C"),
                Collections.singletonList(Collections.<Object>singletonList(2L)));
        QueryResult c2 = new QueryResult(Collections.singletonList("C"),
                Collections.singletonList(Collections.<Object>singletonList(3L)));
        Assertions.assertEquals(2L, ResultMerger.merge(countDistinct, Collections.singletonList(c1))
                .getRows().get(0).get(0));
        Assertions.assertThrows(ShardingException.class,
                () -> ResultMerger.merge(countDistinct, Arrays.asList(c1, c2)));

        SqlStatement concat = SqlStatementParser.parse("SELECT GROUP_CONCAT(name) FROM t_item",
                new ShardingBinder());
        QueryResult g1 = new QueryResult(Collections.singletonList("G"),
                Collections.singletonList(Collections.<Object>singletonList("a,b")));
        QueryResult g2 = new QueryResult(Collections.singletonList("G"),
                Collections.singletonList(Collections.<Object>singletonList("c")));
        Assertions.assertEquals("a,b,c",
                ResultMerger.merge(concat, Arrays.asList(g1, g2)).getRows().get(0).get(0));
        SqlStatement concatDistinct = SqlStatementParser.parse(
                "SELECT GROUP_CONCAT(DISTINCT name) FROM t_item", new ShardingBinder());
        QueryResult d1 = new QueryResult(Collections.singletonList("G"),
                Collections.singletonList(Collections.<Object>singletonList("a,b")));
        QueryResult d2 = new QueryResult(Collections.singletonList("G"),
                Collections.singletonList(Collections.<Object>singletonList("b,c")));
        Assertions.assertEquals("a,b,c",
                ResultMerger.merge(concatDistinct, Arrays.asList(d1, d2)).getRows().get(0).get(0));

        SqlStatement groupExpr = SqlStatementParser.parse(
                "SELECT DATE(created_at) AS d, COUNT(*) AS c FROM t_item GROUP BY DATE(created_at)",
                new ShardingBinder());
        QueryResult gr1 = new QueryResult(Arrays.asList("D", "C"),
                Arrays.<List<Object>>asList(Arrays.<Object>asList("2024-01-01", 2L),
                        Arrays.<Object>asList("2024-01-02", 1L)));
        QueryResult gr2 = new QueryResult(Arrays.asList("D", "C"),
                Collections.<List<Object>>singletonList(Arrays.<Object>asList("2024-01-01", 3L)));
        QueryResult merged = ResultMerger.merge(groupExpr, Arrays.asList(gr1, gr2));
        Assertions.assertEquals(2, merged.rowCount());
        Assertions.assertEquals("2024-01-01", merged.getRows().get(0).get(0));
        Assertions.assertEquals(5L, merged.getRows().get(0).get(1));
        Assertions.assertEquals("2024-01-02", merged.getRows().get(1).get(0));
        Assertions.assertEquals(1L, merged.getRows().get(1).get(1));
    }

    @Test
    public void routerLiteralAndCommentPreservationAndZeroPadRule() {
        com.zifang.util.db.routing.ShardingTableRouter router =
                new com.zifang.util.db.routing.ShardingTableRouter(4);
        String sql = "SELECT * FROM t_order WHERE note = 't_order' /* t_order */ -- t_order\n AND x = \"t_order\"";
        String rewritten = router.rewrite(sql, "t_order", 1);
        Assertions.assertEquals("SELECT * FROM t_order_1 WHERE note = 't_order' /* t_order */ -- t_order\n"
                + " AND x = \"t_order\"", rewritten);

        List<ActualDataNode> nodes = ActualDataNode.parse("t", "ds_${0..10}.t");
        Assertions.assertEquals("ds_0", nodes.get(0).getDataSourceName());
        Assertions.assertEquals("ds_10", nodes.get(10).getDataSourceName());
        Assertions.assertFalse(nodes.get(10).getDataSourceName().equals("ds_010"));
        List<ActualDataNode> padded = ActualDataNode.parse("t", "ds_${00..10}.t");
        Assertions.assertEquals("ds_00", padded.get(0).getDataSourceName());
        Assertions.assertEquals("ds_10", padded.get(10).getDataSourceName());
    }
}
