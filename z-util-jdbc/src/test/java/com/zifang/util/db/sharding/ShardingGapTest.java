package com.zifang.util.db.sharding;

import com.zifang.util.db.sharding.algorithm.HashModShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ModShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ShardingValue;
import com.zifang.util.db.sharding.config.KeyGenerateStrategyConfiguration;
import com.zifang.util.db.sharding.config.ShardingRuleConfiguration;
import com.zifang.util.db.sharding.config.ShardingStrategyConfiguration;
import com.zifang.util.db.sharding.config.TableRuleConfiguration;
import com.zifang.util.db.sharding.jdbc.ShardingBinder;
import com.zifang.util.db.sharding.jdbc.ShardingJdbcDataSource;
import com.zifang.util.db.sharding.jdbc.ShardingJdbcExecutor;
import com.zifang.util.db.sharding.keygen.KeyGenerators;
import com.zifang.util.db.sharding.rewrite.SqlRewriter;
import com.zifang.util.db.sharding.rule.ShardingRule;
import com.zifang.util.db.sharding.sql.SqlStatement;
import com.zifang.util.db.sharding.sql.SqlStatementParser;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ParameterMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 分片补齐项：无列清单 INSERT 主键注入、执行器 DML 路由/不支持语句报错、
 * HASH_MOD 区间路由、DataSource 元信息与客户端信息。
 */
public class ShardingGapTest {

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

