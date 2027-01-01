package com.zifang.util.db.sharding.jdbc;

import com.zifang.util.db.sharding.config.ShardingRuleConfiguration;
import com.zifang.util.db.sharding.merge.QueryResult;
import com.zifang.util.db.sharding.rule.ShardingRule;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ParameterMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * ShardingSphere 风格的分片 JDBC 门面：对外是一个标准 {@link DataSource}，
 * 内部按 {@link ShardingRule} 解析 SQL、路由到物理数据源/表、改写 SQL 并归并结果。
 * <p>
 * 用法：
 * <pre>
 * ShardingRule rule = ShardingRule.build(new ShardingRuleConfiguration()
 *         .dataSourceNames("ds_0", "ds_1")
 *         .addTable(new TableRuleConfiguration("t_order")
 *                 .actualDataNodes("ds_${0..1}.t_order_${0..3}")
 *                 .databaseStrategy(ShardingStrategyConfiguration.standard("user_id", new ModShardingAlgorithm()))
 *                 .tableStrategy(ShardingStrategyConfiguration.standard("order_id", new ModShardingAlgorithm()))));
 * ShardingJdbcDataSource ds = new ShardingJdbcDataSource(rule, dataSources);
 * try (Connection c = ds.getConnection(); PreparedStatement ps = c.prepareStatement("SELECT * FROM t_order WHERE user_id = ? AND order_id = ?")) {
 *     ps.setLong(1, 1L); ps.setLong(2, 7L);
 *     try (ResultSet rs = ps.executeQuery()) { ... }
 * }
 * </pre>
 */
public class ShardingJdbcDataSource implements DataSource {

    private static final String TRANSACTION_UNSUPPORTED_MESSAGE =
            "ShardingJdbcDataSource 不支持跨分片本地事务（伪事务）：每次 SQL 执行使用独立连接自动提交，"
                    + "无法保证 setAutoCommit(false)/commit()/rollback() 的原子性；"
                    + "请使用分布式事务协调器（TCC/SAGA/AT）或将操作拆分为单数据源事务";

    private final ShardingRule rule;
    private final ShardingJdbcExecutor executor;
    private volatile PrintWriter logWriter;
    private volatile int loginTimeout;

    public ShardingJdbcDataSource(ShardingRule rule, Map<String, DataSource> dataSources) {
        this.rule = rule;
        this.executor = new ShardingJdbcExecutor(rule, dataSources);
    }

    public ShardingJdbcDataSource(ShardingRuleConfiguration configuration, Map<String, DataSource> dataSources) {
        this(ShardingRule.build(configuration), dataSources);
    }

    public ShardingRule getRule() {
        return rule;
    }

    public ShardingJdbcExecutor getExecutor() {
        return executor;
    }

    /** 直接执行查询（编程式入口，不经过 JDBC 代理）。 */
    public QueryResult query(String sql, Map<Integer, Object> params) throws SQLException {
        return executor.executeQuery(sql, toBinder(params));
    }

    /** 直接执行写语句（编程式入口）。 */
    public int update(String sql, Map<Integer, Object> params) throws SQLException {
        return executor.executeUpdate(sql, toBinder(params));
    }

    private static ShardingBinder toBinder(Map<Integer, Object> params) {
        ShardingBinder binder = new ShardingBinder();
        if (params != null) {
            for (Map.Entry<Integer, Object> e : params.entrySet()) {
                binder.set(e.getKey(), e.getValue());
            }
        }
        return binder;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return connectionProxy();
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return connectionProxy();
    }

