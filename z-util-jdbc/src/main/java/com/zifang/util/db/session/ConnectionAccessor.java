package com.zifang.util.db.session;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 会话连接来源 SPI：独立使用时直取 DataSource；接入 Spring 事务时由外部提供
 * 绑定事务连接的实现。
 */
public interface ConnectionAccessor {

    Connection getConnection() throws SQLException;

    void commit() throws SQLException;

    void rollback() throws SQLException;

    void close();

    boolean isAutoCommit();
}
