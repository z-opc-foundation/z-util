package com.zifang.util.db.transaction;

import com.zifang.util.db.define.Isolation;
import com.zifang.util.db.define.Propagation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * 事务管理器：管理 JDBC Connection 的获取/释放、嵌套、传播。
 * <p>
 * 多数据源安全：每个线程按 DataSource 维护独立的 ConnectionHolder 栈，
 * 并将当前事务连接绑定到 {@link TransactionContext}，使 Mapper/SqlSession 与
 * DynamicQuery 在同一事务内复用同一连接。
 */
public class TransactionManager {

    private static final Logger log = LoggerFactory.getLogger(TransactionManager.class);

    private static final ThreadLocal<Map<DataSource, Deque<ConnectionHolder>>> STACKS =
            ThreadLocal.withInitial(HashMap::new);

    private final DataSource dataSource;
    private volatile boolean routeReadOnlyToSlave;

    public TransactionManager(DataSource dataSource) {
        if (dataSource == null) throw new IllegalArgumentException("dataSource");
        this.dataSource = dataSource;
    }

    /**
     * 只读事务是否自动路由到 {@link com.zifang.util.db.routing.ReadWriteDataSource} 的从库。
     * 默认关闭：事务连接始终落主库，用户需要显式 opt-in。
     */
    public TransactionManager routeReadOnlyToSlave(boolean enabled) {
        this.routeReadOnlyToSlave = enabled;
        return this;
    }

    public boolean isRouteReadOnlyToSlave() {
        return routeReadOnlyToSlave;
    }

    private static int toJdbc(Isolation i) {
        switch (i) {
            case READ_UNCOMMITTED:
                return Connection.TRANSACTION_READ_UNCOMMITTED;
            case READ_COMMITTED:
                return Connection.TRANSACTION_READ_COMMITTED;
            case REPEATABLE_READ:
                return Connection.TRANSACTION_REPEATABLE_READ;
            case SERIALIZABLE:
                return Connection.TRANSACTION_SERIALIZABLE;
            default:
                return -1;
        }
    }

    private Deque<ConnectionHolder> stack() {
        Map<DataSource, Deque<ConnectionHolder>> map = STACKS.get();
        Deque<ConnectionHolder> stack = map.get(dataSource);
        if (stack == null) {
            stack = new ArrayDeque<>();
            map.put(dataSource, stack);
        }
        return stack;
    }

    private Deque<ConnectionHolder> existingStack() {
        return STACKS.get().get(dataSource);
    }

