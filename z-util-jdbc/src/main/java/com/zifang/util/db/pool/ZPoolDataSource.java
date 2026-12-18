package com.zifang.util.db.pool;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Logger;

/**
 * Hikari 风格连接池 DataSource，底层连接池由 z-util-pattern-pool 的对象池能力扩展而来。
 * 支持默认构造（懒启动）与带配置构造（立即启动并执行初始化快速失败）。
 */
public class ZPoolDataSource implements DataSource, java.io.Closeable {

    private static final Logger PARENT_LOGGER = Logger.getLogger("com.zifang.util.db.pool");

    private final ZPoolConfig config;
    private volatile ZConnectionPool pool;
    private PrintWriter logWriter;
    private int loginTimeout;

    public ZPoolDataSource() {
        this.config = new ZPoolConfig();
    }

    public ZPoolDataSource(String jdbcUrl) {
        this();
        this.config.setJdbcUrl(jdbcUrl);
    }

    public ZPoolDataSource(ZPoolConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        this.config = config;
        // 显式传入配置时立即启动连接池（与 HikariDataSource(HikariConfig) 行为一致）
        this.pool = new ZConnectionPool(config);
    }

    public ZPoolConfig getPoolConfig() {
        return config;
    }

    private ZConnectionPool getPool() throws SQLException {
        ZConnectionPool current = pool;
        if (current == null) {
            synchronized (this) {
                current = pool;
                if (current == null) {
                    try {
                        current = new ZConnectionPool(config);
                    } catch (RuntimeException e) {
                        throw new SQLException("Failed to initialize connection pool " + config.getPoolName()
                                + ": " + e.getMessage(), "08001", e);
                    }
                    pool = current;
                }
            }
        }
        if (current.isClosed()) {
            throw new SQLException("ZPool " + config.getPoolName() + " has been closed");
        }
        return current;
    }

    public ZConnectionPool getPoolInternal() throws SQLException {
        return getPool();
    }

    public boolean isClosed() {
        ZConnectionPool current = pool;
        return current != null && current.isClosed();
    }

    public boolean isRunning() {
        ZConnectionPool current = pool;
        return current != null && !current.isClosed();
    }

    public ZPoolMetrics getMetrics() {
        ZConnectionPool current = pool;
        if (current == null) {
            return new ZPoolMetrics(config.getPoolName(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false);
        }
        return current.getMetrics();
    }

    public void suspend() throws SQLException {
        getPool().suspend();
    }

    public void resume() throws SQLException {
        getPool().resume();
    }

    @Override
    public Connection getConnection() throws SQLException {
        ZConnectionPool current = pool;
        if (current == null) {
            current = initializePool();
        }
        return current.getConnection();
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        ZConnectionPool current = pool;
        if (current == null) {
            current = initializePool();
        }
        return current.getConnection(username, password);
    }

    private ZConnectionPool initializePool() throws SQLException {
        synchronized (this) {
            if (pool == null) {
                try {
                    pool = new ZConnectionPool(config);
                } catch (RuntimeException e) {
                    throw new SQLException("Failed to initialize connection pool " + config.getPoolName()
                            + ": " + e.getMessage(), "08001", e);
                }
            }
            return pool;
        }
    }

    @Override
    public PrintWriter getLogWriter() {
        return logWriter;
    }

    @Override
    public void setLogWriter(PrintWriter out) {
        this.logWriter = out;
    }

    @Override
    public void setLoginTimeout(int seconds) {
        this.loginTimeout = seconds;
    }

    @Override
    public int getLoginTimeout() {
        return loginTimeout;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return PARENT_LOGGER;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return (T) this;
        }
        throw new SQLException("ZPoolDataSource does not wrap " + iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
        return iface.isInstance(this);
    }

    @Override
    public void close() {
        ZConnectionPool current = pool;
        if (current != null) {
            current.close();
        }
    }
}
