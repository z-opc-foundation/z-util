package com.zifang.util.db;

import com.zifang.util.core.lang.exception.BusinessException;
import com.zifang.util.core.lock.DistributedLock;
import com.zifang.util.db.dialect.H2Dialect;
import com.zifang.util.db.lock.DbDistributedLock;
import com.zifang.util.db.mapping.ParameterResolver;
import com.zifang.util.db.pool.ZPoolConfig;
import com.zifang.util.db.pool.ZPoolDataSource;
import com.zifang.util.db.query.Criteria;
import com.zifang.util.db.query.QueryCompiler;
import com.zifang.util.db.scripting.ExpressionEvaluator;
import com.zifang.util.db.sequence.DatabaseSequence;
import com.zifang.util.db.sequence.NodeIdAllocator;
import com.zifang.util.db.sequence.SequenceException;
import com.zifang.util.db.sequence.SnowflakeSequence;
import com.zifang.util.db.sync.SqlExecutor;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 审计 P1/P2 回归：序列号段与初始化、节点号校验、雪花批量、锁异常与续期、
 * 连接池 Statement 清理与优雅关闭、动态条件安全边界、表达式短路/反射异常。
 */
public class AuditCoreRegressionTest {

    private static JdbcDataSource h2(String name) {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");
        return ds;
    }

