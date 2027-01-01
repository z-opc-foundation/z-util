package com.zifang.util.db.pool;

import java.sql.Array;
import java.sql.Blob;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.NClob;
import java.sql.PreparedStatement;
import java.sql.SQLClientInfoException;
import java.sql.SQLException;
import java.sql.SQLWarning;
import java.sql.SQLXML;
import java.sql.Savepoint;
import java.sql.Statement;
import java.sql.Struct;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 具体连接代理（无反射/无动态代理分配），结构对齐 HikariCP ProxyConnection：
 * 缓存连接状态、仅在状态真正变更时打脏标记、归还时仅重置脏状态并直接回收池条目。
 */
final class ZPooledConnection implements Connection {

    private static final Logger log = LoggerFactory.getLogger(ZPooledConnection.class);

    private static final int DIRTY_READONLY = 1;
    private static final int DIRTY_AUTOCOMMIT = 2;
    private static final int DIRTY_ISOLATION = 4;
    private static final int DIRTY_CATALOG = 8;
    private static final int DIRTY_SCHEMA = 16;

    private static final class LeakInfo {
        final long borrowTime = System.currentTimeMillis();
        final Throwable borrowStack = new Throwable("Connection leak detection stack trace");
        boolean reported;
    }

    private final ZConnectionPool pool;
    private final ConnectionEntry entry;
    private final boolean pooled;
    private final LeakInfo leakInfo;

    private Connection delegate;
    private boolean closed;
    private boolean autoCommit;
    private boolean readOnly;
    private int isolation;
    private String catalog;
    private String schema;
    private int dirtyBits;
    private boolean commitStateDirty;
    /** 借出期间创建的语句/结果集，归还或关闭连接时统一释放，防止游标/语句泄漏。 */
    private final Set<Statement> openStatements =
            Collections.newSetFromMap(new ConcurrentHashMap<Statement, Boolean>());
    private final Set<ResultSet> openResultSets =
            Collections.newSetFromMap(new ConcurrentHashMap<ResultSet, Boolean>());

    ZPooledConnection(ZConnectionPool pool, ConnectionEntry entry, boolean pooled) {
        this.pool = pool;
        this.entry = entry;
        this.pooled = pooled;
        this.delegate = entry.getObject();
        this.autoCommit = entry.defaultAutoCommit;
        this.readOnly = entry.defaultReadOnly;
        this.isolation = entry.defaultTransactionIsolation;
        this.catalog = entry.defaultCatalog;
        this.schema = entry.defaultSchema;
        this.leakInfo = pool.isLeakDetectionEnabled() ? new LeakInfo() : null;
    }

    ConnectionEntry getEntry() {
        return entry;
    }

    long getBorrowTime() {
        return leakInfo == null ? 0L : leakInfo.borrowTime;
    }

    Throwable getBorrowStack() {
        return leakInfo == null ? null : leakInfo.borrowStack;
    }

    boolean markLeakReported() {
        if (leakInfo == null) {
            return false;
        }
        if (!leakInfo.reported) {
            leakInfo.reported = true;
            return true;
        }
        return false;
    }

    void markClosedExternally() {
        closed = true;
        closeOpenResources();
        delegate = null;
    }

