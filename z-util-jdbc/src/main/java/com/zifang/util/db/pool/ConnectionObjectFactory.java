package com.zifang.util.db.pool;

import com.zifang.util.core.pattern.pool.PooledObject;
import com.zifang.util.core.pattern.pool.PooledObjectFactory;
import com.zifang.util.core.pattern.pool.PooledObjectState;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 基于 pattern 模块 {@link PooledObjectFactory} 的物理连接工厂：
 * 负责建连、连接初始化参数应用、活性校验与销毁。
 */
final class ConnectionObjectFactory implements PooledObjectFactory<Connection> {

    private static final long ALIVE_BYPASS_WINDOW_MS = 500L;

    private final ZPoolConfig config;
    private final String poolName;
    private final long maxLifetime;
    private final long idleTimeout;
    private final long keepaliveTime;
    private final String connectionTestQuery;
    private final int validationTimeoutSeconds;
    private final AtomicLong created = new AtomicLong();
    private final AtomicLong destroyed = new AtomicLong();
    private final AtomicLong validationFailures = new AtomicLong();

    ConnectionObjectFactory(ZPoolConfig config) {
        this.config = config;
        this.poolName = config.getPoolName();
        this.maxLifetime = config.getMaxLifetime();
        this.idleTimeout = config.getIdleTimeout();
        this.keepaliveTime = config.getKeepaliveTime();
        this.connectionTestQuery = config.getConnectionTestQuery();
        this.validationTimeoutSeconds = (int) Math.max(1L, Math.min(Integer.MAX_VALUE,
                (config.getValidationTimeout() + 999L) / 1000L));
        if (config.getDriverClassName() != null && !config.getDriverClassName().isEmpty()) {
            try {
                Class.forName(config.getDriverClassName());
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("Failed to load JDBC driver: " + config.getDriverClassName(), e);
            }
        }
    }

    Connection openConnection(String username, String password) throws SQLException {
        DataSource dataSource = config.getDataSource();
        if (dataSource != null) {
            if (username != null || password != null) {
                return dataSource.getConnection(username, password);
            }
            return dataSource.getConnection();
        }
        Properties props = new Properties();
        props.putAll(config.getDataSourceProperties());
        String user = username != null ? username : config.getUsername();
        String pwd = password != null ? password : config.getPassword();
        if (user != null) {
            props.setProperty("user", user);
        }
        if (pwd != null) {
            props.setProperty("password", pwd);
        }
        return DriverManager.getConnection(config.getJdbcUrl(), props);
    }

