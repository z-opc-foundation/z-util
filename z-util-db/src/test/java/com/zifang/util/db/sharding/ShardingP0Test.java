package com.zifang.util.db.sharding;

import com.zifang.util.db.sharding.algorithm.InlineShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ModShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ShardingValue;
import com.zifang.util.db.sharding.config.ShardingRuleConfiguration;
import com.zifang.util.db.sharding.config.ShardingStrategyConfiguration;
import com.zifang.util.db.sharding.config.TableRuleConfiguration;
import com.zifang.util.db.sharding.jdbc.ShardingJdbcDataSource;
import com.zifang.util.db.sharding.rewrite.SqlRewriter;
import com.zifang.util.db.sharding.route.ShardingRouter;
import com.zifang.util.db.sharding.rule.ShardingRule;
import com.zifang.util.db.sharding.sql.SqlStatement;
import com.zifang.util.db.sharding.sql.SqlStatementParser;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * P0 回归：OR 非分片列全分片路由、INLINE IN 全命中、伪事务显式拒绝、
 * 表名大小写不敏感与未配置表写拒绝、schema 限定改写与 INSERT 尾随子句保留。
 */
public class ShardingP0Test {

    private static ShardingRule rule(int tableCount, boolean broadcast) {
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration().dataSourceNames("ds_0");
        TableRuleConfiguration table = new TableRuleConfiguration("t_order")
                .actualDataNodes("ds_0.t_order_${0.." + (tableCount - 1) + "}")
                .tableStrategy(ShardingStrategyConfiguration.standard("order_id", new ModShardingAlgorithm()));
        cfg.addTable(table);
        if (broadcast) {
            cfg.broadcastTables("t_dict");
        }
        return ShardingRule.build(cfg);
    }

    // ------------------------------------------------------------------ 1. OR / IN 路由

    @Test
    public void orWithNonShardingColumnConditionRoutesAllShards() {
        ShardingRouter router = new ShardingRouter(rule(4, false));
        // status 非分片列：OR 分支允许任意 order_id，必须路由全部分片
        SqlStatement orStmt = SqlStatementParser.parse(
                "SELECT * FROM t_order WHERE order_id = 1 OR status = 2");
        Assertions.assertEquals(4, router.route(orStmt, null, null).size());

        // 嵌套 OR 中的非分片列分支同样不能收窄
        SqlStatement nestedStmt = SqlStatementParser.parse(
                "SELECT * FROM t_order WHERE (order_id = 1 OR status = 2) OR order_id = 3");
        Assertions.assertEquals(4, router.route(nestedStmt, null, null).size());

        // 纯分片列 OR：仍可精确并集路由
        SqlStatement pureStmt = SqlStatementParser.parse(
                "SELECT * FROM t_order WHERE order_id = 1 OR order_id = 2");
        List<ShardingRouter.RouteUnit> pureUnits = router.route(pureStmt, null, null);
        Assertions.assertEquals(2, pureUnits.size());
        List<String> tables = new ArrayList<String>();
        for (ShardingRouter.RouteUnit u : pureUnits) {
            tables.add(u.getActualTable());
        }
        Assertions.assertTrue(tables.contains("t_order_1"));
        Assertions.assertTrue(tables.contains("t_order_2"));
    }

