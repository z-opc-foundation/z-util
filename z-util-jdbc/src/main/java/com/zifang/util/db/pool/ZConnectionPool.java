package com.zifang.util.db.pool;

import com.zifang.util.core.pattern.pool.PoolConfig;
import com.zifang.util.core.pattern.pool.StackObjectPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 连接池核心：基于 z-util-pattern-pool 的 {@link StackObjectPool} / {@link PoolConfig} 扩展出
 * Hikari 风格的连接生命周期管理（超时、校验、空闲/最长存活淘汰、保活、泄漏检测、挂起与指标）。
 */
public class ZConnectionPool implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ZConnectionPool.class);

    private final ZPoolConfig config;
    private final ConnectionObjectFactory factory;
    private final StackObjectPool<Connection> objectPool;
    private final Map<Connection, ZPooledConnectionHandler> activeConnections = new ConcurrentHashMap<>();

    private final AtomicInteger waitingThreads = new AtomicInteger();
    private final AtomicLong acquiredCount = new AtomicLong();
    private final AtomicLong releasedCount = new AtomicLong();
    private final AtomicLong acquireTimeoutCount = new AtomicLong();
    private final AtomicLong totalBorrowWaitMs = new AtomicLong();
    private final AtomicLong leakDetections = new AtomicLong();
    private final AtomicBoolean fillScheduled = new AtomicBoolean();

    private final Object suspendMonitor = new Object();
    private volatile boolean suspended;
    private volatile boolean closed;

    private ScheduledExecutorService housekeeper;

    public ZConnectionPool(ZPoolConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        this.config = config;
        PoolConfig poolConfig = config.validateAndToPoolConfig();
        this.factory = new ConnectionObjectFactory(config);
        // 连接池复用 pattern 模块的栈式对象池：把 Hikari 配置映射为 PoolConfig
        this.objectPool = new StackObjectPool<>(factory, poolConfig);
        try {
            initialize();
        } catch (RuntimeException e) {
            try {
                objectPool.close();
            } catch (Throwable ignored) {
                // ignore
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
                    objectPool.addObject();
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
        checkOpen();
        awaitResume();
        if (closed) {
            throw new SQLException("ZPool " + config.getPoolName() + " has been closed");
        }
        long start = System.currentTimeMillis();
        waitingThreads.incrementAndGet();
        try {
            Connection physical = objectPool.borrowObject();
            if (closed) {
                try {
                    objectPool.invalidateObject(physical);
                } catch (Throwable ignored) {
                    // ignore
                }
                throw new SQLException("ZPool " + config.getPoolName() + " has been closed");
            }
            ZPooledConnectionHandler handler = new ZPooledConnectionHandler(
                    this, physical, true, config.getLeakDetectionThreshold() > 0);
            Connection proxy = (Connection) Proxy.newProxyInstance(
                    ZPooledConnectionHandler.class.getClassLoader(),
                    new Class<?>[]{Connection.class}, handler);
            handler.bindProxy(proxy);
            activeConnections.put(proxy, handler);
            acquiredCount.incrementAndGet();
            ensureMinIdleAsync();
            return proxy;
        } catch (NoSuchElementException e) {
            acquireTimeoutCount.incrementAndGet();
            throw new SQLTransientConnectionException(
                    config.getPoolName() + " - Connection is not available, request timed out after "
                            + config.getConnectionTimeout() + "ms (total=" + getNumTotal()
                            + ", active=" + getNumActive() + ", idle=" + getNumIdle()
                            + ", waiting=" + waitingThreads.get() + ")", "08001", e);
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
        } finally {
            waitingThreads.decrementAndGet();
            totalBorrowWaitMs.addAndGet(Math.max(0L, System.currentTimeMillis() - start));
        }
    }

    Connection getConnection(String username, String password) throws SQLException {
        if (username == null && password == null) {
            return getConnection();
        }
        checkOpen();
        try {
            Connection physical = factory.openConnection(username, password);
            factory.applyConnectionSetup(physical);
            ZPooledConnectionHandler handler = new ZPooledConnectionHandler(this, physical, false, false);
            Connection proxy = (Connection) Proxy.newProxyInstance(
                    ZPooledConnectionHandler.class.getClassLoader(),
                    new Class<?>[]{Connection.class}, handler);
            handler.bindProxy(proxy);
            return proxy;
        } catch (PoolConnectionException e) {
            throw e.getSqlException();
        } catch (SQLException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new SQLException("Failed to open connection with credentials: " + e.getMessage(), e);
        }
    }

    void releaseConnection(ZPooledConnectionHandler handler) {
        Connection physical = handler.getDelegate();
        try {
            if (closed) {
                try {
                    objectPool.invalidateObject(physical);
                } catch (Throwable ignored) {
                    // ignore
                }
                return;
            }
            handler.resetConnectionState();
            objectPool.returnObject(physical);
        } catch (Throwable t) {
            log.debug("{} - Failed to reset/return connection, evicting physical connection: {}",
                    config.getPoolName(), t.getMessage());
            try {
                objectPool.invalidateObject(physical);
            } catch (Throwable ignored) {
                // ignore
            }
        } finally {
            releasedCount.incrementAndGet();
            Connection proxy = handler.getProxy();
            if (proxy != null) {
                activeConnections.remove(proxy);
            }
        }
    }

    void abortConnection(ZPooledConnectionHandler handler) {
        Connection proxy = handler.getProxy();
        if (proxy != null) {
            activeConnections.remove(proxy);
        }
        try {
            objectPool.invalidateObject(handler.getDelegate());
        } catch (Throwable t) {
            log.debug("{} - Failed to abort connection: {}", config.getPoolName(), t.getMessage());
        }
        releasedCount.incrementAndGet();
    }

    public void suspend() {
        if (!config.isAllowPoolSuspension()) {
            throw new IllegalStateException("Suspend/resume not enabled, set allowPoolSuspension=true");
        }
        suspended = true;
        try {
            objectPool.clear();
        } catch (Exception e) {
            log.debug("{} - Failed to clear idle connections during suspend: {}", config.getPoolName(), e.getMessage());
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

    private void awaitResume() throws SQLException {
        if (!suspended) {
            return;
        }
        long deadline = System.currentTimeMillis() + config.getConnectionTimeout();
        synchronized (suspendMonitor) {
            while (suspended && !closed) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    acquireTimeoutCount.incrementAndGet();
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

    private void checkOpen() throws SQLException {
        if (closed) {
            throw new SQLException("ZPool " + config.getPoolName() + " has been closed");
        }
    }

    private void housekeep() {
        try {
            if (closed || suspended) {
                return;
            }
            ensureMinIdle();
            detectLeaks();
        } catch (Throwable t) {
            log.debug("{} - Housekeeper task error: {}", config.getPoolName(), t.getMessage());
        }
    }

    private void ensureMinIdleAsync() {
        if (closed || suspended || config.getMinimumIdle() <= 0) {
            return;
        }
        if (getNumTotal() >= config.getMinimumIdle()) {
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
                && getNumTotal() < minIdle
                && getNumTotal() < config.getMaximumPoolSize()
                && attempts < minIdle + 2) {
            attempts++;
            int before = getNumTotal();
            try {
                objectPool.addObject();
            } catch (Throwable t) {
                log.debug("{} - Failed to fill minimumIdle: {}", config.getPoolName(), t.getMessage());
                return;
            }
            if (getNumTotal() <= before) {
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
        for (ZPooledConnectionHandler handler : activeConnections.values()) {
            if (handler.isClosed()) {
                continue;
            }
            long borrowedFor = now - handler.getBorrowTime();
            if (borrowedFor > threshold && handler.markLeakReported()) {
                leakDetections.incrementAndGet();
                log.warn("{} - Connection leak detection triggered, connection borrowed for {} ms",
                        config.getPoolName(), borrowedFor, handler.getBorrowStack());
            }
        }
    }

    public ZPoolMetrics getMetrics() {
        return new ZPoolMetrics(
                config.getPoolName(),
                objectPool.getNumActive(),
                objectPool.getNumIdle(),
                getNumTotal(),
                waitingThreads.get(),
                factory.getCreated(),
                factory.getDestroyed(),
                acquiredCount.get(),
                releasedCount.get(),
                acquireTimeoutCount.get(),
                factory.getValidationFailures(),
                totalBorrowWaitMs.get(),
                leakDetections.get(),
                suspended);
    }

    public int getNumActive() {
        return objectPool.getNumActive();
    }

    public int getNumIdle() {
        return objectPool.getNumIdle();
    }

    public int getNumTotal() {
        return objectPool.getNumActive() + objectPool.getNumIdle();
    }

    public ZPoolConfig getConfig() {
        return config;
    }

    public String getPoolName() {
        return config.getPoolName();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        suspended = false;
        synchronized (suspendMonitor) {
            suspendMonitor.notifyAll();
        }
        ScheduledExecutorService executor = housekeeper;
        if (executor != null) {
            executor.shutdownNow();
        }
        List<ZPooledConnectionHandler> handlers = new ArrayList<>(activeConnections.values());
        for (ZPooledConnectionHandler handler : handlers) {
            handler.markClosedExternally();
            try {
                objectPool.invalidateObject(handler.getDelegate());
            } catch (Throwable ignored) {
                // ignore
            }
        }
        activeConnections.clear();
        try {
            objectPool.close();
        } catch (Throwable t) {
            log.debug("{} - Error while closing object pool: {}", config.getPoolName(), t.getMessage());
        }
    }
}
