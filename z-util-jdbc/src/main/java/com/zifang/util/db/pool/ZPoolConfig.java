package com.zifang.util.db.pool;

import com.zifang.util.core.pattern.pool.PoolConfig;

import javax.sql.DataSource;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 连接池配置，字段语义与 HikariCP 对齐，最终映射为 pattern 模块的 {@link PoolConfig}。
 */
public class ZPoolConfig {

    private static final AtomicInteger POOL_COUNTER = new AtomicInteger(1);

    private String poolName = "z-pool-" + POOL_COUNTER.getAndIncrement();
    private String jdbcUrl;
    private String driverClassName;
    private String username;
    private String password;
    private DataSource dataSource;
    private final Properties dataSourceProperties = new Properties();

    private int maximumPoolSize = 10;
    private int minimumIdle = -1;
    private long connectionTimeout = 30_000L;
    private long validationTimeout = 5_000L;
    private long idleTimeout = 600_000L;
    private long maxLifetime = 1_800_000L;
    private long keepaliveTime = 0L;
    private long leakDetectionThreshold = 0L;
    private long initializationFailTimeout = 1L;
    private long housekeepingPeriodMs = 30_000L;

    private String connectionTestQuery;
    private String connectionInitSql;
    private boolean autoCommit = true;
    private boolean readOnly = false;
    private String transactionIsolation;
    private String catalog;
    private String schema;
    private boolean allowPoolSuspension = false;
    private boolean registerMbeans = false;

    public ZPoolConfig() {
    }

    public ZPoolConfig(String jdbcUrl) {
        this.jdbcUrl = jdbcUrl;
    }

    public static ZPoolConfig create() {
        return new ZPoolConfig();
    }

    /**
     * 校验并规范化配置，随后生成 pattern 模块使用的对象池配置。
     */
    public PoolConfig validateAndToPoolConfig() {
        validate();
        PoolConfig poolConfig = new PoolConfig();
        poolConfig.setMaxTotal(maximumPoolSize);
        poolConfig.setMaxIdle(maximumPoolSize);
        // minIdle 由连接池层按连接生命周期自行维护，避免构造期吞掉建连异常
        poolConfig.setMinIdle(0);
        poolConfig.setMaxWaitMillis((int) Math.min(connectionTimeout, Integer.MAX_VALUE));
        poolConfig.setBlockWhenExhausted(true);
        // 对象池借出时触发工厂内的 Hikari 风格活性校验（带 500ms alive bypass）
        poolConfig.setTestOnBorrow(true);
        poolConfig.setTestOnReturn(false);
        poolConfig.setTestWhileIdle(true);
        poolConfig.setDurationBetweenEvictionRuns(housekeepingPeriodMs);
        return poolConfig;
    }

    public void validate() {
        if ((jdbcUrl == null || jdbcUrl.isEmpty()) && dataSource == null) {
            throw new IllegalArgumentException("jdbcUrl or dataSource must be set");
        }
        if (maximumPoolSize < 1) {
            throw new IllegalArgumentException("maximumPoolSize must be greater than 0");
        }
        int effectiveMinIdle = getMinimumIdle();
        if (effectiveMinIdle < 0 || effectiveMinIdle > maximumPoolSize) {
            throw new IllegalArgumentException(
                    "minimumIdle must be between 0 and maximumPoolSize, was " + effectiveMinIdle);
        }
        if (connectionTimeout <= 0) {
            throw new IllegalArgumentException("connectionTimeout must be greater than 0");
        }
        if (validationTimeout <= 0) {
            throw new IllegalArgumentException("validationTimeout must be greater than 0");
        }
        if (idleTimeout < 0) {
            throw new IllegalArgumentException("idleTimeout must not be negative");
        }
        if (maxLifetime < 0) {
            throw new IllegalArgumentException("maxLifetime must not be negative");
        }
        if (keepaliveTime < 0) {
            throw new IllegalArgumentException("keepaliveTime must not be negative");
        }
        if (leakDetectionThreshold < 0) {
            throw new IllegalArgumentException("leakDetectionThreshold must not be negative");
        }
        if (housekeepingPeriodMs <= 0) {
            throw new IllegalArgumentException("housekeepingPeriodMs must be greater than 0");
        }
        if (transactionIsolation != null && !transactionIsolation.isEmpty()) {
            parseTransactionIsolation(transactionIsolation);
        }
    }

    public int getEffectiveMinimumIdle() {
        return minimumIdle < 0 ? maximumPoolSize : minimumIdle;
    }

    public int getMinimumIdle() {
        return minimumIdle < 0 ? maximumPoolSize : minimumIdle;
    }

    public void setMinimumIdle(int minimumIdle) {
        this.minimumIdle = minimumIdle;
    }

