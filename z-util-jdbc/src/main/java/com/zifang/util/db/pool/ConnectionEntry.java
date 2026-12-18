package com.zifang.util.db.pool;

import com.zifang.util.core.pattern.pool.PooledObject;

import java.sql.Connection;

/**
 * 连接池条目：在 pattern 模块 {@link PooledObject} 基础上保存连接默认状态与损坏标记，
 * 避免每次借出时重新读取 JDBC 元数据。
 */
class ConnectionEntry extends PooledObject<Connection> {

    final boolean defaultAutoCommit;
    final boolean defaultReadOnly;
    final int defaultTransactionIsolation;
    final String defaultCatalog;
    final String defaultSchema;

    private volatile boolean broken;

    ConnectionEntry(Connection connection, boolean defaultAutoCommit, boolean defaultReadOnly,
                    int defaultTransactionIsolation, String defaultCatalog, String defaultSchema) {
        super(connection);
        this.defaultAutoCommit = defaultAutoCommit;
        this.defaultReadOnly = defaultReadOnly;
        this.defaultTransactionIsolation = defaultTransactionIsolation;
        this.defaultCatalog = defaultCatalog;
        this.defaultSchema = defaultSchema;
    }

    boolean isBroken() {
        return broken;
    }

    void markBroken() {
        broken = true;
    }
}
