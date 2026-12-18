package com.zifang.util.db.session;

import com.zifang.util.db.mapping.Configuration;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 默认会话工厂。
 */
public class DefaultSqlSessionFactory implements SqlSessionFactory {

    private final Configuration configuration;

    public DefaultSqlSessionFactory(Configuration configuration) {
        if (configuration == null) throw new IllegalArgumentException("configuration 不能为空");
        this.configuration = configuration;
    }

    @Override
    public Configuration getConfiguration() {
        return configuration;
    }

    @Override
    public SqlSession openSession() {
        return openSession(false);
    }

    @Override
    public SqlSession openSession(boolean autoCommit) {
        return openSession(new SimpleConnectionAccessor(configuration.getDataSource(), autoCommit));
    }

    @Override
    public SqlSession openSession(ConnectionAccessor connectionAccessor) {
        Executor executor = configuration.newExecutor(connectionAccessor);
        return new DefaultSqlSession(configuration, executor);
    }

    /** 绑定外部已有连接打开会话（常用于事务内共享连接）。 */
    public SqlSession openSessionWithConnection(Connection connection, boolean autoCommit) {
        return openSession(new SingleConnectionAccessor(connection, autoCommit));
    }

    /** 外部连接访问器：连接生命周期由调用方管理，close 不关闭连接。 */
    public static final class SingleConnectionAccessor implements ConnectionAccessor {
        private final Connection connection;
        private final boolean autoCommit;

        public SingleConnectionAccessor(Connection connection, boolean autoCommit) {
            this.connection = connection;
            this.autoCommit = autoCommit;
        }

        @Override
        public Connection getConnection() {
            return connection;
        }

        @Override
        public void commit() throws SQLException {
            connection.commit();
        }

        @Override
        public void rollback() throws SQLException {
            connection.rollback();
        }

        @Override
        public void close() {
            // 连接由调用方管理
        }

        @Override
        public boolean isAutoCommit() {
            return autoCommit;
        }
    }
}
