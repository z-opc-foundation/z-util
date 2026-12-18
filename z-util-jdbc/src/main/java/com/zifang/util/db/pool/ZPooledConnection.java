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
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executor;

/**
 * 具体连接代理（无反射/无动态代理分配），结构对齐 HikariCP ProxyConnection：
 * 缓存连接状态、仅在状态真正变更时打脏标记、归还时仅重置脏状态并直接回收池条目。
 */
final class ZPooledConnection implements Connection {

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
        return leakInfo.borrowTime;
    }

    Throwable getBorrowStack() {
        return leakInfo.borrowStack;
    }

    boolean markLeakReported() {
        if (!leakInfo.reported) {
            leakInfo.reported = true;
            return true;
        }
        return false;
    }

    void markClosedExternally() {
        closed = true;
        delegate = null;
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
            return open().createStatement();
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
            return open().createStatement(resultSetType, resultSetConcurrency);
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
            return open().createStatement(resultSetType, resultSetConcurrency, resultSetHoldability);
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
            return open().prepareStatement(sql);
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
            return open().prepareStatement(sql, resultSetType, resultSetConcurrency);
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
            return open().prepareStatement(sql, resultSetType, resultSetConcurrency, resultSetHoldability);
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
            return open().prepareStatement(sql, autoGeneratedKeys);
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
            return open().prepareStatement(sql, columnIndexes);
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
            return open().prepareStatement(sql, columnNames);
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
            return open().prepareCall(sql);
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
            return open().prepareCall(sql, resultSetType, resultSetConcurrency);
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
            return open().prepareCall(sql, resultSetType, resultSetConcurrency, resultSetHoldability);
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