    @Test
    public void inlineAlgorithmInListReturnsAllMatchedTargets() {
        List<String> tables = Arrays.asList("t_order_0", "t_order_1", "t_order_2", "t_order_3");
        InlineShardingAlgorithm inline = new InlineShardingAlgorithm("t_order_${order_id % 4}");
        Collection<String> hit = inline.doSharding(tables,
                ShardingValue.ofValues("order_id", Arrays.<Object>asList(1L, 2L)));
        Assertions.assertEquals(2, hit.size());
        Assertions.assertTrue(hit.contains("t_order_1"));
        Assertions.assertTrue(hit.contains("t_order_2"));

        // 经路由器走 IN，应命中全部两个分片而非首个
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0")
                .addTable(new TableRuleConfiguration("t_order")
                        .actualDataNodes("ds_0.t_order_${0..3}")
                        .tableStrategy(ShardingStrategyConfiguration.standard("order_id",
                                new InlineShardingAlgorithm("t_order_${order_id % 4}"))));
        ShardingRouter router = new ShardingRouter(ShardingRule.build(cfg));
        SqlStatement stmt = SqlStatementParser.parse("SELECT * FROM t_order WHERE order_id IN (1, 2)");
        List<ShardingRouter.RouteUnit> units = router.route(stmt, null, null);
        Assertions.assertEquals(2, units.size());
        List<String> actual = new ArrayList<String>();
        for (ShardingRouter.RouteUnit u : units) {
            actual.add(u.getActualTable());
        }
        Assertions.assertTrue(actual.contains("t_order_1"));
        Assertions.assertTrue(actual.contains("t_order_2"));
    }

    // ------------------------------------------------------------------ 2. 伪事务拒绝

    @Test
    public void shardingConnectionExplicitlyRejectsFakeTransactions() throws Exception {
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL("jdbc:h2:mem:p0_tx;DB_CLOSE_DELAY=-1");
        h2.setUser("sa");
        h2.setPassword("");
        Map<String, DataSource> sources = new LinkedHashMap<String, DataSource>();
        sources.put("ds_0", h2);
        ShardingJdbcDataSource sharding = new ShardingJdbcDataSource(rule(2, false), sources);
        try (Connection c = sharding.getConnection()) {
            Assertions.assertTrue(c.getAutoCommit());
            Assertions.assertThrows(UnsupportedOperationException.class, () -> c.setAutoCommit(false));
            Assertions.assertThrows(UnsupportedOperationException.class, c::commit);
            Assertions.assertThrows(UnsupportedOperationException.class, c::rollback);
            // setAutoCommit(true) 幂等仍可用
            c.setAutoCommit(true);
            Assertions.assertTrue(c.getAutoCommit());
        }
    }

    // ------------------------------------------------------------------ 3. 大小写不敏感 + 未配置写拒绝