    private static long countDirect(DataSource ds, String sql) throws Exception {
        try (Connection c = ds.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            Assertions.assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    @Test
    public void sqlRewriterInjectsGeneratedKeyWithoutColumnListUsingMetadata() {
        SqlStatement insert = SqlStatementParser.parse(
                "INSERT INTO t_order VALUES (1, 100, 5)", new ShardingBinder());
        String rewritten = SqlRewriter.injectGeneratedKey(insert, "id", 999L,
                Arrays.asList("id", "user_id", "order_id", "amount"));
        Assertions.assertEquals(
                "INSERT INTO t_order (user_id, order_id, amount, id) VALUES (1, 100, 5, 999)",
                rewritten);

        SqlStatement batch = SqlStatementParser.parse(
                "INSERT INTO t_order VALUES (1, 100, 5), (2, 200, 6)", new ShardingBinder());
        String rewrittenBatch = SqlRewriter.injectGeneratedKey(batch, "id", 999L,
                Arrays.asList("id", "user_id", "order_id", "amount"));
        Assertions.assertEquals(
                "INSERT INTO t_order (user_id, order_id, amount, id) VALUES (1, 100, 5, 999), (2, 200, 6, 999)",
                rewrittenBatch);

        // 主键位于元数据中间时，VALUES 数量 = 列数 - 1：按元数据非主键顺序补全列清单并在末尾追加主键值
        SqlStatement middleKey = SqlStatementParser.parse(
                "INSERT INTO t_order VALUES (10, 20)", new ShardingBinder());
        String rewrittenMiddle = SqlRewriter.injectGeneratedKey(middleKey, "id", "abc",
                Arrays.asList("user_id", "id", "amount"));
        Assertions.assertEquals(
                "INSERT INTO t_order (user_id, amount, id) VALUES (10, 20, 'abc')",
                rewrittenMiddle);

        // VALUES 数量 = 列数且主键位置为 NULL：补列清单并把 NULL 替换成生成主键
        SqlStatement withNullKey = SqlStatementParser.parse(
                "INSERT INTO t_order VALUES (NULL, 7, 10)", new ShardingBinder());
        String rewrittenNull = SqlRewriter.injectGeneratedKey(withNullKey, "id", 999L,
                Arrays.asList("id", "user_id", "amount"));
        Assertions.assertEquals(
                "INSERT INTO t_order (id, user_id, amount) VALUES (999, 7, 10)",
                rewrittenNull);

        // 主键位置为占位符：保持 ? 数量与位置不变，仅补全列清单
        SqlStatement withPlaceholder = SqlStatementParser.parse(
                "INSERT INTO t_order VALUES (?, ?, ?)", new ShardingBinder());
        String rewrittenPlaceholder = SqlRewriter.injectGeneratedKey(withPlaceholder, "id", 999L,
                Arrays.asList("id", "user_id", "amount"));
        Assertions.assertEquals(
                "INSERT INTO t_order (id, user_id, amount) VALUES (?, ?, ?)",
                rewrittenPlaceholder);
    }

    @Test
    public void sqlRewriterReportsMissingMetadataAndMismatchedValues() {
        SqlStatement noColumn = SqlStatementParser.parse(
                "INSERT INTO t_order VALUES (1, 2)", new ShardingBinder());
        ShardingException noMeta = Assertions.assertThrows(ShardingException.class,
                () -> SqlRewriter.injectGeneratedKey(noColumn, "id", 1L));
        Assertions.assertTrue(noMeta.getMessage().contains("元数据"));
        Assertions.assertTrue(noMeta.getMessage().contains("t_order"));

        ShardingException noKey = Assertions.assertThrows(ShardingException.class,
                () -> SqlRewriter.injectGeneratedKey(noColumn, "id", 1L,
                        Arrays.asList("user_id", "amount")));
        Assertions.assertTrue(noKey.getMessage().contains("未找到主键列"));

        SqlStatement mismatch = SqlStatementParser.parse(
                "INSERT INTO t_order VALUES (1)", new ShardingBinder());
        ShardingException mismatchEx = Assertions.assertThrows(ShardingException.class,
                () -> SqlRewriter.injectGeneratedKey(mismatch, "id", 1L,
                        Arrays.asList("id", "user_id", "amount")));
        Assertions.assertTrue(mismatchEx.getMessage().contains("VALUES"));
    }

    @Test
    public void executorRoutesNoColumnInsertAndRejectsUnsupportedStatements() throws Exception {
        JdbcDataSource ds0 = h2("gap_exec_ds0");
        exec(ds0,
                "CREATE TABLE t_item_0 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))",
                "CREATE TABLE t_item_1 (id BIGINT PRIMARY KEY, item_id BIGINT, name VARCHAR(32))");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0")
                .addTable(new TableRuleConfiguration("t_item")
                        .actualDataNodes("ds_0.t_item_${0..1}")
                        .tableStrategy(ShardingStrategyConfiguration.standard("item_id", new ModShardingAlgorithm()))
                        .keyGenerateStrategy(new KeyGenerateStrategyConfiguration("id", KeyGenerators.snowflake(1))));
        ShardingJdbcExecutor executor = new ShardingJdbcExecutor(ShardingRule.build(cfg), sources);

        // 无列清单 + LIMIT/FETCH 等不支持语句报错需具体可定位
        ShardingException unsupported = Assertions.assertThrows(ShardingException.class,
                () -> executor.executeUpdate("SELECT * FROM t_item WHERE item_id = 1", new ShardingBinder()));
        Assertions.assertTrue(unsupported.getMessage().contains("不支持的分片写语句"));
        Assertions.assertTrue(unsupported.getMessage().contains("SELECT * FROM t_item"));

        // 无列清单字面量 INSERT：按元数据补列、注入主键，并按 item_id 路由
        int affected = executor.executeUpdate(
                "INSERT INTO t_item VALUES (NULL, 10, 'literal')", new ShardingBinder());
        Assertions.assertEquals(1, affected);
        Assertions.assertEquals(1L, countDirect(ds0, "SELECT COUNT(*) FROM t_item_0 WHERE item_id = 10"));
        Assertions.assertEquals(1L, countDirect(ds0, "SELECT COUNT(*) FROM t_item_0 WHERE id IS NOT NULL"));
        Assertions.assertEquals(0L, countDirect(ds0, "SELECT COUNT(*) FROM t_item_1"));

        // 无列清单占位符 INSERT：仍能按 binder 值路由
        ShardingBinder binder = new ShardingBinder();
        binder.set(0, 2L);
        binder.set(1, 11L);
        binder.set(2, "placeholder");
        Assertions.assertEquals(1, executor.executeUpdate(
                "INSERT INTO t_item VALUES (?, ?, ?)", binder));
        Assertions.assertEquals(1L, countDirect(ds0, "SELECT COUNT(*) FROM t_item_1 WHERE item_id = 11"));

        // 普通 UPDATE / DELETE 路由
        ShardingBinder updateBinder = new ShardingBinder();
        updateBinder.set(0, "updated");
        updateBinder.set(1, 11L);
        Assertions.assertEquals(1, executor.executeUpdate(
                "UPDATE t_item SET name = ? WHERE item_id = ?", updateBinder));
        ShardingBinder deleteBinder = new ShardingBinder();
        deleteBinder.set(0, 10L);
        Assertions.assertEquals(1, executor.executeUpdate(
                "DELETE FROM t_item WHERE item_id = ?", deleteBinder));
        Assertions.assertEquals(0L, countDirect(ds0, "SELECT COUNT(*) FROM t_item_0"));
        Assertions.assertEquals(1L, countDirect(ds0, "SELECT COUNT(*) FROM t_item_1 WHERE name = 'updated'"));
    }

    @Test
    public void hashModRoutesRangeToMultipleTargetsAndBroadcastsLargeOrInvalidRange() {
        HashModShardingAlgorithm algorithm = new HashModShardingAlgorithm();
        List<String> tables = Arrays.asList("t_order_0", "t_order_1", "t_order_2", "t_order_3");

        Collection<String> small = algorithm.doSharding(tables,
                ShardingValue.ofRange("order_id", 0L, true, 1L, true));
        Assertions.assertEquals(Arrays.asList("t_order_0", "t_order_1"), new java.util.ArrayList<String>(small));

        Collection<String> exclusive = algorithm.doSharding(tables,
                ShardingValue.ofRange("order_id", 0L, true, 2L, false));
        Assertions.assertEquals(Arrays.asList("t_order_0", "t_order_1"), new java.util.ArrayList<String>(exclusive));

        // 区间内多个值命中同一分片时去重
        Collection<String> dedup = algorithm.doSharding(tables,
                ShardingValue.ofRange("order_id", 0L, true, 7L, true));
        Assertions.assertEquals(4, dedup.size());
        Assertions.assertTrue(dedup.containsAll(tables));

        // 跨度超过枚举上限：保守全广播
        Collection<String> huge = algorithm.doSharding(tables,
                ShardingValue.ofRange("order_id", 0L, true, 1_000_000L, true));
        Assertions.assertEquals(4, huge.size());

        // 非整型上下界：保守全广播
        Collection<String> nonIntegral = algorithm.doSharding(tables,
                ShardingValue.ofRange("order_id", "a", true, "z", true));
        Assertions.assertEquals(4, nonIntegral.size());

        // 业务区间为空：保守全广播避免漏查
        Collection<String> reversed = algorithm.doSharding(tables,
                ShardingValue.ofRange("order_id", 5L, true, 1L, true));
        Assertions.assertEquals(4, reversed.size());

        // 负数也可稳定映射并去重
        Collection<String> negative = algorithm.doSharding(tables,
                ShardingValue.ofRange("order_id", -2L, true, 1L, true));
        Assertions.assertEquals(2, negative.size());
        Assertions.assertTrue(negative.contains("t_order_0"));
        Assertions.assertTrue(negative.contains("t_order_1"));

        // 单值行为保持兼容
        String single = algorithm.doSharding(tables, ShardingValue.ofValue("order_id", "abc"))
                .iterator().next();
        Assertions.assertEquals("t_order_" + Math.floorMod("abc".hashCode(), 4), single);
    }

    @Test
    public void dataSourceProvidesMetadataClientInfoAndLifecycleValues() throws Exception {
        JdbcDataSource ds0 = h2("gap_ds_info");
        exec(ds0, "CREATE TABLE t_item_0 (id BIGINT PRIMARY KEY, item_id BIGINT)",
                "CREATE TABLE t_item_1 (id BIGINT PRIMARY KEY, item_id BIGINT)");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", ds0);
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0")
                .addTable(new TableRuleConfiguration("t_item")
                        .actualDataNodes("ds_0.t_item_${0..1}")
                        .tableStrategy(ShardingStrategyConfiguration.standard("item_id", new ModShardingAlgorithm())));
        ShardingJdbcDataSource sharding = new ShardingJdbcDataSource(cfg, sources);

        Assertions.assertEquals("com.zifang.util.db.sharding", sharding.getParentLogger().getName());
        PrintWriter writer = new PrintWriter(new StringWriter());
        sharding.setLogWriter(writer);
        Assertions.assertSame(writer, sharding.getLogWriter());
        sharding.setLoginTimeout(7);
        Assertions.assertEquals(7, sharding.getLoginTimeout());
        Assertions.assertThrows(SQLException.class, () -> sharding.setLoginTimeout(-1));
        Assertions.assertTrue(sharding.isWrapperFor(DataSource.class));
        Assertions.assertSame(sharding, sharding.unwrap(DataSource.class));
        Assertions.assertThrows(SQLException.class, () -> sharding.unwrap(Connection.class));

        try (Connection c = sharding.getConnection()) {
            Assertions.assertFalse(c.isClosed());
            Assertions.assertTrue(c.isValid(3));
            Assertions.assertThrows(SQLException.class, () -> c.isValid(-1));
            Assertions.assertThrows(SQLFeatureNotSupportedException.class,
                    () -> c.prepareCall("{call do_something()}"));

            // 事务契约：执行器每条 SQL 独立连接自动提交，不能静默伪装事务；
            // setAutoCommit(false) / commit() / rollback() 必须显式拒绝（UnsupportedOperationException）
            Assertions.assertTrue(c.getAutoCommit());
            c.setAutoCommit(true);
            Assertions.assertTrue(c.getAutoCommit());
            UnsupportedOperationException autoCommitFalse = Assertions.assertThrows(
                    UnsupportedOperationException.class, () -> c.setAutoCommit(false));
            Assertions.assertTrue(autoCommitFalse.getMessage().contains("事务"));
            Assertions.assertTrue(autoCommitFalse.getMessage().contains("ShardingJdbcDataSource"));
            UnsupportedOperationException commit = Assertions.assertThrows(
                    UnsupportedOperationException.class, c::commit);
            Assertions.assertTrue(commit.getMessage().contains("伪事务"));
            UnsupportedOperationException rollback = Assertions.assertThrows(
                    UnsupportedOperationException.class, c::rollback);
            Assertions.assertTrue(rollback.getMessage().contains("伪事务"));
            Assertions.assertTrue(c.getAutoCommit());

            c.setReadOnly(true);
            Assertions.assertTrue(c.isReadOnly());
            c.setReadOnly(false);
            Assertions.assertFalse(c.isReadOnly());

            c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            Assertions.assertEquals(Connection.TRANSACTION_SERIALIZABLE, c.getTransactionIsolation());
            Assertions.assertThrows(SQLException.class, () -> c.setTransactionIsolation(99));

            c.setCatalog("cat"); Assertions.assertEquals("cat", c.getCatalog());
            c.setSchema("sch"); Assertions.assertEquals("sch", c.getSchema());
            c.setHoldability(ResultSet.CLOSE_CURSORS_AT_COMMIT);
            Assertions.assertEquals(ResultSet.CLOSE_CURSORS_AT_COMMIT, c.getHoldability());
            Assertions.assertNull(c.getWarnings());
            c.clearWarnings();
            Assertions.assertNotNull(c.getTypeMap());
            Assertions.assertEquals("SELECT 1", c.nativeSQL("SELECT 1"));
            Assertions.assertEquals(0, c.getNetworkTimeout());
            c.setNetworkTimeout(null, 0);
            Assertions.assertTrue(c.isWrapperFor(Connection.class));
            Assertions.assertSame(c, c.unwrap(Connection.class));
            Assertions.assertThrows(SQLException.class, () -> c.unwrap(Statement.class));

            Properties info = c.getClientInfo();
            Assertions.assertNotNull(info);
            info.setProperty("ApplicationName", "gap-test");
            c.setClientInfo(info);
            Assertions.assertEquals("gap-test", c.getClientInfo("ApplicationName"));
            c.setClientInfo("Locale", "zh_CN");
            Assertions.assertEquals("zh_CN", c.getClientInfo().getProperty("Locale"));
            c.setClientInfo("Locale", null);
            Assertions.assertNull(c.getClientInfo("Locale"));
            // 返回的是副本，修改副本不影响连接
            c.getClientInfo().setProperty("DoesNotLeak", "yes");
            Assertions.assertNull(c.getClientInfo("DoesNotLeak"));

            DatabaseMetaData md = c.getMetaData();
            Assertions.assertNotNull(md);
            Assertions.assertSame(c, md.getConnection());
            Assertions.assertEquals("ShardingJdbc", md.getDatabaseProductName());
            Assertions.assertEquals("ShardingJdbcDriver", md.getDriverName());
            Assertions.assertTrue(md.supportsTransactions());
            Assertions.assertTrue(md.supportsBatchUpdates());
            Assertions.assertEquals(Connection.TRANSACTION_READ_COMMITTED,
                    md.getDefaultTransactionIsolation());
            Assertions.assertEquals("\"", md.getIdentifierQuoteString());
            try (ResultSet rs = md.getTables(null, null, "%", null)) {
                Assertions.assertFalse(rs.next());
            }
            try (ResultSet rs = md.getColumns(null, null, "t_item_0", null)) {
                Assertions.assertFalse(rs.next());
            }
            Assertions.assertTrue(md.isWrapperFor(DatabaseMetaData.class));
            Assertions.assertSame(md, md.unwrap(DatabaseMetaData.class));
            Assertions.assertThrows(SQLException.class, () -> md.unwrap(Connection.class));

            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM t_item WHERE item_id = ?")) {
                Assertions.assertFalse(ps.isClosed());
                ParameterMetaData pmd = ps.getParameterMetaData();
                Assertions.assertEquals(0, pmd.getParameterCount());
                pmd.getParameterType(1); // 不抛异常且返回有效类型
                ResultSetMetaData rsmd = ps.getMetaData();
                Assertions.assertNotNull(rsmd);
                Assertions.assertEquals(0, rsmd.getColumnCount());
                Assertions.assertNull(ps.getWarnings());
                ps.clearWarnings();
            }

            c.close();
            Assertions.assertTrue(c.isClosed());
            Assertions.assertFalse(c.isValid(1));
        }
    }
}
