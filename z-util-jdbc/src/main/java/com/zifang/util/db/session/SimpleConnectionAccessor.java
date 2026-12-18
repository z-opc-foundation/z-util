package com.zifang.util.db.session;

import com.zifang.util.db.transaction.TransactionContext;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 默认连接访问器：优先复用当前线程事务绑定连接，否则从 DataSource 取。
 */
public class SimpleConnectionAccessor implements ConnectionAccessor {

    private final DataSource dataSource;
    private final boolean autoCommit;
    private Connection connection;
    private Boolean originalAutoCommit;
    private boolean boundToTransaction;

    public SimpleConnectionAccessor(DataSource dataSource, boolean autoCommit) {
        if (dataSource == null) throw new IllegalArgumentException("dataSource 不能为空");
        this.dataSource = dataSource;
        this.autoCommit = autoCommit;
    }

    @Override
    public Connection getConnection() throws SQLException {
        if (connection != null) return connection;
        Connection bound = TransactionContext.acquire(dataSource);
        if (bound != null) {
            connection = bound;
            boundToTransaction = true;
            return connection;
        }
        connection = dataSource.getConnection();
        originalAutoCommit = connection.getAutoCommit();
        if (connection.getAutoCommit() != autoCommit) {
            connection.setAutoCommit(autoCommit);
        }
        return connection;
    }

    @Override
    public void commit() throws SQLException {
        if (connection == null || boundToTransaction || autoCommit) return;
        connection.commit();
    }

    @Override
    public void rollback() throws SQLException {
        if (connection == null || boundToTransaction || autoCommit) return;
        connection.rollback();
    }

    @Override
    public void close() {
        if (connection == null) return;
        try {
            if (!boundToTransaction && !autoCommit) {
                // 未提交的会话关闭时回滚，避免脏写
                try {
                    connection.rollback();
                } catch (SQLException ignored) {
                    // ignore
                }
            }
            if (!boundToTransaction) {
                if (originalAutoCommit != null && originalAutoCommit != autoCommit) {
                    try {
                        connection.setAutoCommit(originalAutoCommit);
                    } catch (SQLException ignored) {
                        // ignore
                    }
                }
                connection.close();
            }
        } catch (SQLException ignored) {
            // ignore
        } finally {
            connection = null;
        }
    }

    @Override
    public boolean isAutoCommit() {
        return autoCommit;
    }
}