    void applyConnectionSetup(Connection connection) throws SQLException {
        String initSql = config.getConnectionInitSql();
        if (initSql != null && !initSql.isEmpty()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(initSql);
            }
        }
        if (connection.getAutoCommit() != config.isAutoCommit()) {
            connection.setAutoCommit(config.isAutoCommit());
        }
        if (connection.isReadOnly() != config.isReadOnly()) {
            connection.setReadOnly(config.isReadOnly());
        }
        String isolation = config.getTransactionIsolation();
        if (isolation != null && !isolation.isEmpty()) {
            int level = ZPoolConfig.parseTransactionIsolation(isolation);
            if (connection.getTransactionIsolation() != level) {
                connection.setTransactionIsolation(level);
            }
        }
        if (config.getCatalog() != null && !config.getCatalog().isEmpty()) {
            connection.setCatalog(config.getCatalog());
        }
        if (config.getSchema() != null && !config.getSchema().isEmpty()) {
            connection.setSchema(config.getSchema());
        }
    }

    @Override
    public PooledObject<Connection> makeObject() {
        Connection connection = null;
        try {
            connection = openConnection(null, null);
            applyConnectionSetup(connection);
            created.incrementAndGet();
            return captureEntry(connection);
        } catch (SQLException e) {
            closeQuietly(connection);
            throw new PoolConnectionException("Failed to create connection in " + poolName + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            closeQuietly(connection);
            throw e;
        }
    }

    /**
     * 按当前连接实际状态与配置快照构造池条目（不打开新连接）。
     */
    ConnectionEntry captureEntry(Connection connection) throws SQLException {
        boolean defaultAutoCommit = config.isAutoCommit();
        boolean defaultReadOnly = config.isReadOnly();
        String isolation = config.getTransactionIsolation();
        int defaultIsolation = isolation == null || isolation.isEmpty()
                ? connection.getTransactionIsolation()
                : ZPoolConfig.parseTransactionIsolation(isolation);
        String defaultCatalog = config.getCatalog() != null && !config.getCatalog().isEmpty()
                ? config.getCatalog() : connection.getCatalog();
        String defaultSchema;
        if (config.getSchema() != null && !config.getSchema().isEmpty()) {
            defaultSchema = config.getSchema();
        } else {
            try {
                defaultSchema = connection.getSchema();
            } catch (Throwable ignored) {
                defaultSchema = null;
            }
        }
        return new ConnectionEntry(connection, defaultAutoCommit, defaultReadOnly,
                defaultIsolation, defaultCatalog, defaultSchema);
    }

    @Override
    public void destroyObject(PooledObject<Connection> p) {
        if (p == null || p.getObject() == null) {
            return;
        }
        if (closeQuietly(p.getObject())) {
            destroyed.incrementAndGet();
        }
    }

    @Override
    public boolean validateObject(PooledObject<Connection> p) {
        if (p == null) {
            return false;
        }
        if (p instanceof ConnectionEntry && ((ConnectionEntry) p).isBroken()) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (maxLifetime > 0 && now - p.getCreateTime() > maxLifetime) {
            return false;
        }
        Connection connection = p.getObject();
        if (connection == null) {
            return false;
        }
        if (p.getState() == PooledObjectState.EVICTION) {
            long idleTime = now - p.getLastReturnTime();
            if (idleTimeout > 0 && idleTime > idleTimeout) {
                return false;
            }
            if (keepaliveTime > 0 && idleTime >= keepaliveTime) {
                return ping(connection);
            }
            try {
                return !connection.isClosed();
            } catch (Throwable t) {
                validationFailures.incrementAndGet();
                return false;
            }
        }
        // 借出校验：回到池中不足 alive bypass 窗口的连接无需任何 JDBC 调用，直接放行
        if (now - p.getLastReturnTime() < ALIVE_BYPASS_WINDOW_MS) {
            return true;
        }
        try {
            if (connection.isClosed()) {
                return false;
            }
            return ping(connection);
        } catch (Throwable t) {
            validationFailures.incrementAndGet();
            return false;
        }
    }

    private boolean ping(Connection connection) {
        try {
            if (connectionTestQuery != null && !connectionTestQuery.isEmpty()) {
                try (Statement statement = connection.createStatement()) {
                    statement.setQueryTimeout(validationTimeoutSeconds);
                    statement.execute(connectionTestQuery);
                }
                return true;
            }
            boolean valid = connection.isValid(validationTimeoutSeconds);
            if (!valid) {
                validationFailures.incrementAndGet();
            }
            return valid;
        } catch (Throwable t) {
            validationFailures.incrementAndGet();
            return false;
        }
    }

    @Override
    public void activateObject(PooledObject<Connection> p) {
        // 连接重置由代理归还阶段完成，借出时无需额外操作
    }

    @Override
    public void passivateObject(PooledObject<Connection> p) {
        // 连接重置在代理 close 阶段完成，避免池锁内执行 JDBC 操作
    }

    private static boolean closeQuietly(Connection connection) {
        if (connection == null) {
            return false;
        }
        try {
            connection.close();
        } catch (Throwable ignored) {
            // ignore
        }
        return true;
    }

    long getCreated() { return created.get(); }
    long getDestroyed() { return destroyed.get(); }
    long getValidationFailures() { return validationFailures.get(); }
}