    private void closeOpenResources() {
        for (ResultSet rs : new ArrayList<>(openResultSets)) {
            try {
                rs.close();
            } catch (SQLException e) {
                entry.markBroken();
                log.warn("Failed to close tracked ResultSet on connection release", e);
            } finally {
                openResultSets.remove(rs);
            }
        }
        for (Statement st : new ArrayList<>(openStatements)) {
            try {
                st.close();
            } catch (SQLException e) {
                entry.markBroken();
                log.warn("Failed to close tracked Statement on connection release", e);
            } finally {
                openStatements.remove(st);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private <T extends Statement> T trackStatement(final T statement, Class<T> iface) {
        openStatements.add(statement);
        final boolean[] stmtClosed = {false};
        final Object[] proxyRef = new Object[1];
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                if ("equals".equals(name)) {
                    return args != null && args.length == 1 && (proxy == args[0] || proxyRef[0] == args[0]);
                }
                if ("hashCode".equals(name)) {
                    return System.identityHashCode(proxy);
                }
                if ("toString".equals(name)) {
                    return statement.toString();
                }
                if ("close".equals(name)) {
                    if (stmtClosed[0]) {
                        return null;
                    }
                    stmtClosed[0] = true;
                    openStatements.remove(statement);
                    try {
                        method.invoke(statement, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    return null;
                }
                if ("isClosed".equals(name)) {
                    if (stmtClosed[0] || ZPooledConnection.this.closed) {
                        return true;
                    }
                    try {
                        return method.invoke(statement, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }
                if ("getConnection".equals(name)) {
                    return ZPooledConnection.this;
                }
                if (stmtClosed[0] || ZPooledConnection.this.closed) {
                    throw new SQLException("Statement is closed");
                }
                Object result;
                try {
                    result = method.invoke(statement, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
                if (result instanceof ResultSet && ResultSet.class.isAssignableFrom(method.getReturnType())) {
                    return trackResultSet((ResultSet) result, proxy, stmtClosed);
                }
                return result;
            }
        };
        T wrapped = (T) Proxy.newProxyInstance(ZPooledConnection.class.getClassLoader(),
                new Class<?>[]{iface}, handler);
        proxyRef[0] = wrapped;
        return wrapped;
    }

    private ResultSet trackResultSet(final ResultSet resultSet, final Object statementProxy,
                                     final boolean[] statementClosed) {
        openResultSets.add(resultSet);
        final boolean[] rsClosed = {false};
        final Object[] proxyRef = new Object[1];
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                if ("equals".equals(name)) {
                    return args != null && args.length == 1 && (proxy == args[0] || proxyRef[0] == args[0]);
                }
                if ("hashCode".equals(name)) {
                    return System.identityHashCode(proxy);
                }
                if ("toString".equals(name)) {
                    return resultSet.toString();
                }
                if ("close".equals(name)) {
                    if (rsClosed[0]) {
                        return null;
                    }
                    rsClosed[0] = true;
                    openResultSets.remove(resultSet);
                    try {
                        method.invoke(resultSet, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    return null;
                }
                if ("isClosed".equals(name)) {
                    if (rsClosed[0] || ZPooledConnection.this.closed) {
                        return true;
                    }
                    try {
                        return method.invoke(resultSet, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }
                if ("getStatement".equals(name)) {
                    if (statementProxy != null) {
                        return statementProxy;
                    }
                }
                if (rsClosed[0] || ZPooledConnection.this.closed
                        || (statementClosed != null && statementClosed[0])) {
                    throw new SQLException("ResultSet is closed");
                }
                try {
                    return method.invoke(resultSet, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        };
        ResultSet wrapped = (ResultSet) Proxy.newProxyInstance(ZPooledConnection.class.getClassLoader(),
                new Class<?>[]{ResultSet.class}, handler);
        proxyRef[0] = wrapped;
        return wrapped;
    }

    private Connection open() throws SQLException {
        Connection d = delegate;
        if (d == null) {
            throw new SQLException("Connection is closed");
        }
        return d;
    }

    private SQLException checkException(SQLException e) {
        String state = e.getSQLState();
        if (state != null && (state.startsWith("08") || state.startsWith("57P") || "0A000".equals(state))) {
            entry.markBroken();
        }
        return e;
    }

    // ---------------------------------------------------------------------
    // 生命周期与状态缓存
    // ---------------------------------------------------------------------

    @Override
    public final void close() throws SQLException {
        if (closed) {
            return;
        }
        closed = true;
        closeOpenResources();
        Connection d = delegate;
        delegate = null;
        SQLException failure = null;
        try {
            if (commitStateDirty && !autoCommit && d != null) {
                d.rollback();
            }
            if (dirtyBits != 0 && d != null) {
                resetState(d);
            }
        } catch (SQLException e) {
            entry.markBroken();
            failure = e;
        } finally {
            if (pooled) {
                pool.recycle(this, entry);
            } else {
                try {
                    if (d != null) {
                        d.close();
                    }
                } catch (SQLException e) {
                    entry.markBroken();
                }
            }
        }
        if (failure != null && !pool.isClosed()) {
            throw failure;
        }
    }

    private void resetState(Connection d) throws SQLException {
        if ((dirtyBits & DIRTY_READONLY) != 0 && readOnly != entry.defaultReadOnly) {
            d.setReadOnly(entry.defaultReadOnly);
            readOnly = entry.defaultReadOnly;
        }
        if ((dirtyBits & DIRTY_AUTOCOMMIT) != 0 && autoCommit != entry.defaultAutoCommit) {
            d.setAutoCommit(entry.defaultAutoCommit);
            autoCommit = entry.defaultAutoCommit;
        }
        if ((dirtyBits & DIRTY_ISOLATION) != 0 && isolation != entry.defaultTransactionIsolation) {
            d.setTransactionIsolation(entry.defaultTransactionIsolation);
            isolation = entry.defaultTransactionIsolation;
        }
        if ((dirtyBits & DIRTY_CATALOG) != 0 && entry.defaultCatalog != null
                && !entry.defaultCatalog.equals(catalog)) {
            d.setCatalog(entry.defaultCatalog);
            catalog = entry.defaultCatalog;
        }
        if ((dirtyBits & DIRTY_SCHEMA) != 0 && entry.defaultSchema != null
                && !entry.defaultSchema.equals(schema)) {
            d.setSchema(entry.defaultSchema);
            schema = entry.defaultSchema;
        }
        dirtyBits = 0;
        commitStateDirty = false;
    }

    @Override
    public final boolean isClosed() {
        return closed;
    }

    @Override
    public final void abort(Executor executor) throws SQLException {
        if (closed) {
            return;
        }
        closed = true;
        closeOpenResources();
        Connection d = delegate;
        delegate = null;
        entry.markBroken();
        try {
            if (d != null) {
                d.abort(executor);
            }
        } catch (SQLException e) {
            throw checkException(e);
        } finally {
            if (pooled) {
                pool.recycle(this, entry);
            } else if (d != null) {
                try {
                    d.close();
                } catch (Throwable ignored) {
                    // ignore
                }
            }
        }
    }

    @Override
    public final void setAutoCommit(boolean autoCommit) throws SQLException {
        if (this.autoCommit != autoCommit) {
            try {
                open().setAutoCommit(autoCommit);
            } catch (SQLException e) {
                throw checkException(e);
            }
            this.autoCommit = autoCommit;
            dirtyBits |= DIRTY_AUTOCOMMIT;
            if (!autoCommit) {
                commitStateDirty = true;
            }
        }
    }

    @Override
    public final boolean getAutoCommit() {
        return autoCommit;
    }

    @Override
    public final void commit() throws SQLException {
        try {
            open().commit();
        } catch (SQLException e) {
            throw checkException(e);
        }
        commitStateDirty = false;
    }

    @Override
    public final void rollback() throws SQLException {
        try {
            open().rollback();
        } catch (SQLException e) {
            throw checkException(e);
        }
        commitStateDirty = false;
    }

    @Override
    public final void rollback(Savepoint savepoint) throws SQLException {
        try {
            open().rollback(savepoint);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public final void setReadOnly(boolean readOnly) throws SQLException {
        if (this.readOnly != readOnly) {
            try {
                open().setReadOnly(readOnly);
            } catch (SQLException e) {
                throw checkException(e);
            }
            this.readOnly = readOnly;
            dirtyBits |= DIRTY_READONLY;
        }
    }

    @Override
    public final boolean isReadOnly() {
        return readOnly;
    }

    @Override
    public final void setCatalog(String catalog) throws SQLException {
        if (catalog == null ? this.catalog != null : !catalog.equals(this.catalog)) {
            try {
                open().setCatalog(catalog);
            } catch (SQLException e) {
                throw checkException(e);
            }
            this.catalog = catalog;
            dirtyBits |= DIRTY_CATALOG;
        }
    }

    @Override
    public final String getCatalog() {
        return catalog;
    }

    @Override
    public final void setTransactionIsolation(int level) throws SQLException {
        if (this.isolation != level) {
            try {
                open().setTransactionIsolation(level);
            } catch (SQLException e) {
                throw checkException(e);
            }
            this.isolation = level;
            dirtyBits |= DIRTY_ISOLATION;
        }
    }

    @Override
    public final int getTransactionIsolation() {
        return isolation;
    }

    @Override
    public final void setSchema(String schema) throws SQLException {
        if (schema == null ? this.schema != null : !schema.equals(this.schema)) {
            try {
                open().setSchema(schema);
            } catch (SQLException e) {
                throw checkException(e);
            }
            this.schema = schema;
            dirtyBits |= DIRTY_SCHEMA;
        }
    }

    @Override
    public final String getSchema() {
        return schema;
    }

    // ---------------------------------------------------------------------
    // 语句创建：标记提交状态脏（未自动提交时）
    // ---------------------------------------------------------------------

    @Override
    public Statement createStatement() throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().createStatement(), Statement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Statement createStatement(int resultSetType, int resultSetConcurrency) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().createStatement(resultSetType, resultSetConcurrency), Statement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Statement createStatement(int resultSetType, int resultSetConcurrency, int resultSetHoldability)
            throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().createStatement(resultSetType, resultSetConcurrency, resultSetHoldability), Statement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public PreparedStatement prepareStatement(String sql) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareStatement(sql), PreparedStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public PreparedStatement prepareStatement(String sql, int resultSetType, int resultSetConcurrency)
            throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareStatement(sql, resultSetType, resultSetConcurrency), PreparedStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public PreparedStatement prepareStatement(String sql, int resultSetType, int resultSetConcurrency,
                                              int resultSetHoldability) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareStatement(sql, resultSetType, resultSetConcurrency, resultSetHoldability), PreparedStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public PreparedStatement prepareStatement(String sql, int autoGeneratedKeys) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareStatement(sql, autoGeneratedKeys), PreparedStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public PreparedStatement prepareStatement(String sql, int[] columnIndexes) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareStatement(sql, columnIndexes), PreparedStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public PreparedStatement prepareStatement(String sql, String[] columnNames) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareStatement(sql, columnNames), PreparedStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public CallableStatement prepareCall(String sql) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareCall(sql), CallableStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public CallableStatement prepareCall(String sql, int resultSetType, int resultSetConcurrency)
            throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareCall(sql, resultSetType, resultSetConcurrency), CallableStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public CallableStatement prepareCall(String sql, int resultSetType, int resultSetConcurrency,
                                         int resultSetHoldability) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return trackStatement(open().prepareCall(sql, resultSetType, resultSetConcurrency, resultSetHoldability), CallableStatement.class);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    // ---------------------------------------------------------------------
    // 其余 Connection 方法直接委托
    // ---------------------------------------------------------------------

    @Override
    public String nativeSQL(String sql) throws SQLException {
        try {
            return open().nativeSQL(sql);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public DatabaseMetaData getMetaData() throws SQLException {
        try {
            return open().getMetaData();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public SQLWarning getWarnings() throws SQLException {
        try {
            return open().getWarnings();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public void clearWarnings() throws SQLException {
        try {
            open().clearWarnings();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Map<String, Class<?>> getTypeMap() throws SQLException {
        try {
            return open().getTypeMap();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public void setTypeMap(Map<String, Class<?>> map) throws SQLException {
        try {
            open().setTypeMap(map);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public void setHoldability(int holdability) throws SQLException {
        try {
            open().setHoldability(holdability);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public int getHoldability() throws SQLException {
        try {
            return open().getHoldability();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Savepoint setSavepoint() throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return open().setSavepoint();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Savepoint setSavepoint(String name) throws SQLException {
        if (!autoCommit) {
            commitStateDirty = true;
        }
        try {
            return open().setSavepoint(name);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public void releaseSavepoint(Savepoint savepoint) throws SQLException {
        try {
            open().releaseSavepoint(savepoint);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Clob createClob() throws SQLException {
        try {
            return open().createClob();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Blob createBlob() throws SQLException {
        try {
            return open().createBlob();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public NClob createNClob() throws SQLException {
        try {
            return open().createNClob();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public SQLXML createSQLXML() throws SQLException {
        try {
            return open().createSQLXML();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public boolean isValid(int timeout) throws SQLException {
        try {
            return open().isValid(timeout);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public void setClientInfo(String name, String value) throws SQLClientInfoException {
        try {
            open().setClientInfo(name, value);
        } catch (SQLClientInfoException e) {
            entry.markBroken();
            throw e;
        } catch (SQLException e) {
            throw new SQLClientInfoException(e.getMessage(), e.getSQLState(), e.getErrorCode(), null, e);
        }
    }

    @Override
    public void setClientInfo(Properties properties) throws SQLClientInfoException {
        try {
            open().setClientInfo(properties);
        } catch (SQLClientInfoException e) {
            entry.markBroken();
            throw e;
        } catch (SQLException e) {
            throw new SQLClientInfoException(e.getMessage(), e.getSQLState(), e.getErrorCode(), null, e);
        }
    }

    @Override
    public String getClientInfo(String name) throws SQLException {
        try {
            return open().getClientInfo(name);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Properties getClientInfo() throws SQLException {
        try {
            return open().getClientInfo();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Array createArrayOf(String typeName, Object[] elements) throws SQLException {
        try {
            return open().createArrayOf(typeName, elements);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public Struct createStruct(String typeName, Object[] attributes) throws SQLException {
        try {
            return open().createStruct(typeName, attributes);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public void setNetworkTimeout(Executor executor, int milliseconds) throws SQLException {
        try {
            open().setNetworkTimeout(executor, milliseconds);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public int getNetworkTimeout() throws SQLException {
        try {
            return open().getNetworkTimeout();
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return (T) this;
        }
        try {
            return open().unwrap(iface);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return true;
        }
        try {
            return open().isWrapperFor(iface);
        } catch (SQLException e) {
            throw checkException(e);
        }
    }

    @Override
    public String toString() {
        return "ZPooledConnection[" + pool.getPoolName() + "](" + entry.getObject() + ")";
    }
}
