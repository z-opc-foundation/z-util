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
class ConnectionObjectFactory implements PooledObjectFactory<Connection> {

    private static final long ALIVE_BYPASS_WINDOW_MS = 500L;

    private final ZPoolConfig config;
    private final String poolName;
    private final AtomicLong created = new AtomicLong();
    private final AtomicLong destroyed = new AtomicLong();
    private final AtomicLong validationFailures = new AtomicLong();

    ConnectionObjectFactory(ZPoolConfig config) {
        this.config = config;
        this.poolName = config.getPoolName();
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
            return new PooledObject<>(connection);
        } catch (SQLException e) {
            closeQuietly(connection);
            throw new PoolConnectionException("Failed to create connection in " + poolName + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            closeQuietly(connection);
            throw e;
        }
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
        Connection connection = p == null ? null : p.getObject();
        if (connection == null) {
            return false;
        }
        try {
            if (connection.isClosed()) {
                return false;
            }
            long now = System.currentTimeMillis();
            long maxLifetime = config.getMaxLifetime();
            if (maxLifetime > 0 && now - p.getCreateTime() > maxLifetime) {
                return false;
            }
            boolean evictionTest = p.getState() == PooledObjectState.EVICTION;
            long idleTime = p.getIdleTime();
            if (evictionTest) {
                long idleTimeout = config.getIdleTimeout();
                if (idleTimeout > 0 && idleTime > idleTimeout) {
                    return false;
                }
                long keepalive = config.getKeepaliveTime();
                if (keepalive > 0 && idleTime >= keepalive) {
                    return ping(connection);
                }
                return true;
            }
            // 借出校验：回到池中不足 alive bypass 窗口的连接直接放行，降低开销
            if (idleTime < ALIVE_BYPASS_WINDOW_MS) {
                return true;
            }
            return ping(connection);
        } catch (Throwable t) {
            validationFailures.incrementAndGet();
            return false;
        }
    }

    private boolean ping(Connection connection) {
        try {
            String testQuery = config.getConnectionTestQuery();
            if (testQuery != null && !testQuery.isEmpty()) {
                try (Statement statement = connection.createStatement()) {
                    statement.setQueryTimeout((int) Math.max(1, (config.getValidationTimeout() + 999) / 1000));
                    statement.execute(testQuery);
                }
                return true;
            }
            int timeoutSeconds = (int) Math.max(1, Math.min(Integer.MAX_VALUE,
                    (config.getValidationTimeout() + 999) / 1000));
            boolean valid = connection.isValid(timeoutSeconds);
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
