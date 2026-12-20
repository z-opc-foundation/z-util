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
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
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

    private final ShardingRule rule;
    private final ShardingJdbcExecutor executor;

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
                    autoCommit[0] = (Boolean) args[0];
                    return null;
                }
                if (name.equals("commit") || name.equals("rollback")) {
                    return null;
                }
                if (name.equals("prepareStatement")) {
                    if (args[0] instanceof String) {
                        return preparedStatementProxy((String) args[0]);
                    }
                    return defaultValue(method.getReturnType());
                }
                if (name.equals("createStatement")) {
                    return statementProxy();
                }
                if (name.equals("isValid")) {
                    return !closed[0];
                }
                if (name.equals("isReadOnly")) {
                    return false;
                }
                if (name.equals("setReadOnly") || name.equals("setTransactionIsolation")) {
                    return null;
                }
                if (name.equals("getTransactionIsolation")) {
                    return Connection.TRANSACTION_READ_COMMITTED;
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
                return defaultValue(method.getReturnType());
            }
        };
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, handler);
    }

    private PreparedStatement preparedStatementProxy(final String sql) {
        final ShardingBinder binder = new ShardingBinder();
        final QueryResult[] lastResult = {null};
        final boolean[] closed = {false};
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                if (name.equals("setObject") || name.equals("setString") || name.equals("setLong")
                        || name.equals("setInt") || name.equals("setDouble") || name.equals("setFloat")
                        || name.equals("setShort") || name.equals("setBoolean") || name.equals("setBigDecimal")
                        || name.equals("setDate") || name.equals("setTimestamp") || name.equals("setNull")) {
                    binder.set(((Integer) args[0]) - 1, args[1]);
                    return null;
                }
                if (name.equals("clearParameters")) {
                    binder.clear();
                    return null;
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
        final boolean[] closed = {false};
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                try {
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
        return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException("ShardingJdbcDataSource 不支持 parent logger");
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
