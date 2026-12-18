package com.zifang.util.db.pool;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 借出连接的代理处理器：拦截关闭/状态修改/事务调用，关闭时归还到连接池。
 */
class ZPooledConnectionHandler implements InvocationHandler {

    private final ZConnectionPool pool;
    private final Connection delegate;
    private final boolean pooled;
    private final long borrowTime;
    private final Throwable borrowStack;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicBoolean leakReported = new AtomicBoolean(false);
    private Connection proxy;

    private volatile boolean broken;
    private volatile boolean autoCommitDirty;
    private volatile boolean readOnlyDirty;
    private volatile boolean isolationDirty;
    private volatile boolean catalogDirty;
    private volatile boolean schemaDirty;
    private volatile boolean commitStateDirty;

    private boolean originalAutoCommit;
    private boolean originalReadOnly;
    private int originalIsolation;
    private String originalCatalog;
    private String originalSchema;

    ZPooledConnectionHandler(ZConnectionPool pool, Connection delegate, boolean pooled, boolean captureStackTrace) {
        this.pool = pool;
        this.delegate = delegate;
        this.pooled = pooled;
        this.borrowTime = System.currentTimeMillis();
        this.borrowStack = captureStackTrace ? new Throwable("Connection leak detection stack trace") : null;
        captureDefaults();
    }

    Connection bindProxy(Connection proxy) {
        this.proxy = proxy;
        return proxy;
    }

    Connection getProxy() {
        return proxy;
    }

    Connection getDelegate() {
        return delegate;
    }

    boolean isClosed() {
        return closed.get();
    }

    boolean isPooled() {
        return pooled;
    }

    boolean isBroken() {
        return broken;
    }

    long getBorrowTime() {
        return borrowTime;
    }

    Throwable getBorrowStack() {
        return borrowStack;
    }

    void markClosedExternally() {
        closed.set(true);
    }

    boolean markLeakReported() {
        return leakReported.compareAndSet(false, true);
    }

    private void captureDefaults() {
        try {
            originalAutoCommit = delegate.getAutoCommit();
            originalReadOnly = delegate.isReadOnly();
            originalIsolation = delegate.getTransactionIsolation();
            originalCatalog = delegate.getCatalog();
        } catch (SQLException e) {
            // 极端驱动不支持时按配置默认值兜底
            originalAutoCommit = pool.getConfig().isAutoCommit();
            originalReadOnly = pool.getConfig().isReadOnly();
            originalIsolation = 0;
        }
        try {
            originalSchema = delegate.getSchema();
        } catch (Throwable ignored) {
            originalSchema = null;
        }
    }

    void resetConnectionState() throws SQLException {
        if (broken || delegate.isClosed()) {
            throw new SQLException("Connection is broken or already closed");
        }
        if (commitStateDirty && !delegate.getAutoCommit()) {
            delegate.rollback();
        }
        commitStateDirty = false;
        if (autoCommitDirty) {
            delegate.setAutoCommit(originalAutoCommit);
            autoCommitDirty = false;
        }
        if (isolationDirty) {
            if (originalIsolation != 0) {
                delegate.setTransactionIsolation(originalIsolation);
            }
            isolationDirty = false;
        }
        if (readOnlyDirty) {
            delegate.setReadOnly(originalReadOnly);
            readOnlyDirty = false;
        }
        if (catalogDirty) {
            if (originalCatalog != null) {
                delegate.setCatalog(originalCatalog);
            }
            catalogDirty = false;
        }
        if (schemaDirty) {
            if (originalSchema != null) {
                try {
                    delegate.setSchema(originalSchema);
                } catch (Throwable ignored) {
                    // 驱动不支持 schema 重置时忽略
                }
            }
            schemaDirty = false;
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String name = method.getName();
        int argc = args == null ? 0 : args.length;

        if ("close".equals(name) && argc == 0) {
            closeConnection();
            return null;
        }
        if ("isClosed".equals(name) && argc == 0) {
            return closed.get() || safeIsDelegateClosed();
        }
        if ("abort".equals(name) && argc == 1) {
            if (closed.compareAndSet(false, true)) {
                if (pooled) {
                    pool.abortConnection(this);
                } else {
                    closeDelegateQuietly();
                }
            }
            return null;
        }
        if ("equals".equals(name) && argc == 1) {
            return proxy == args[0];
        }
        if ("hashCode".equals(name) && argc == 0) {
            return System.identityHashCode(proxy);
        }
        if ("toString".equals(name) && argc == 0) {
            return "ZPooledConnection[" + pool.getPoolName() + "](" + delegate + ")";
        }
        if ("unwrap".equals(name) && argc == 1) {
            Class<?> iface = (Class<?>) args[0];
            if (iface.isInstance(proxy)) {
                return proxy;
            }
            return delegate.unwrap(iface);
        }
        if ("isWrapperFor".equals(name) && argc == 1) {
            Class<?> iface = (Class<?>) args[0];
            return iface.isInstance(proxy) || delegate.isWrapperFor(iface);
        }

        if ("setAutoCommit".equals(name) && argc == 1) {
            Object result = invokeDelegate(method, args);
            autoCommitDirty = true;
            if (!((Boolean) args[0])) {
                commitStateDirty = true;
            }
            return result;
        }
        if ("getAutoCommit".equals(name) && argc == 0) {
            return invokeDelegate(method, args);
        }
        if ("setReadOnly".equals(name) && argc == 1) {
            Object result = invokeDelegate(method, args);
            readOnlyDirty = true;
            return result;
        }
        if ("setTransactionIsolation".equals(name) && argc == 1) {
            Object result = invokeDelegate(method, args);
            isolationDirty = true;
            return result;
        }
        if ("setCatalog".equals(name) && argc == 1) {
            Object result = invokeDelegate(method, args);
            catalogDirty = true;
            return result;
        }
        if ("setSchema".equals(name) && argc == 1) {
            Object result = invokeDelegate(method, args);
            schemaDirty = true;
            return result;
        }
        if (("commit".equals(name) || "rollback".equals(name)) && argc == 0) {
            Object result = invokeDelegate(method, args);
            commitStateDirty = false;
            return result;
        }
        if (("createStatement".equals(name) || "prepareStatement".equals(name) || "prepareCall".equals(name))) {
            commitStateDirty = true;
            return invokeDelegate(method, args);
        }
        return invokeDelegate(method, args);
    }

    private void closeConnection() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        if (pooled) {
            pool.releaseConnection(this);
        } else {
            closeDelegateQuietly();
        }
    }

    private void closeDelegateQuietly() {
        try {
            delegate.close();
        } catch (Throwable ignored) {
            // ignore
        }
    }

    private boolean safeIsDelegateClosed() {
        try {
            return delegate.isClosed();
        } catch (SQLException e) {
            return true;
        }
    }

    private Object invokeDelegate(Method method, Object[] args) throws Throwable {
        if (closed.get() && !"getAutoCommit".equals(method.getName()) && !"isClosed".equals(method.getName())) {
            // 与 Hikari 一致：代理关闭后再操作按需交由底层表现，但提前抛出更清晰
            if ("getMetaData".equals(method.getName()) || "getWarnings".equals(method.getName())) {
                // fall through
            } else {
                throw new SQLException("Connection is closed");
            }
        }
        try {
            return method.invoke(delegate, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getTargetException();
            markBrokenIfCommunicationError(cause);
            throw cause;
        }
    }

    private void markBrokenIfCommunicationError(Throwable cause) {
        if (cause instanceof SQLException) {
            String state = ((SQLException) cause).getSQLState();
            if (state != null && state.startsWith("08")) {
                broken = true;
            }
        }
    }
}