    private static JdbcDataSource brokenDataSource() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:invalid:audit");
        ds.setUser("sa");
        ds.setPassword("");
        return ds;
    }

    // ------------------------------------------------------------------ 序列

    @Test
    public void databaseSequenceEmitsContinuousBatchesAndDoesNotMaskInitFailure() {
        JdbcDataSource ds = h2("audit_sequence");
        DatabaseSequence seq = new DatabaseSequence(ds, "order_seq", 5);
        seq.initializeIfNotExists();
        seq.initializeIfNotExists();
        long[] expected = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12};
        for (long expect : expected) {
            Assertions.assertEquals(expect, seq.next(), "序列号必须连续，不得在号段边界跳号");
        }
        Assertions.assertArrayEquals(new long[]{13, 14, 15}, seq.next(3));

        DatabaseSequence failing = new DatabaseSequence(brokenDataSource(), "bad_seq", 5);
        Assertions.assertThrows(SequenceException.class, failing::initializeIfNotExists);
        // 初始化失败不得置 initialized=true，再次调用仍应显式失败
        Assertions.assertThrows(SequenceException.class, failing::initializeIfNotExists);
    }

    @Test
    public void nodeIdValidationAndSnowflakeLargeBatch() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> NodeIdAllocator.allocate(2000));
        Assertions.assertEquals(1023, NodeIdAllocator.allocate(1023));
        Assertions.assertEquals(0, NodeIdAllocator.allocate(0));
        Assertions.assertTrue(NodeIdAllocator.isValid(1023));
        Assertions.assertFalse(NodeIdAllocator.isValid(1024));

        SnowflakeSequence snowflake = new SnowflakeSequence(1);
        long[] ids = snowflake.next(5000);
        Assertions.assertEquals(5000, ids.length);
        Set<Long> unique = new HashSet<Long>();
        for (long id : ids) {
            Assertions.assertTrue(unique.add(id), "next(count) 不得静默截断或产生重复 ID");
        }
    }

    // ------------------------------------------------------------------ 分布式锁

    @Test
    public void lockRenewAndDbFailureSurfacesAsLockException() throws Exception {
        JdbcDataSource ds = h2("audit_lock");
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE distributed_lock (lock_key VARCHAR(128) PRIMARY KEY, "
                    + "token VARCHAR(64) NOT NULL, expire_at BIGINT NOT NULL)");
        }
        DbDistributedLock lock = new DbDistributedLock(ds, "audit:key", 5000);
        String token = lock.tryLock();
        Assertions.assertNotNull(token);
        Assertions.assertTrue(lock.renew(token));
        Assertions.assertFalse(lock.renew("unknown-token"));
        Assertions.assertFalse(lock.unlock("unknown-token"));
        Assertions.assertTrue(lock.unlock(token));

        DbDistributedLock broken = new DbDistributedLock(brokenDataSource(), "audit:key", 5000);
        DbDistributedLock.LockException ex = Assertions.assertThrows(
                DbDistributedLock.LockException.class, broken::tryLock);
        Assertions.assertNotNull(ex.getCause(), "锁故障应保留根因 SQLException，而非伪装成竞争失败");
        Assertions.assertFalse(ex.getCause() instanceof StackOverflowError);
    }

    // ------------------------------------------------------------------ 连接池

    @Test
    public void poolClosesTrackedStatementsAndGracefullyDrainsActiveConnection() throws Exception {
        ZPoolConfig cfg = new ZPoolConfig();
        cfg.setJdbcUrl("jdbc:h2:mem:audit_pool;DB_CLOSE_DELAY=-1");
        cfg.setDriverClassName("org.h2.Driver");
        cfg.setUsername("sa");
        cfg.setPassword("");
        cfg.setMaximumPoolSize(2);
        cfg.setMinimumIdle(1);
        cfg.setHousekeepingPeriodMs(50L);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
                st.execute("CREATE TABLE t_pool (id INT PRIMARY KEY)");
                st.execute("INSERT INTO t_pool VALUES (1)");
            }

            Connection c = ds.getConnection();
            PreparedStatement ps = c.prepareStatement("SELECT id FROM t_pool");
            ResultSet rs = ps.executeQuery();
            Assertions.assertTrue(rs.next());
            // 故意不关闭 ps/rs，直接归还连接：池应回收 Statement/ResultSet
            c.close();
            Assertions.assertTrue(ps.isClosed(), "连接归还时应关闭未显式关闭的 PreparedStatement");
            Assertions.assertTrue(rs.isClosed(), "连接归还时应关闭未显式关闭的 ResultSet");

            // 优雅关闭：在途连接可用，归还后池才真正关闭
            Connection active = ds.getConnection();
            ds.close();
            Assertions.assertFalse(active.isClosed(), "池关闭不得强制关闭在途连接");
            try (Statement st = active.createStatement(); ResultSet r = st.executeQuery("SELECT COUNT(*) FROM t_pool")) {
                Assertions.assertTrue(r.next());
                Assertions.assertEquals(1L, r.getLong(1));
            }
            active.close();
            Assertions.assertTrue(active.isClosed());
            Assertions.assertThrows(SQLException.class, ds::getConnection);
        } finally {
            if (!ds.isClosed()) {
                ds.close();
            }
        }
    }

    // ------------------------------------------------------------------ 动态条件与执行器

    @Test
    public void queryCompilerRejectsEmptyImplicitConditions() {
        QueryCompiler compiler = new QueryCompiler(new H2Dialect());
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        values.put("status", "PAID");
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> compiler.compileUpdate("t_order", values, Criteria.and()));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> compiler.compileUpdate("t_order", values, Criteria.or()));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> compiler.compileDelete("t_order", Criteria.and()));
        // 显式 alwaysTrue 仍允许
        Assertions.assertTrue(compiler.compileDelete("t_order", Criteria.alwaysTrue()).sql().contains("1 = 1"));
    }

    @Test
    public void syncSqlExecutorCountFailureRaisesBusinessException() {
        SqlExecutor executor = new SqlExecutor(brokenDataSource());
        Assertions.assertThrows(BusinessException.class,
                () -> executor.count(brokenDataSource(), "SELECT COUNT(*) FROM t_missing"));
    }

    // ------------------------------------------------------------------ 表达式/参数解析

    public static class Bean {
        public String boom() {
            throw new IllegalStateException("bean boom");
        }

        public int plusOne(int value) {
            return value + 1;
        }
    }

    @Test
    public void expressionShortCircuitAndReflectionErrors() {
        Map<String, Object> vars = new LinkedHashMap<String, Object>();
        vars.put("obj", new Bean());
        Assertions.assertFalse(ExpressionEvaluator.evalBoolean("false && obj.boom()", null, vars));
        Assertions.assertTrue(ExpressionEvaluator.evalBoolean("true || obj.boom()", null, vars));
        Assertions.assertFalse(ExpressionEvaluator.evalBoolean("false && (1 / 0 == 0)", null, vars));
        Assertions.assertTrue(ExpressionEvaluator.evalBoolean("true || (1 / 0 == 0)", null, vars));
        Assertions.assertEquals("ok", ExpressionEvaluator.evalObject("true ? 'ok' : obj.boom()", null, vars));
        Assertions.assertEquals("ok", ExpressionEvaluator.evalObject("false ? obj.boom() : 'ok'", null, vars));
        Assertions.assertEquals(2, ((Number) ExpressionEvaluator.evalObject("obj.plusOne(1)", null, vars)).intValue());

        IllegalStateException boom = Assertions.assertThrows(IllegalStateException.class,
                () -> ExpressionEvaluator.evalObject("obj.boom()", null, vars));
        Assertions.assertTrue(boom.getMessage().contains("bean boom"));
        Assertions.assertThrows(IllegalStateException.class,
                () -> ExpressionEvaluator.evalObject("obj.plusOne('not-a-number')", null, vars));
    }

    @Test
    public void parameterResolverDoesNotSwallowExpressionErrors() {
        IllegalArgumentException ex = Assertions.assertThrows(IllegalArgumentException.class,
                () -> ParameterResolver.resolve("x +", Collections.<String, Object>emptyMap(), null));
        Assertions.assertNotNull(ex.getCause());
    }
}