    @Test
    public void tableNameLookupIsCaseInsensitiveAndUnknownWritesAreRejected() {
        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0", "ds_1")
                .addTable(new TableRuleConfiguration("t_order")
                        .actualDataNodes("ds_${0..1}.t_order_${0..1}")
                        .databaseStrategy(ShardingStrategyConfiguration.standard("user_id", new ModShardingAlgorithm()))
                        .tableStrategy(ShardingStrategyConfiguration.standard("order_id", new ModShardingAlgorithm())))
                .broadcastTables("t_dict");
        ShardingRule rule = ShardingRule.build(cfg);
        Assertions.assertNotNull(rule.findTableRule("T_ORDER"));
        Assertions.assertTrue(rule.hasTableRule("T_ORDER"));
        Assertions.assertFalse(rule.isBroadcastTableOrNoRule("T_ORDER"));
        Assertions.assertTrue(rule.isBroadcastTable("T_DICT"));

        ShardingRouter router = new ShardingRouter(rule);

        // 大写表名 INSERT/UPDATE/DELETE 仍按规则路由到单个分片，而不是广播到所有库
        SqlStatement insert = SqlStatementParser.parse(
                "INSERT INTO T_ORDER (user_id, order_id, amount) VALUES (1, 2, 10)");
        List<ShardingRouter.RouteUnit> insertUnits = router.route(insert, null, null);
        Assertions.assertEquals(1, insertUnits.size());
        Assertions.assertEquals("ds_1", insertUnits.get(0).getDataSourceName());
        Assertions.assertEquals("t_order_0", insertUnits.get(0).getActualTable());
        Assertions.assertTrue(insertUnits.get(0).getSql().contains("t_order_0"));
        Assertions.assertFalse(insertUnits.get(0).getSql().contains("T_ORDER"));

        SqlStatement update = SqlStatementParser.parse(
                "UPDATE T_ORDER SET amount = 10 WHERE user_id = 1 AND order_id = 2");
        List<ShardingRouter.RouteUnit> updateUnits = router.route(update, null, null);
        Assertions.assertEquals(1, updateUnits.size());
        Assertions.assertEquals("ds_1", updateUnits.get(0).getDataSourceName());
        Assertions.assertEquals("t_order_0", updateUnits.get(0).getActualTable());

        SqlStatement delete = SqlStatementParser.parse(
                "DELETE FROM T_ORDER WHERE user_id = 1 AND order_id = 2");
        List<ShardingRouter.RouteUnit> deleteUnits = router.route(delete, null, null);
        Assertions.assertEquals(1, deleteUnits.size());
        Assertions.assertEquals("ds_1", deleteUnits.get(0).getDataSourceName());
        Assertions.assertEquals("t_order_0", deleteUnits.get(0).getActualTable());

        // 显式广播表（含大写）仍广播到全部数据源
        SqlStatement dictInsert = SqlStatementParser.parse("INSERT INTO T_DICT (k, v) VALUES ('a', 1)");
        Assertions.assertEquals(2, router.route(dictInsert, null, null).size());

        // 未配置表写操作：明确报错，绝不广播到多库
        for (String sql : Arrays.asList(
                "INSERT INTO t_unknown (a) VALUES (1)",
                "INSERT INTO T_UNKNOWN (a) VALUES (1)",
                "UPDATE t_unknown SET a = 1",
                "DELETE FROM t_unknown WHERE id = 1")) {
            SqlStatement stmt = SqlStatementParser.parse(sql);
            ShardingException ex = Assertions.assertThrows(ShardingException.class,
                    () -> router.route(stmt, null, null), sql);
            Assertions.assertTrue(ex.getMessage().contains("未配置分片规则"), sql);
        }
        // 未配置表 SELECT 保持既有查询兜底不报错
        SqlStatement unknownSelect = SqlStatementParser.parse("SELECT * FROM t_unknown");
        Assertions.assertEquals(1, router.route(unknownSelect, null, null).size());
    }

    // ------------------------------------------------------------------ 4. schema 限定与尾随子句

    @Test
    public void schemaQualifiedTableIsRewrittenButColumnQualifierIsNot() {
        Assertions.assertEquals(
                "SELECT * FROM db.t_order_3 WHERE id = 1",
                SqlRewriter.rewriteTableName("SELECT * FROM db.t_order WHERE id = 1", "t_order", "t_order_3"));
        Assertions.assertEquals(
                "SELECT t_order.id FROM db.t_order_3",
                SqlRewriter.rewriteTableName("SELECT t_order.id FROM db.t_order", "t_order", "t_order_3"));
        Assertions.assertEquals(
                "UPDATE db.t_order_3 SET amount = 1 WHERE id = 1",
                SqlRewriter.rewriteTableName("UPDATE db.t_order SET amount = 1 WHERE id = 1", "t_order", "t_order_3"));
        Assertions.assertEquals(
                "INSERT INTO db.t_order_3 (id) VALUES (1)",
                SqlRewriter.rewriteTableName("INSERT INTO db.t_order (id) VALUES (1)", "t_order", "t_order_3"));
        Assertions.assertEquals(
                "DELETE FROM db.t_order_3 WHERE id = 1",
                SqlRewriter.rewriteTableName("DELETE FROM db.t_order WHERE id = 1", "t_order", "t_order_3"));

        ShardingRuleConfiguration cfg = new ShardingRuleConfiguration()
                .dataSourceNames("ds_0")
                .addTable(new TableRuleConfiguration("t_order")
                        .actualDataNodes("ds_0.t_order_${0..1}")
                        .tableStrategy(ShardingStrategyConfiguration.standard("order_id", new ModShardingAlgorithm())));
        ShardingRouter router = new ShardingRouter(ShardingRule.build(cfg));
        SqlStatement select = SqlStatementParser.parse("SELECT * FROM db.t_order WHERE order_id = 1");
        List<ShardingRouter.RouteUnit> selectUnits = router.route(select, null, null);
        Assertions.assertEquals(1, selectUnits.size());
        Assertions.assertEquals("t_order_1", selectUnits.get(0).getActualTable());
        Assertions.assertEquals("SELECT * FROM db.t_order_1 WHERE order_id = 1", selectUnits.get(0).getSql());

        SqlStatement update = SqlStatementParser.parse("UPDATE db.t_order SET amount = 1 WHERE order_id = 1");
        List<ShardingRouter.RouteUnit> updateUnits = router.route(update, null, null);
        Assertions.assertEquals(1, updateUnits.size());
        Assertions.assertEquals("UPDATE db.t_order_1 SET amount = 1 WHERE order_id = 1",
                updateUnits.get(0).getSql());
    }

