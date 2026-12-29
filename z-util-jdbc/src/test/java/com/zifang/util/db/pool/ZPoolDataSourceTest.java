package com.zifang.util.db.pool;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

public class ZPoolDataSourceTest {

    private static ZPoolConfig config(String dbName) {
        ZPoolConfig cfg = new ZPoolConfig();
        cfg.setJdbcUrl("jdbc:h2:mem:" + dbName + ";DB_CLOSE_DELAY=-1");
        cfg.setDriverClassName("org.h2.Driver");
        cfg.setUsername("sa");
        cfg.setPassword("");
        cfg.setHousekeepingPeriodMs(50L);
        return cfg;
    }

    private static void execute(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private static long queryLong(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static void waitUntil(BooleanSupplier condition, long timeoutMs, String message) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(20L);
        }
        assertTrue(condition.getAsBoolean(), message);
    }

    private static void createTable(ZPoolDataSource ds) throws SQLException {
        try (Connection c = ds.getConnection()) {
            execute(c, "CREATE TABLE IF NOT EXISTS t_item(id INT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(64))");
        }
    }

    @Test
    public void borrowReturnAndReusePhysicalConnection() throws Exception {
        ZPoolConfig cfg = config("zpool_basic");
        cfg.setMaximumPoolSize(4);
        cfg.setMinimumIdle(2);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            createTable(ds);
            long releasedBefore = ds.getMetrics().getReleasedCount();
            Connection c1 = ds.getConnection();
            Object physical1 = c1.unwrap(org.h2.jdbc.JdbcConnection.class);
            assertTrue(ds.getMetrics().getActiveConnections() >= 1);
            execute(c1, "INSERT INTO t_item(name) VALUES('a')");
            c1.close();
            assertTrue(c1.isClosed());

            ZPoolMetrics afterReturn = ds.getMetrics();
            assertEquals(0, afterReturn.getActiveConnections());
            assertEquals(releasedBefore + 1, afterReturn.getReleasedCount());
            assertTrue(afterReturn.getTotalConnections() >= 1);

            Connection c2 = ds.getConnection();
            Object physical2 = c2.unwrap(org.h2.jdbc.JdbcConnection.class);
            assertSame(physical1, physical2, "归还后的物理连接应被复用");
            assertEquals(1L, queryLong(c2, "SELECT COUNT(*) FROM t_item"));
            c2.close();
            waitUntil(() -> ds.getMetrics().getTotalConnections() >= 2, 2000, "minimumIdle 应补齐连接");
        } finally {
            ds.close();
        }
        assertTrue(ds.isClosed());
    }

    @Test
    public void connectionInitializationAndResetSemantics() throws Exception {
        ZPoolConfig cfg = config("zpool_reset");
        cfg.setMaximumPoolSize(2);
        cfg.setMinimumIdle(1);
        cfg.setConnectionInitSql("CREATE TABLE IF NOT EXISTS t_reset(id INT)");
        cfg.setTransactionIsolation("SERIALIZABLE");
        cfg.setAutoCommit(true);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            Connection c1 = ds.getConnection();
            assertEquals(Connection.TRANSACTION_SERIALIZABLE, c1.getTransactionIsolation());
            assertTrue(c1.getAutoCommit());
            // 修改连接状态与未提交事务
            c1.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c1.setAutoCommit(false);
            execute(c1, "INSERT INTO t_reset(id) VALUES(1)");
            c1.close();

            Connection c2 = ds.getConnection();
            assertTrue( c2.getAutoCommit(), "归还时应回滚未提交事务");
            assertEquals(
                    Connection.TRANSACTION_SERIALIZABLE,  c2.getTransactionIsolation(), "归还后应恢复默认隔离级别");
            assertEquals(0L, queryLong(c2, "SELECT COUNT(*) FROM t_reset"));
            // schema/catalog 状态会被跟踪并恢复
            String originalSchema = c2.getSchema();
            c2.setSchema("PUBLIC");
            c2.setAutoCommit(false);
            c2.rollback();
            c2.close();
            Connection c3 = ds.getConnection();
            assertEquals(originalSchema, c3.getSchema());
            c3.close();
        } finally {
            ds.close();
        }
    }

    @Test
    public void poolExhaustionTimesOutWithTransientException() throws Exception {
        ZPoolConfig cfg = config("zpool_timeout");
        cfg.setMaximumPoolSize(1);
        cfg.setMinimumIdle(1);
        cfg.setConnectionTimeout(300L);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            Connection c1 = ds.getConnection();
            try {
                ds.getConnection();
                fail("池耗尽应超时抛 SQLTransientConnectionException");
            } catch (SQLTransientConnectionException expected) {
                assertTrue(expected.getMessage().contains("timed out"));
                assertEquals("08001", expected.getSQLState());
            }
            assertEquals(1L, ds.getMetrics().getAcquireTimeoutCount());
            assertEquals(1, ds.getMetrics().getActiveConnections());
            c1.close();
            try (Connection c2 = ds.getConnection()) {
                assertNotNull(c2);
            }
            assertEquals(0, ds.getMetrics().getActiveConnections());
        } finally {
            ds.close();
        }
    }

    @Test
    public void validationEvictsBrokenConnection() throws Exception {
        ZPoolConfig cfg = config("zpool_validation");
        cfg.setMaximumPoolSize(2);
        cfg.setMinimumIdle(1);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            createTable(ds);
            Connection c1 = ds.getConnection();
            Connection physical = c1.unwrap(org.h2.jdbc.JdbcConnection.class);
            physical.close(); // 模拟底层连接损坏
            c1.close(); // 归还时检测到已关闭 → 销毁

            waitUntil(() -> ds.getMetrics().getConnectionsDestroyed() >= 1, 2000, "损坏连接应被销毁");
            Connection c2 = ds.getConnection();
            assertNotSame(physical, c2.unwrap(org.h2.jdbc.JdbcConnection.class));
            execute(c2, "SELECT 1");
            c2.close();
            assertTrue(ds.getMetrics().getConnectionsCreated() >= 2);
        } finally {
            ds.close();
        }
    }

    @Test
    public void idleTimeoutAndMaxLifetimeEviction() throws Exception {
        ZPoolConfig cfg = config("zpool_eviction");
        cfg.setMaximumPoolSize(3);
        cfg.setMinimumIdle(0);
        cfg.setIdleTimeout(250L);
        cfg.setMaxLifetime(60_000L);
        cfg.setInitializationFailTimeout(0);
        cfg.setHousekeepingPeriodMs(60L);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            Connection c1 = ds.getConnection();
            Connection c2 = ds.getConnection();
            c1.close();
            c2.close();
            assertEquals(2, ds.getMetrics().getIdleConnections());
            waitUntil(() -> ds.getMetrics().getIdleConnections() == 0, 3000, "空闲超时连接应被淘汰");
            assertTrue(ds.getMetrics().getConnectionsDestroyed() >= 2);

            // maxLifetime：即使持续借用，超过最长存活时间的连接也不应继续复用
            ZPoolConfig lifeCfg = config("zpool_lifetime");
            lifeCfg.setMaximumPoolSize(1);
            lifeCfg.setMinimumIdle(1);
            lifeCfg.setMaxLifetime(300L);
            lifeCfg.setIdleTimeout(0L);
            lifeCfg.setHousekeepingPeriodMs(60L);
            ZPoolDataSource lifeDs = new ZPoolDataSource(lifeCfg);
            try {
                Connection first = lifeDs.getConnection();
                Object firstPhysical = first.unwrap(org.h2.jdbc.JdbcConnection.class);
                first.close();
                Thread.sleep(450L);
                Connection second = lifeDs.getConnection();
                Object secondPhysical = second.unwrap(org.h2.jdbc.JdbcConnection.class);
                assertNotSame(firstPhysical, secondPhysical, "超过 maxLifetime 的连接应被淘汰重连");
                second.close();
            } finally {
                lifeDs.close();
            }
        } finally {
            ds.close();
        }
    }

    @Test
    public void keepaliveAndTestQueryWork() throws Exception {
        ZPoolConfig cfg = config("zpool_keepalive");
        cfg.setMaximumPoolSize(2);
        cfg.setMinimumIdle(1);
        cfg.setConnectionTestQuery("SELECT 1");
        cfg.setKeepaliveTime(100L);
        cfg.setHousekeepingPeriodMs(50L);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            Connection c = ds.getConnection();
            c.close();
            Thread.sleep(300L);
            Connection c2 = ds.getConnection();
            execute(c2, "SELECT 1");
            c2.close();
            assertEquals(0L, ds.getMetrics().getValidationFailureCount());
        } finally {
            ds.close();
        }
    }

    @Test
    public void leakDetectionCountsAndLogs() throws Exception {
        ZPoolConfig cfg = config("zpool_leak");
        cfg.setMaximumPoolSize(2);
        cfg.setMinimumIdle(1);
        cfg.setLeakDetectionThreshold(150L);
        cfg.setHousekeepingPeriodMs(50L);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            Connection leaked = ds.getConnection();
            waitUntil(() -> ds.getMetrics().getLeakDetections() >= 1, 3000, "应触发泄漏检测");
            leaked.close();
            Thread.sleep(100L);
            assertEquals(0, ds.getMetrics().getActiveConnections());
        } finally {
            ds.close();
        }
    }

    @Test
    public void concurrentBorrowReturnStress() throws Exception {
        ZPoolConfig cfg = config("zpool_concurrent");
        cfg.setMaximumPoolSize(5);
        cfg.setMinimumIdle(2);
        cfg.setConnectionTimeout(10_000L);
        cfg.setHousekeepingPeriodMs(100L);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        ExecutorService pool = Executors.newFixedThreadPool(10);
        try {
            createTable(ds);
            int threads = 10;
            int iterations = 15;
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            AtomicInteger errors = new AtomicInteger();
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < iterations; i++) {
                            try (Connection c = ds.getConnection()) {
                                execute(c, "INSERT INTO t_item(name) VALUES('t" + tid + "-" + i + "')");
                                if (i % 5 == 0) {
                                    c.setAutoCommit(false);
                                    execute(c, "INSERT INTO t_item(name) VALUES('rollback')");
                                    // 故意不提交，验证归还时回滚不泄漏
                                }
                            }
                        }
                    } catch (Throwable e) {
                        errors.incrementAndGet();
                    }
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
            assertEquals(0, errors.get());
            try (Connection c = ds.getConnection()) {
                assertEquals((long) threads * iterations, queryLong(c, "SELECT COUNT(*) FROM t_item"));
            }
            ZPoolMetrics metrics = ds.getMetrics();
            assertEquals(0, metrics.getActiveConnections());
            assertEquals(metrics.getAcquiredCount(), metrics.getReleasedCount());
            assertTrue(
                    metrics.getConnectionsCreated() <= 5, "连接数不得超过 maximumPoolSize，实际创建=" + metrics.getConnectionsCreated());
            assertTrue(metrics.getWaitingThreads() == 0);
        } finally {
            pool.shutdownNow();
            ds.close();
        }
    }

    @Test
    public void suspendBlocksBorrowUntilResumeOrTimeout() throws Exception {
        ZPoolConfig cfg = config("zpool_suspend");
        cfg.setMaximumPoolSize(2);
        cfg.setMinimumIdle(1);
        cfg.setAllowPoolSuspension(true);
        cfg.setConnectionTimeout(300L);
        cfg.setHousekeepingPeriodMs(50L);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            Connection warm = ds.getConnection();
            warm.close();
            ds.suspend();
            assertTrue(ds.getMetrics().isSuspended());
            assertEquals(0, ds.getMetrics().getIdleConnections());
            try {
                ds.getConnection();
                fail("挂起期间借连接应超时");
            } catch (SQLTransientConnectionException expected) {
                assertTrue(expected.getMessage().contains("suspended"));
            }

            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<Connection> future = executor.submit(() -> ds.getConnection());
                Thread.sleep(100L);
                assertFalse( future.isDone(), "挂起期间应阻塞");
                ds.resume();
                try (Connection resumed = future.get(3, TimeUnit.SECONDS)) {
                    execute(resumed, "SELECT 1");
                }
            } finally {
                executor.shutdownNow();
            }
        } finally {
            ds.close();
        }
    }

    @Test
    public void abortAndUnwrapAndDataSourceContract() throws Exception {
        ZPoolDataSource ds = new ZPoolDataSource(config("zpool_contract"));
        try {
            assertTrue(ds.isRunning());
            assertTrue(ds.isWrapperFor(ZPoolDataSource.class));
            assertSame(ds, ds.unwrap(ZPoolDataSource.class));
            assertNotNull(ds.getParentLogger());
            ds.setLoginTimeout(5);
            assertEquals(5, ds.getLoginTimeout());
            ds.setLogWriter(null);

            Connection c = ds.getConnection();
            assertTrue(c.isWrapperFor(org.h2.jdbc.JdbcConnection.class));
            assertNotNull(c.unwrap(org.h2.jdbc.JdbcConnection.class));
            assertEquals(c, c);
            assertEquals(c.hashCode(), c.hashCode());
            assertTrue(c.toString().contains("ZPooledConnection"));
            assertEquals(1, ds.getMetrics().getActiveConnections());
            c.abort(Runnable::run);
            assertTrue(c.isClosed());
            assertEquals(0, ds.getMetrics().getActiveConnections());

            try (Connection direct = ds.getConnection("sa", "")) {
                execute(direct, "SELECT 1");
            }
        } finally {
            ds.close();
        }
    }

    @Test
    public void configValidationRejectsInvalidSettings() {
        ZPoolConfig missingUrl = new ZPoolConfig();
        expectIllegalArgument(missingUrl);
        expectIllegalArgument(withMax(0));
        ZPoolConfig minTooLarge = withMax(2);
        minTooLarge.setMinimumIdle(3);
        expectIllegalArgument(minTooLarge);
        ZPoolConfig negativeIdle = withMax(2);
        negativeIdle.setIdleTimeout(-1);
        expectIllegalArgument(negativeIdle);
        ZPoolConfig badIsolation = withMax(2);
        badIsolation.setTransactionIsolation("BOGUS");
        expectIllegalArgument(badIsolation);
    }

    private static ZPoolConfig withMax(int max) {
        ZPoolConfig cfg = config("zpool_cfg_" + System.nanoTime());
        cfg.setMaximumPoolSize(max);
        return cfg;
    }

    private static void expectIllegalArgument(ZPoolConfig cfg) {
        try {
            cfg.validate();
            fail("配置不合法时应抛 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void initializationFailFastAndLazyStartup() throws Exception {
        ZPoolConfig bad = new ZPoolConfig("jdbc:h2:tcp://127.0.0.1:1/does_not_exist");
        bad.setDriverClassName("org.h2.Driver");
        bad.setInitializationFailTimeout(200L);
        bad.setHousekeepingPeriodMs(50L);
        try {
            new ZPoolDataSource(bad);
            fail("初始化快速失败应抛 PoolInitializationException");
        } catch (PoolInitializationException expected) {
            assertNotNull(expected.getCause());
        }

        ZPoolDataSource lazy = new ZPoolDataSource();
        lazy.getPoolConfig().setJdbcUrl("jdbc:h2:tcp://127.0.0.1:1/does_not_exist");
        lazy.getPoolConfig().setDriverClassName("org.h2.Driver");
        lazy.getPoolConfig().setInitializationFailTimeout(0L);
        lazy.getPoolConfig().setConnectionTimeout(300L);
        try {
            lazy.getConnection();
            fail("懒启动取得连接应失败抛 SQLException");
        } catch (SQLException expected) {
            assertNotNull(expected.getMessage());
        } finally {
            lazy.close();
        }
    }

    @Test
    public void credentialsConnectionIsDirectAndClosable() throws Exception {
        ZPoolConfig cfg = config("zpool_credentials");
        cfg.setMaximumPoolSize(1);
        cfg.setMinimumIdle(1);
        ZPoolDataSource ds = new ZPoolDataSource(cfg);
        try {
            try (Connection a = ds.getConnection()) {
                execute(a, "SELECT 1");
            }
            try (Connection b = ds.getConnection("sa", "")) {
                execute(b, "SELECT 1");
            }
            assertEquals(0, ds.getMetrics().getActiveConnections());
            assertTrue(ds.getMetrics().getIdleConnections() >= 1);
        } finally {
            ds.close();
        }
    }
}
