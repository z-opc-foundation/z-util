package com.zifang.util.db.session;

import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.MappedStatement;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 默认 SqlSession 实现：委托 Executor 执行语句，缓存 Mapper 代理。
 */
public class DefaultSqlSession implements SqlSession {

    private final Configuration configuration;
    private final Executor executor;
    private final boolean autoCommit;
    private final Map<Class<?>, Object> mapperCache = new ConcurrentHashMap<>();
    private boolean dirty;
    private boolean closed;

    public DefaultSqlSession(Configuration configuration, Executor executor) {
        this.configuration = configuration;
        this.executor = executor;
        this.autoCommit = executor.getConnectionAccessor() == null || executor.getConnectionAccessor().isAutoCommit();
    }

    @Override
    public <T> T selectOne(String statement) {
        return selectOne(statement, null);
    }

    @Override
    public <T> T selectOne(String statement, Object parameter) {
        MappedStatement ms = configuration.getMappedStatement(statement);
        return executor.selectOne(ms, parameter);
    }

    @Override
    public <E> List<E> selectList(String statement) {
        return selectList(statement, null);
    }

    @Override
    public <E> List<E> selectList(String statement, Object parameter) {
        return selectList(statement, parameter, RowBounds.DEFAULT);
    }

    @Override
    public <E> List<E> selectList(String statement, Object parameter, RowBounds rowBounds) {
        MappedStatement ms = configuration.getMappedStatement(statement);
        return executor.query(ms, parameter, rowBounds);
    }

    @Override
    public <K, V> Map<K, V> selectMap(String statement, Object parameter, String mapKey) {
        MappedStatement ms = configuration.getMappedStatement(statement);
        return executor.selectMap(ms, parameter, mapKey);
    }

    @Override
    public int insert(String statement) {
        return insert(statement, null);
    }

    @Override
    public int insert(String statement, Object parameter) {
        return update(statement, parameter);
    }

    @Override
    public int update(String statement) {
        return update(statement, null);
    }

    @Override
    public int update(String statement, Object parameter) {
        checkOpen();
        MappedStatement ms = configuration.getMappedStatement(statement);
        int rows = executor.update(ms, parameter);
        dirty = true;
        return rows;
    }

    @Override
    public int delete(String statement) {
        return update(statement, null);
    }

    @Override
    public int delete(String statement, Object parameter) {
        return update(statement, parameter);
    }

    @Override
    public void commit() {
        commit(false);
    }

    @Override
    public void commit(boolean force) {
        if (autoCommit && !force) return;
        try {
            executor.commit();
            dirty = false;
        } catch (SQLException e) {
            throw new PersistenceException("提交事务失败: " + e.getMessage(), e);
        }
    }

    @Override
    public void rollback() {
        rollback(false);
    }

    @Override
    public void rollback(boolean force) {
        if (autoCommit && !force) return;
        try {
            executor.rollback();
            dirty = false;
        } catch (SQLException e) {
            throw new PersistenceException("回滚事务失败: " + e.getMessage(), e);
        }
    }

    @Override
    public <T> T getMapper(Class<T> type) {
        checkOpen();
        if (!configuration.isMapperRegistered(type)) {
            configuration.addMapper(type);
        }
        @SuppressWarnings("unchecked")
        T mapper = (T) mapperCache.computeIfAbsent(type, k -> Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[]{type}, new MapperProxy(this, type)));
        return mapper;
    }

    @Override
    public Connection getConnection() {
        try {
            return executor.getConnection();
        } catch (SQLException e) {
            throw new PersistenceException("获取连接失败: " + e.getMessage(), e);
        }
    }

    @Override
    public Configuration getConfiguration() {
        return configuration;
    }

    @Override
    public ConnectionAccessor getConnectionAccessor() {
        return executor.getConnectionAccessor();
    }

    public Executor getExecutor() {
        return executor;
    }

    public boolean isDirty() {
        return dirty;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        executor.close();
    }

    private void checkOpen() {
        if (closed) throw new PersistenceException("SqlSession 已关闭");
    }
}