    public static int parseTransactionIsolation(String level) {
        switch (level.trim().toUpperCase()) {
            case "NONE":
                return java.sql.Connection.TRANSACTION_NONE;
            case "READ_UNCOMMITTED":
                return java.sql.Connection.TRANSACTION_READ_UNCOMMITTED;
            case "READ_COMMITTED":
                return java.sql.Connection.TRANSACTION_READ_COMMITTED;
            case "REPEATABLE_READ":
                return java.sql.Connection.TRANSACTION_REPEATABLE_READ;
            case "SERIALIZABLE":
                return java.sql.Connection.TRANSACTION_SERIALIZABLE;
            default:
                throw new IllegalArgumentException("Unknown transaction isolation: " + level);
        }
    }

    public String getPoolName() { return poolName; }
    public void setPoolName(String poolName) { this.poolName = poolName; }

    public String getJdbcUrl() { return jdbcUrl; }
    public void setJdbcUrl(String jdbcUrl) { this.jdbcUrl = jdbcUrl; }
    public void setJdbcURL(String jdbcUrl) { this.jdbcUrl = jdbcUrl; }

    public String getDriverClassName() { return driverClassName; }
    public void setDriverClassName(String driverClassName) { this.driverClassName = driverClassName; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public DataSource getDataSource() { return dataSource; }
    public void setDataSource(DataSource dataSource) { this.dataSource = dataSource; }

    public Properties getDataSourceProperties() { return dataSourceProperties; }
    public void addDataSourceProperty(String key, Object value) {
        dataSourceProperties.put(key, value);
    }

    public int getMaximumPoolSize() { return maximumPoolSize; }
    public void setMaximumPoolSize(int maximumPoolSize) { this.maximumPoolSize = maximumPoolSize; }

    public long getConnectionTimeout() { return connectionTimeout; }
    public void setConnectionTimeout(long connectionTimeout) { this.connectionTimeout = connectionTimeout; }

    public long getValidationTimeout() { return validationTimeout; }
    public void setValidationTimeout(long validationTimeout) { this.validationTimeout = validationTimeout; }

    public long getIdleTimeout() { return idleTimeout; }
    public void setIdleTimeout(long idleTimeout) { this.idleTimeout = idleTimeout; }

    public long getMaxLifetime() { return maxLifetime; }
    public void setMaxLifetime(long maxLifetime) { this.maxLifetime = maxLifetime; }

    public long getKeepaliveTime() { return keepaliveTime; }
    public void setKeepaliveTime(long keepaliveTime) { this.keepaliveTime = keepaliveTime; }

    public long getLeakDetectionThreshold() { return leakDetectionThreshold; }
    public void setLeakDetectionThreshold(long leakDetectionThreshold) { this.leakDetectionThreshold = leakDetectionThreshold; }

    public long getInitializationFailTimeout() { return initializationFailTimeout; }
    public void setInitializationFailTimeout(long initializationFailTimeout) { this.initializationFailTimeout = initializationFailTimeout; }

    public long getHousekeepingPeriodMs() { return housekeepingPeriodMs; }
    public void setHousekeepingPeriodMs(long housekeepingPeriodMs) { this.housekeepingPeriodMs = housekeepingPeriodMs; }

    public String getConnectionTestQuery() { return connectionTestQuery; }
    public void setConnectionTestQuery(String connectionTestQuery) { this.connectionTestQuery = connectionTestQuery; }

    public String getConnectionInitSql() { return connectionInitSql; }
    public void setConnectionInitSql(String connectionInitSql) { this.connectionInitSql = connectionInitSql; }

    public boolean isAutoCommit() { return autoCommit; }
    public void setAutoCommit(boolean autoCommit) { this.autoCommit = autoCommit; }

    public boolean isReadOnly() { return readOnly; }
    public void setReadOnly(boolean readOnly) { this.readOnly = readOnly; }

    public String getTransactionIsolation() { return transactionIsolation; }
    public void setTransactionIsolation(String transactionIsolation) { this.transactionIsolation = transactionIsolation; }

    public String getCatalog() { return catalog; }
    public void setCatalog(String catalog) { this.catalog = catalog; }

    public String getSchema() { return schema; }
    public void setSchema(String schema) { this.schema = schema; }

    public boolean isAllowPoolSuspension() { return allowPoolSuspension; }
    public void setAllowPoolSuspension(boolean allowPoolSuspension) { this.allowPoolSuspension = allowPoolSuspension; }

    public boolean isRegisterMbeans() { return registerMbeans; }
    public void setRegisterMbeans(boolean registerMbeans) { this.registerMbeans = registerMbeans; }

    @Override
    public String toString() {
        return "ZPoolConfig{poolName='" + poolName + "', jdbcUrl='" + jdbcUrl
                + "', maximumPoolSize=" + maximumPoolSize + ", minimumIdle=" + getMinimumIdle() + '}';
    }
}