    private Connection connectionProxy() {
        final boolean[] closed = {false};
        final boolean[] autoCommit = {true};
        final boolean[] readOnly = {false};
        final String[] catalog = {null};
        final String[] schema = {null};
        final int[] isolation = {Connection.TRANSACTION_READ_COMMITTED};
        final int[] holdability = {ResultSet.HOLD_CURSORS_OVER_COMMIT};
        final Properties clientInfo = new Properties();
        final Connection[] self = new Connection[1];
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                if (name.equals("close")) {
                    closed[0] = true;
                    return null;
                }
                if (name.equals("isClosed")) {
                    return closed[0];
                }
                if (name.equals("getAutoCommit")) {
                    return autoCommit[0];
                }
                if (name.equals("setAutoCommit")) {
                    boolean value = (Boolean) args[0];
                    if (!value) {
                        throw new UnsupportedOperationException(TRANSACTION_UNSUPPORTED_MESSAGE);
                    }
                    autoCommit[0] = true;
                    return null;
                }
                if (name.equals("commit") || name.equals("rollback")) {
                    // 绝不静默伪成功：执行器每条 SQL 使用独立连接自动提交，
                    // 无法保证跨分片/多语句原子性，必须显式拒绝。
                    throw new UnsupportedOperationException(TRANSACTION_UNSUPPORTED_MESSAGE);
                }
                if (name.equals("prepareStatement")) {
                    if (args != null && args.length > 0 && args[0] instanceof String) {
                        return preparedStatementProxy((String) args[0]);
                    }
                    return defaultValue(method.getReturnType());
                }
                if (name.equals("prepareCall")) {
                    throw new SQLFeatureNotSupportedException("ShardingJdbcDataSource 暂不支持存储过程调用");
                }
                if (name.equals("createStatement")) {
                    return statementProxy();
                }
                if (name.equals("isValid")) {
                    if (args != null && args.length > 0 && args[0] instanceof Integer && (Integer) args[0] < 0) {
                        throw new SQLException("timeout 不能为负");
                    }
                    return !closed[0];
                }
                if (name.equals("isReadOnly")) {
                    return readOnly[0];
                }
                if (name.equals("setReadOnly")) {
                    readOnly[0] = (Boolean) args[0];
                    return null;
                }
                if (name.equals("getTransactionIsolation")) {
                    return isolation[0];
                }
                if (name.equals("setTransactionIsolation")) {
                    int level = (Integer) args[0];
                    if (level != Connection.TRANSACTION_NONE && level != Connection.TRANSACTION_READ_UNCOMMITTED
                            && level != Connection.TRANSACTION_READ_COMMITTED
                            && level != Connection.TRANSACTION_REPEATABLE_READ
                            && level != Connection.TRANSACTION_SERIALIZABLE) {
                        throw new SQLException("非法事务隔离级别: " + level);
                    }
                    isolation[0] = level;
                    return null;
                }
                if (name.equals("getCatalog")) {
                    return catalog[0];
                }
                if (name.equals("setCatalog")) {
                    catalog[0] = args == null ? null : (String) args[0];
                    return null;
                }
                if (name.equals("getSchema")) {
                    return schema[0];
                }
                if (name.equals("setSchema")) {
                    schema[0] = args == null ? null : (String) args[0];
                    return null;
                }
                if (name.equals("getHoldability")) {
                    return holdability[0];
                }
                if (name.equals("setHoldability")) {
                    holdability[0] = (Integer) args[0];
                    return null;
                }
                if (name.equals("getClientInfo")) {
                    if (args == null || args.length == 0) {
                        Properties copy = new Properties();
                        copy.putAll(clientInfo);
                        return copy;
                    }
                    return clientInfo.getProperty(String.valueOf(args[0]));
                }
                if (name.equals("setClientInfo")) {
                    if (args != null && args.length == 1 && args[0] instanceof Properties) {
                        clientInfo.clear();
                        Properties props = (Properties) args[0];
                        if (props != null) {
                            clientInfo.putAll(props);
                        }
                    } else if (args != null && args.length >= 2) {
                        String key = String.valueOf(args[0]);
                        if (args[1] == null) {
                            clientInfo.remove(key);
                        } else {
                            clientInfo.setProperty(key, String.valueOf(args[1]));
                        }
                    }
                    return null;
                }
                if (name.equals("getMetaData")) {
                    return databaseMetaDataProxy(self[0]);
                }
                if (name.equals("getWarnings")) {
                    return null;
                }
                if (name.equals("clearWarnings")) {
                    return null;
                }
                if (name.equals("getTypeMap")) {
                    return new LinkedHashMap<String, Class<?>>();
                }
                if (name.equals("setTypeMap")) {
                    return null;
                }
                if (name.equals("nativeSQL")) {
                    return args != null && args.length > 0 ? args[0] : null;
                }
                if (name.equals("getNetworkTimeout")) {
                    return 0;
                }
                if (name.equals("setNetworkTimeout")) {
                    return null;
                }
                if (name.equals("abort")) {
                    closed[0] = true;
                    return null;
                }
                if (name.equals("toString")) {
                    return "ShardingConnection[" + rule.getTables().keySet() + "]";
                }
                if (name.equals("hashCode")) {
                    return System.identityHashCode(proxy);
                }
                if (name.equals("equals")) {
                    return proxy == args[0];
                }
                if (name.equals("unwrap")) {
                    Class<?> iface = (Class<?>) args[0];
                    if (iface.isInstance(proxy)) {
                        return proxy;
                    }
                    throw new SQLException("无法 unwrap 到 " + iface.getName());
                }
                if (name.equals("isWrapperFor")) {
                    return args != null && args[0] instanceof Class && ((Class<?>) args[0]).isInstance(proxy);
                }
                return defaultValue(method.getReturnType());
            }
        };
        Connection connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, handler);
        self[0] = connection;
        return connection;
    }

    private DatabaseMetaData databaseMetaDataProxy(final Connection connection) {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                if (name.equals("getConnection")) {
                    return connection;
                }
                if (name.equals("getDatabaseProductName")) {
                    return "ShardingJdbc";
                }
                if (name.equals("getDatabaseProductVersion")) {
                    return "1.0";
                }
                if (name.equals("getDriverName")) {
                    return "ShardingJdbcDriver";
                }
                if (name.equals("getDriverVersion")) {
                    return "1.0";
                }
                if (name.equals("getURL")) {
                    return "jdbc:sharding:" + rule.getTables().keySet();
                }
                if (name.equals("getUserName")) {
                    return "sharding";
                }
                if (name.equals("getIdentifierQuoteString")) {
                    return "\"";
                }
                if (name.equals("getSearchStringEscape")) {
                    return "\\";
                }
                if (name.equals("getCatalogSeparator")) {
                    return ".";
                }
                if (name.equals("getCatalogTerm")) {
                    return "catalog";
                }
                if (name.equals("getSchemaTerm")) {
                    return "schema";
                }
                if (name.equals("getProcedureTerm")) {
                    return "procedure";
                }
                if (name.equals("getSQLKeywords") || name.equals("getNumericFunctions")
                        || name.equals("getStringFunctions") || name.equals("getSystemFunctions")
                        || name.equals("getTimeDateFunctions") || name.equals("getExtraNameCharacters")) {
                    return "";
                }
                if (name.equals("getDefaultTransactionIsolation")) {
                    return Connection.TRANSACTION_READ_COMMITTED;
                }
                if (name.equals("getJDBCMajorVersion")) {
                    return 4;
                }
                if (name.equals("getJDBCMinorVersion")) {
                    return 2;
                }
                if (name.equals("getDatabaseMajorVersion")) {
                    return 1;
                }
                if (name.equals("getDatabaseMinorVersion")) {
                    return 0;
                }
                if (name.equals("getSQLStateType")) {
                    return DatabaseMetaData.sqlStateSQL;
                }
                if (name.equals("supportsTransactions") || name.equals("supportsBatchUpdates")
                        || name.equals("supportsUnion") || name.equals("supportsUnionAll")
                        || name.equals("supportsGroupBy") || name.equals("supportsOrderByUnrelated")
                        || name.equals("supportsSelectForUpdate") || name.equals("supportsSubqueriesInExists")) {
                    return true;
                }
                if (name.equals("getTables") || name.equals("getColumns") || name.equals("getPrimaryKeys")
                        || name.equals("getImportedKeys") || name.equals("getExportedKeys")
                        || name.equals("getCrossReference") || name.equals("getIndexInfo")
                        || name.equals("getTypeInfo") || name.equals("getUDTs")
                        || name.equals("getCatalogs") || name.equals("getSchemas")
                        || name.equals("getTableTypes") || name.equals("getProcedures")
                        || name.equals("getProcedureColumns") || name.equals("getFunctions")
                        || name.equals("getFunctionColumns") || name.equals("getBestRowIdentifier")
                        || name.equals("getVersionColumns") || name.equals("getClientInfoProperties")
                        || name.equals("getPseudoColumns")) {
                    return JdbcProxies.resultSet(QueryResult.empty());
                }
                if (name.equals("unwrap")) {
                    Class<?> iface = (Class<?>) args[0];
                    if (iface.isInstance(proxy)) {
                        return proxy;
                    }
                    throw new SQLException("无法 unwrap 到 " + iface.getName());
                }
                if (name.equals("isWrapperFor")) {
                    return args != null && args[0] instanceof Class && ((Class<?>) args[0]).isInstance(proxy);
                }
                if (name.equals("toString")) {
                    return "ShardingJdbcDatabaseMetaData[" + rule.getTables().keySet() + "]";
                }
                if (name.equals("hashCode")) {
                    return System.identityHashCode(proxy);
                }
                if (name.equals("equals")) {
                    return proxy == args[0];
                }
                if (method.getReturnType() == String.class) {
                    return "";
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (DatabaseMetaData) Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(),
                new Class<?>[]{DatabaseMetaData.class}, handler);
    }

    private ParameterMetaData parameterMetaDataProxy() {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                if (name.equals("getParameterCount")) {
                    return 0;
                }
                if (name.equals("isNullable")) {
                    return ParameterMetaData.parameterNullableUnknown;
                }
                if (name.equals("getParameterMode")) {
                    return ParameterMetaData.parameterModeIn;
                }
                if (name.equals("getParameterTypeName")) {
                    return "OTHER";
                }
                if (name.equals("getParameterClassName")) {
                    return Object.class.getName();
                }
                if (name.equals("getParameterType")) {
                    return Types.OTHER;
                }
                if (name.equals("getPrecision") || name.equals("getScale")) {
                    return 0;
                }
                if (name.equals("toString")) {
                    return "ShardingJdbcParameterMetaData";
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (ParameterMetaData) Proxy.newProxyInstance(ParameterMetaData.class.getClassLoader(),
                new Class<?>[]{ParameterMetaData.class}, handler);
    }

    private PreparedStatement preparedStatementProxy(final String sql) {
        final ShardingBinder binder = new ShardingBinder();
        final List<ShardingBinder> batch = new ArrayList<ShardingBinder>();
        final QueryResult[] lastResult = {null};
        final boolean[] closed = {false};
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                if (name.startsWith("set") && args != null && args.length >= 2 && args[0] instanceof Integer) {
                    int index = ((Integer) args[0]) - 1;
                    if (name.equals("setNull")) {
                        binder.set(index, null);
                    } else {
                        binder.set(index, args[1]);
                    }
                    return null;
                }
                if (name.equals("clearParameters")) {
                    binder.clear();
                    return null;
                }
                if (name.equals("addBatch")) {
                    batch.add(binder.copy());
                    return null;
                }
                if (name.equals("clearBatch")) {
                    batch.clear();
                    return null;
                }
                if (name.equals("executeBatch")) {
                    int[] counts = new int[batch.size()];
                    for (int i = 0; i < batch.size(); i++) {
                        counts[i] = executor.executeUpdate(sql, batch.get(i));
                    }
                    lastResult[0] = QueryResult.updateCount(batch.isEmpty() ? 0 : counts[batch.size() - 1]);
                    batch.clear();
                    return counts;
                }
                if (name.equals("executeQuery")) {
                    lastResult[0] = executor.executeQuery(sql, binder);
                    return JdbcProxies.resultSet(lastResult[0]);
                }
                if (name.equals("executeUpdate")) {
                    int count = executor.executeUpdate(sql, binder);
                    lastResult[0] = QueryResult.updateCount(count);
                    return count;
                }
                if (name.equals("execute")) {
                    com.zifang.util.db.sharding.sql.SqlStatement parsed =
                            com.zifang.util.db.sharding.sql.SqlStatementParser.parse(sql, binder);
                    if (parsed.isSelect()) {
                        lastResult[0] = executor.executeQuery(sql, binder);
                        return true;
                    }
                    int count = executor.executeUpdate(sql, binder);
                    lastResult[0] = QueryResult.updateCount(count);
                    return false;
                }
                if (name.equals("getResultSet")) {
                    return JdbcProxies.resultSet(lastResult[0] == null ? QueryResult.empty() : lastResult[0]);
                }
                if (name.equals("getUpdateCount")) {
                    return lastResult[0] == null ? -1 : lastResult[0].getUpdateCount();
                }
                if (name.equals("getMoreResults")) {
                    return false;
                }
                if (name.equals("close")) {
                    closed[0] = true;
                    return null;
                }
                if (name.equals("isClosed")) {
                    return closed[0];
                }
                if (name.equals("getConnection")) {
                    return connectionProxy();
                }
                if (name.equals("getMetaData")) {
                    ResultSetMetaData meta = JdbcProxies.resultSet(QueryResult.empty()).getMetaData();
                    return meta;
                }
                if (name.equals("getParameterMetaData")) {
                    return parameterMetaDataProxy();
                }
                if (name.equals("getWarnings")) {
                    return null;
                }
                if (name.equals("clearWarnings")) {
                    return null;
                }
                if (name.equals("toString")) {
                    return "ShardingPreparedStatement[" + sql + "]";
                }
                if (name.equals("hashCode")) {
                    return System.identityHashCode(proxy);
                }
                if (name.equals("equals")) {
                    return proxy == args[0];
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class}, handler);
    }

    private Statement statementProxy() {
        final QueryResult[] lastResult = {null};
        final List<String> batch = new ArrayList<String>();
        final boolean[] closed = {false};
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                try {
                    if (name.equals("addBatch") && args != null && args[0] instanceof String) {
                        batch.add((String) args[0]);
                        return null;
                    }
                    if (name.equals("clearBatch")) {
                        batch.clear();
                        return null;
                    }
                    if (name.equals("executeBatch")) {
                        int[] counts = new int[batch.size()];
                        for (int i = 0; i < batch.size(); i++) {
                            counts[i] = executor.executeUpdate(batch.get(i), new ShardingBinder());
                        }
                        lastResult[0] = QueryResult.updateCount(batch.isEmpty() ? 0 : counts[batch.size() - 1]);
                        batch.clear();
                        return counts;
                    }
                    if (name.equals("executeQuery") && args != null && args[0] instanceof String) {
                        lastResult[0] = executor.executeQuery((String) args[0], new ShardingBinder());
                        return JdbcProxies.resultSet(lastResult[0]);
                    }
                    if (name.equals("executeUpdate") && args != null && args[0] instanceof String) {
                        int count = executor.executeUpdate((String) args[0], new ShardingBinder());
                        lastResult[0] = QueryResult.updateCount(count);
                        return count;
                    }
                    if (name.equals("execute") && args != null && args[0] instanceof String) {
                        String sql = (String) args[0];
                        com.zifang.util.db.sharding.sql.SqlStatement parsed =
                                com.zifang.util.db.sharding.sql.SqlStatementParser.parse(sql);
                        if (parsed.isSelect()) {
                            lastResult[0] = executor.executeQuery(sql, new ShardingBinder());
                            return true;
                        }
                        int count = executor.executeUpdate(sql, new ShardingBinder());
                        lastResult[0] = QueryResult.updateCount(count);
                        return false;
                    }
                } catch (SQLException e) {
                    throw e;
                } catch (RuntimeException e) {
                    throw new SQLException(e.getMessage(), e);
                }
                if (name.equals("getResultSet")) {
                    return JdbcProxies.resultSet(lastResult[0] == null ? QueryResult.empty() : lastResult[0]);
                }
                if (name.equals("getUpdateCount")) {
                    return lastResult[0] == null ? -1 : lastResult[0].getUpdateCount();
                }
                if (name.equals("close")) {
                    closed[0] = true;
                    return null;
                }
                if (name.equals("isClosed")) {
                    return closed[0];
                }
                if (name.equals("toString")) {
                    return "ShardingStatement";
                }
                if (name.equals("hashCode")) {
                    return System.identityHashCode(proxy);
                }
                if (name.equals("equals")) {
                    return proxy == args[0];
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (Statement) Proxy.newProxyInstance(Statement.class.getClassLoader(),
                new Class<?>[]{Statement.class}, handler);
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == double.class) {
            return 0d;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        return null;
    }

    // ------------------------------------------------------------------ DataSource 杂项

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return logWriter;
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        this.logWriter = out;
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        if (seconds < 0) {
            throw new SQLException("loginTimeout 不能为负: " + seconds);
        }
        this.loginTimeout = seconds;
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return loginTimeout;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return Logger.getLogger("com.zifang.util.db.sharding");
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        throw new SQLException("无法 unwrap 到 " + iface.getName());
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
        return iface.isInstance(this);
    }

    /** 测试/诊断辅助：列出所有数据源名。 */
    public Map<String, DataSource> dataSources() {
        return new LinkedHashMap<String, DataSource>(executor.getDataSources());
    }

    /** 供测试：确保 ResultSet 代理类可用。 */
    static ResultSet emptyResultSet() {
        return JdbcProxies.resultSet(QueryResult.empty());
    }
}
