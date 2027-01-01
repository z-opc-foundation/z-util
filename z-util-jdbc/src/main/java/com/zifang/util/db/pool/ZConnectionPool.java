package com.zifang.util.db.pool;

import com.zifang.util.core.pattern.pool.ConcurrentObjectPool;
import com.zifang.util.core.pattern.pool.PoolConfig;
import com.zifang.util.core.pattern.pool.PooledObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;

/**
 * 连接池核心：基于 z-util-pattern-pool 的 {@link ConcurrentObjectPool} / {@link PoolConfig} 扩展出
 * Hikari 风格的连接生命周期管理（超时、校验、空闲/最长存活淘汰、保活、泄漏检测、挂起与指标）。
 * 借还快路径对齐 HikariCP：线程本地栈/CAS 抢占、具体代理类无反射分配、状态脏标记按需重置。
 */
public class ZConnectionPool implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ZConnectionPool.class);

    private final ZPoolConfig config;
    private final ConnectionObjectFactory factory;
    private final ConcurrentObjectPool<Connection> objectPool;
    /** 维护所有借出中的连接代理：泄漏检测、优雅关闭等待归还均依赖它。 */
    private final Map<ZPooledConnection, Boolean> activeConnections;

    private final LongAdder discardedCount = new LongAdder();
    private final LongAdder acquireTimeoutCount = new LongAdder();
    private final LongAdder leakDetections = new LongAdder();
    private final AtomicBoolean fillScheduled = new AtomicBoolean();

    private final Object suspendMonitor = new Object();
    private final Object closeLock = new Object();
    private volatile boolean suspended;
    private volatile boolean closed;
    private volatile boolean poolClosed;

    private ScheduledExecutorService housekeeper;

    public ZConnectionPool(ZPoolConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        this.config = config;
        PoolConfig poolConfig = config.validateAndToPoolConfig();
        this.factory = new ConnectionObjectFactory(config);
        this.objectPool = new ConcurrentObjectPool<>(factory, poolConfig);
        this.activeConnections = new ConcurrentHashMap<>();
        try {
            initialize();
        } catch (RuntimeException e) {
            try {
                objectPool.close();
            } catch (RuntimeException closeError) {
                log.warn("{} - Error closing object pool after init failure", config.getPoolName(), closeError);
            }
            throw e;
        }
    }

    private void initialize() {
        long initFailTimeout = config.getInitializationFailTimeout();
        if (initFailTimeout != 0) {
            long deadline = initFailTimeout > 0 ? System.currentTimeMillis() + initFailTimeout : 0L;
            Throwable lastError = null;
            while (true) {
                try {
                    objectPool.addEntry();
                    lastError = null;
                    break;
                } catch (Throwable t) {
                    lastError = t;
                    if (initFailTimeout < 0 || System.currentTimeMillis() >= deadline) {
                        break;
                    }
                    try {
                        Thread.sleep(20L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (lastError != null) {
                throw new PoolInitializationException(
                        "Failed to initialize pool " + config.getPoolName() + ": " + lastError.getMessage(), lastError);
            }
        }
        this.housekeeper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, config.getPoolName() + "-housekeeper");
            t.setDaemon(true);
            return t;
        });
        ensureMinIdleAsync();
        housekeeper.scheduleWithFixedDelay(this::housekeep,
                config.getHousekeepingPeriodMs(), config.getHousekeepingPeriodMs(), TimeUnit.MILLISECONDS);
    }

    public Connection getConnection() throws SQLException {
        if (closed) {
            throw new SQLException("ZPool " + config.getPoolName() + " has been closed");
        }
        if (suspended) {
            awaitResume();
        }
        try {
            PooledObject<Connection> borrowed = objectPool.borrowEntry();
            ConnectionEntry entry = (ConnectionEntry) borrowed;
            ZPooledConnection proxy = new ZPooledConnection(this, entry, true);
            boolean rejected;
            synchronized (closeLock) {
                rejected = closed;
                if (!rejected) {
                    activeConnections.put(proxy, Boolean.TRUE);
                }
            }
            if (rejected) {
                try {
                    objectPool.invalidateEntry(entry);
                } catch (Exception t) {
                    log.warn("{} - Failed to invalidate connection borrowed during close: {}",
                            config.getPoolName(), t.getMessage());
                }
                finishCloseIfDrained();
                throw new SQLException("ZPool " + config.getPoolName() + " has been closed");
            }
            return proxy;
        } catch (NoSuchElementException e) {
            acquireTimeoutCount.increment();
            throw new SQLTransientConnectionException(
                    config.getPoolName() + " - Connection is not available, request timed out after "
                            + config.getConnectionTimeout() + "ms (total=" + getNumTotal()
                            + ", active=" + getNumActive() + ", idle=" + getNumIdle()
                            + ", waiting=" + objectPool.getNumWaiters() + ")", "08001", e);
        } catch (SQLException e) {
            throw e;
        } catch (PoolConnectionException e) {
            throw e.getSqlException();
        } catch (IllegalStateException e) {
            throw new SQLException("ZPool " + config.getPoolName() + " is closed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLTransientConnectionException(
                    config.getPoolName() + " - Interrupted while waiting for a connection", "08001", e);
        } catch (Exception e) {
            throw new SQLException("Failed to obtain connection from " + config.getPoolName() + ": " + e.getMessage(), e);
        }
    }

    Connection getConnection(String username, String password) throws SQLException {
        if (username == null && password == null) {
            return getConnection();
        }
        if (closed) {
            throw new SQLException("ZPool " + config.getPoolName() + " has been closed");
        }
        try {
            Connection physical = factory.openConnection(username, password);
            factory.applyConnectionSetup(physical);
            ConnectionEntry entry = factory.captureEntry(physical);
            return new ZPooledConnection(this, entry, false);
        } catch (PoolConnectionException e) {
            throw e.getSqlException();
        } catch (SQLException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new SQLException("Failed to open connection with credentials: " + e.getMessage(), e);
        }
    }

    void recycle(ZPooledConnection proxy, ConnectionEntry entry) {
        activeConnections.remove(proxy);
        if (closed || entry.isBroken()) {
            discardedCount.increment();
            try {
                objectPool.invalidateEntry(entry);
            } catch (Exception t) {
                log.warn("{} - Failed to invalidate connection", config.getPoolName(), t);
            }
            if (closed) {
                finishCloseIfDrained();
            }
            return;
        }
        try {
            objectPool.returnEntry(entry);
        } catch (Exception t) {
            discardedCount.increment();
            log.warn("{} - Failed to return connection, evicting physical connection",
                    config.getPoolName(), t);
            try {
                objectPool.invalidateEntry(entry);
            } catch (Exception ignored) {
                log.warn("{} - Failed to invalidate broken connection after return failure",
                        config.getPoolName(), ignored);
            }
        }
    }

    private void finishCloseIfDrained() {
        boolean shouldClose = false;
        synchronized (closeLock) {
            if (closed && !poolClosed && activeConnections.isEmpty()) {
                poolClosed = true;
                shouldClose = true;
            }
        }
        if (!shouldClose) {
            return;
        }
        try {
            objectPool.close();
        } catch (Exception t) {
            log.warn("{} - Error while closing object pool", config.getPoolName(), t);
        }
    }

    public void suspend() {
        if (!config.isAllowPoolSuspension()) {
            throw new IllegalStateException("Suspend/resume not enabled, set allowPoolSuspension=true");
        }
        suspended = true;
        try {
            objectPool.clear();
        } catch (Exception e) {
            log.warn("{} - Failed to clear idle connections during suspend", config.getPoolName(), e);
        }
    }

    public void resume() {
        if (!config.isAllowPoolSuspension()) {
            throw new IllegalStateException("Suspend/resume not enabled, set allowPoolSuspension=true");
        }
        suspended = false;
        synchronized (suspendMonitor) {
            suspendMonitor.notifyAll();
        }
        ensureMinIdleAsync();
    }

    public boolean isSuspended() {
        return suspended;
    }

    public boolean isClosed() {
        return closed;
    }

    boolean isLeakDetectionEnabled() {
        return config.getLeakDetectionThreshold() > 0;
    }

    private void awaitResume() throws SQLException {
        long deadline = System.currentTimeMillis() + config.getConnectionTimeout();
        synchronized (suspendMonitor) {
            while (suspended && !closed) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    acquireTimeoutCount.increment();
                    throw new SQLTransientConnectionException(
                            config.getPoolName() + " - Connection is not available, pool is suspended", "08001");
                }
                try {
                    suspendMonitor.wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new SQLTransientConnectionException(
                            config.getPoolName() + " - Interrupted while pool is suspended", "08001", e);
                }
            }
        }
    }

    private void housekeep() {
        try {
            if (closed || suspended) {
                return;
            }
            ensureMinIdle();
            detectLeaks();
        } catch (RuntimeException t) {
            log.warn("{} - Housekeeper task error", config.getPoolName(), t);
        }
    }

    private void ensureMinIdleAsync() {
        if (closed || suspended || config.getMinimumIdle() <= 0) {
            return;
        }
        if (objectPool.getNumIdle() + objectPool.getNumActive() >= config.getMinimumIdle()) {
            return;
        }
        if (fillScheduled.compareAndSet(false, true)) {
            ScheduledExecutorService executor = housekeeper;
            if (executor == null || executor.isShutdown()) {
                fillScheduled.set(false);
                return;
            }
            try {
                executor.execute(() -> {
                    try {
                        ensureMinIdle();
                    } finally {
                        fillScheduled.set(false);
                    }
                });
            } catch (RejectedExecutionException e) {
                fillScheduled.set(false);
            }
        }
    }

    private void ensureMinIdle() {
        int minIdle = config.getMinimumIdle();
        if (minIdle <= 0) {
            return;
        }
        int attempts = 0;
        while (!closed && !suspended
                && objectPool.getNumTotal() < minIdle
                && objectPool.getNumTotal() < config.getMaximumPoolSize()
                && attempts < minIdle + 2) {
            attempts++;
            int before = objectPool.getNumTotal();
            try {
                objectPool.addEntry();
            } catch (Exception t) {
                log.warn("{} - Failed to fill minimumIdle", config.getPoolName(), t);
                return;
            }
            if (objectPool.getNumTotal() <= before) {
                return;
            }
        }
    }

    private void detectLeaks() {
        long threshold = config.getLeakDetectionThreshold();
        if (threshold <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        for (ZPooledConnection connection : activeConnections.keySet()) {
            if (connection.isClosed()) {
                continue;
            }
            long borrowedFor = now - connection.getBorrowTime();
            if (borrowedFor > threshold && connection.markLeakReported()) {
                leakDetections.increment();
                log.warn("{} - Connection leak detection triggered, connection borrowed for {} ms",
                        config.getPoolName(), borrowedFor, connection.getBorrowStack());
            }
        }
    }

    public ZPoolMetrics getMetrics() {
        int active = objectPool.getNumActive();
        long released = objectPool.getCompletedReturns() + discardedCount.sum();
        return new ZPoolMetrics(
                config.getPoolName(),
                active,
                objectPool.getNumIdle(),
                getNumTotal(),
                objectPool.getNumWaiters(),
                factory.getCreated(),
                factory.getDestroyed(),
                released + active,
                released,
                acquireTimeoutCount.sum(),
                factory.getValidationFailures(),
                objectPool.getTotalWaitMillis(),
                leakDetections.sum(),
                suspended);
    }

    public int getNumActive() {
        return objectPool.getNumActive();
    }

    public int getNumIdle() {
        return objectPool.getNumIdle();
    }

    public int getNumTotal() {
        return objectPool.getNumTotal();
    }

    public ZPoolConfig getConfig() {
        return config;
    }

    public String getPoolName() {
        return config.getPoolName();
    }

    @Override
    public void close() {
        synchronized (closeLock) {
            if (closed) {
                return;
            }
            closed = true;
        }
        suspended = false;
        synchronized (suspendMonitor) {
            suspendMonitor.notifyAll();
        }
        ScheduledExecutorService executor = housekeeper;
        if (executor != null) {
            executor.shutdownNow();
        }
        // 先清空空闲连接；仍在借出的连接等待归还时回收，避免底层对象池立即销毁使用中的连接
        try {
            objectPool.clear();
        } catch (RuntimeException t) {
            log.warn("{} - Error clearing idle connections during close", config.getPoolName(), t);
        }
        finishCloseIfDrained();
    }
}