    private void cleanupIfEmpty(Deque<ConnectionHolder> stack) {
        if (stack.isEmpty()) {
            Map<DataSource, Deque<ConnectionHolder>> map = STACKS.get();
            map.remove(dataSource);
            if (map.isEmpty()) STACKS.remove();
            TransactionContext.unbind(dataSource);
        } else {
            Connection top = stack.peek().conn;
            if (top == null) {
                // 栈顶为 NOT_SUPPORTED 挂起标记：当前作用域不绑定事务连接
                TransactionContext.unbind(dataSource);
            } else {
                TransactionContext.bind(dataSource, top);
            }
        }
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    public void begin() {
        begin(Propagation.REQUIRED, Isolation.DEFAULT, false);
    }

    public void begin(Propagation propagation, Isolation isolation, boolean readOnly) {
        Deque<ConnectionHolder> stack = stack();
        ConnectionHolder top = stack.peek();
        // 栈顶为挂起标记时，外层事务处于挂起态，当前作用域视为无活动事务
        ConnectionHolder outer = (top != null && !top.suspended) ? top : null;

        if (outer != null) {
            switch (propagation) {
                case MANDATORY:
                case SUPPORTS:
                case REQUIRED:
                    // 复用当前事务连接
                    return;
                case NEVER:
                    throw new TransactionException("已有活动事务，但传播行为为 NEVER");
                case NOT_SUPPORTED:
                    // 挂起当前事务：压入标记并解绑当前连接，后续操作不参与外层事务
                    stack.push(ConnectionHolder.suspended());
                    TransactionContext.unbind(dataSource);
                    return;
                case REQUIRES_NEW: {
                    ConnectionHolder holder = openConnection(isolation, readOnly, true);
                    stack.push(holder);
                    TransactionContext.bind(dataSource, holder.conn);
                    return;
                }
                case NESTED: {
                    ConnectionHolder holder = new ConnectionHolder(outer.conn, false);
                    holder.createSavepoint();
                    stack.push(holder);
                    return;
                }
                default:
                    return;
            }
        }

        if (top != null && top.suspended) {
            if (propagation == Propagation.NEVER || propagation == Propagation.NOT_SUPPORTED) {
                return;
            }
        } else if (propagation == Propagation.NEVER || propagation == Propagation.NOT_SUPPORTED) {
            return;
        }
        if (propagation == Propagation.SUPPORTS) {
            // 无活动事务时 SUPPORTS 以非事务方式执行
            return;
        }
        if (propagation == Propagation.MANDATORY) {
            throw new TransactionException("MANDATORY 传播需要已有活动事务");
        }
        ConnectionHolder holder = openConnection(isolation, readOnly, true);
        stack.push(holder);
        TransactionContext.bind(dataSource, holder.conn);
    }

    private ConnectionHolder openConnection(Isolation isolation, boolean readOnly, boolean owner) {
        Connection conn = null;
        try {
            conn = acquireConnection(readOnly);
            conn.setAutoCommit(false);
            if (readOnly) {
                conn.setReadOnly(true);
            }
            if (isolation != null && isolation != Isolation.DEFAULT) {
                conn.setTransactionIsolation(toJdbc(isolation));
            }
            return new ConnectionHolder(conn, owner);
        } catch (SQLException e) {
            closeQuietly(conn);
            throw new TransactionException("无法从 DataSource 获取 Connection: " + e.getMessage(), e);
        }
    }

    private Connection acquireConnection(boolean readOnly) throws SQLException {
        if (!routeReadOnlyToSlave || !readOnly
                || com.zifang.util.db.routing.RoutingContext.target() != null) {
            return dataSource.getConnection();
        }
        try {
            return com.zifang.util.db.routing.RoutingContext.withTarget(
                    com.zifang.util.db.routing.RouteHint.SLAVE, () -> dataSource.getConnection());
        } catch (Exception e) {
            if (e instanceof SQLException) {
                throw (SQLException) e;
            }
            throw new SQLException(e.getMessage(), e);
        }
    }

    public boolean isActive() {
        Deque<ConnectionHolder> stack = existingStack();
        return stack != null && !stack.isEmpty() && !stack.peek().suspended;
    }

    public int getDepth() {
        Deque<ConnectionHolder> stack = existingStack();
        return stack == null ? 0 : stack.size();
    }

    public void setRollbackOnly() {
        Deque<ConnectionHolder> stack = existingStack();
        if (stack == null || stack.isEmpty()) return;
        for (ConnectionHolder h : stack) {
            if (!h.suspended) h.rollbackOnly = true;
        }
    }

    public boolean isRollbackOnly() {
        Deque<ConnectionHolder> stack = existingStack();
        if (stack == null || stack.isEmpty()) return false;
        ConnectionHolder top = stack.peek();
        return !top.suspended && top.rollbackOnly;
    }

    public Connection currentConnection() {
        Deque<ConnectionHolder> stack = existingStack();
        if (stack == null || stack.isEmpty()) return null;
        return stack.peek().conn;
    }

    public void commit() {
        Deque<ConnectionHolder> stack = existingStack();
        if (stack == null || stack.isEmpty()) {
            throw new TransactionException("没有活动事务，无法提交");
        }
        ConnectionHolder top = stack.peek();
        if (top.suspended) {
            // NOT_SUPPORTED 挂起帧结束时仅恢复外层事务绑定
            stack.pop();
            cleanupIfEmpty(stack);
            return;
        }
        if (top.savepoint != null) {
            Throwable failure = null;
            try {
                top.releaseSavepoint();
            } catch (RuntimeException e) {
                failure = e;
            } finally {
                stack.pop();
                cleanupIfEmpty(stack);
            }
            if (failure != null) {
                throw new TransactionException("提交失败: " + failure.getMessage(), failure);
            }
            return;
        }
        SQLException failure = null;
        try {
            if (top.rollbackOnly) {
                top.conn.rollback();
            } else {
                top.conn.commit();
            }
        } catch (SQLException e) {
            failure = e;
        } finally {
            stack.pop();
            if (top.owner) {
                closeQuietly(top.conn);
            }
            cleanupIfEmpty(stack);
        }
        if (failure != null) {
            throw new TransactionException("提交失败: " + failure.getMessage(), failure);
        }
    }

    public void rollback() {
        Deque<ConnectionHolder> stack = existingStack();
        if (stack == null || stack.isEmpty()) {
            throw new TransactionException("没有活动事务，无法回滚");
        }
        ConnectionHolder top = stack.peek();
        if (top.suspended) {
            stack.pop();
            cleanupIfEmpty(stack);
            return;
        }
        if (top.savepoint != null) {
            SQLException failure = null;
            try {
                top.conn.rollback(top.savepoint);
            } catch (SQLException e) {
                failure = e;
            } finally {
                top.savepoint = null;
                stack.pop();
                cleanupIfEmpty(stack);
            }
            if (failure != null) {
                throw new TransactionException("回滚失败: " + failure.getMessage(), failure);
            }
            return;
        }
        SQLException failure = null;
        try {
            top.conn.rollback();
        } catch (SQLException e) {
            failure = e;
        } finally {
            stack.pop();
            if (top.owner) {
                closeQuietly(top.conn);
            }
            cleanupIfEmpty(stack);
        }
        if (failure != null) {
            throw new TransactionException("回滚失败: " + failure.getMessage(), failure);
        }
    }

    public Map<String, Object> describe() {
        Map<String, Object> m = new HashMap<>();
        m.put("depth", getDepth());
        m.put("rollbackOnly", isRollbackOnly());
        return m;
    }

    private static void closeQuietly(Connection conn) {
        try {
            if (conn != null) conn.close();
        } catch (SQLException e) {
            log.warn("关闭事务 Connection 失败", e);
        }
    }

    private static class ConnectionHolder {
        final Connection conn;
        final boolean owner;
        final boolean suspended;
        Savepoint savepoint;
        boolean rollbackOnly;

        ConnectionHolder(Connection conn, boolean owner) {
            this(conn, owner, false);
        }

        ConnectionHolder(Connection conn, boolean owner, boolean suspended) {
            this.conn = conn;
            this.owner = owner;
            this.suspended = suspended;
        }

        static ConnectionHolder suspended() {
            return new ConnectionHolder(null, false, true);
        }

        void createSavepoint() {
            try {
                this.savepoint = conn.setSavepoint();
            } catch (SQLException e) {
                throw new TransactionException("setSavepoint 失败: " + e.getMessage(), e);
            }
        }

        void releaseSavepoint() {
            try {
                if (savepoint != null) {
                    conn.releaseSavepoint(savepoint);
                    savepoint = null;
                }
            } catch (SQLException e) {
                throw new TransactionException("releaseSavepoint 失败: " + e.getMessage(), e);
            }
        }
    }

    public static class TransactionException extends RuntimeException {
        public TransactionException(String message) {
            super(message);
        }

        public TransactionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