    @Test
    public void insertRewritingKeepsTrailingClausesOnDuplicateAndReturning() {
        ShardingRouter router = new ShardingRouter(rule(2, false));

        // 单行 INSERT + ON DUPLICATE KEY UPDATE（含 VALUES(amount) 括号）不能被误判成多行或截断尾随子句
        SqlStatement single = SqlStatementParser.parse(
                "INSERT INTO t_order (user_id, order_id, amount) VALUES (1, 2, 10) "
                        + "ON DUPLICATE KEY UPDATE amount = VALUES(amount)");
        Assertions.assertEquals(1, single.getInsertValueSpans().size());
        Assertions.assertFalse(single.isBatchInsert());
        List<ShardingRouter.RouteUnit> singleUnits = router.route(single, null, null);
        Assertions.assertEquals(1, singleUnits.size());
        Assertions.assertEquals("t_order_0", singleUnits.get(0).getActualTable());
        Assertions.assertTrue(singleUnits.get(0).getSql().contains("ON DUPLICATE KEY UPDATE amount = VALUES(amount)"));
        Assertions.assertTrue(singleUnits.get(0).getSql().contains("INSERT INTO t_order_0"));

        // 多行 INSERT + 尾随子句：按行拆分时只替换 VALUES 段，保留尾随子句
        SqlStatement batch = SqlStatementParser.parse(
                "INSERT INTO t_order (user_id, order_id, amount) VALUES (1, 2, 10), (1, 3, 20) "
                        + "ON DUPLICATE KEY UPDATE amount = VALUES(amount)");
        Assertions.assertEquals(2, batch.getInsertValueSpans().size());
        Assertions.assertTrue(batch.isBatchInsert());
        List<ShardingRouter.RouteUnit> batchUnits = router.route(batch, null, null);
        Assertions.assertEquals(2, batchUnits.size());
        Assertions.assertEquals("t_order_0", batchUnits.get(0).getActualTable());
        Assertions.assertEquals("t_order_1", batchUnits.get(1).getActualTable());
        Assertions.assertTrue(batchUnits.get(0).getSql().contains("VALUES (1, 2, 10)"));
        Assertions.assertFalse(batchUnits.get(0).getSql().contains("(1, 3, 20)"));
        Assertions.assertTrue(batchUnits.get(0).getSql().contains("ON DUPLICATE KEY UPDATE amount = VALUES(amount)"));
        Assertions.assertTrue(batchUnits.get(1).getSql().contains("VALUES (1, 3, 20)"));
        Assertions.assertFalse(batchUnits.get(1).getSql().contains("(1, 2, 10)"));
        Assertions.assertTrue(batchUnits.get(1).getSql().contains("ON DUPLICATE KEY UPDATE amount = VALUES(amount)"));

        // RETURNING 尾随子句同样保留
        SqlStatement returning = SqlStatementParser.parse(
                "INSERT INTO t_order (user_id, order_id, amount) VALUES (1, 2, 10) RETURNING id");
        Assertions.assertEquals(1, returning.getInsertValueSpans().size());
        List<ShardingRouter.RouteUnit> returningUnits = router.route(returning, null, null);
        Assertions.assertEquals(1, returningUnits.size());
        Assertions.assertTrue(returningUnits.get(0).getSql().contains("RETURNING id"));
    }
}
