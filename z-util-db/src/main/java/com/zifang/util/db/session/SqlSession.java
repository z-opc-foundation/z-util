package com.zifang.util.db.session;

import com.zifang.util.db.mapping.Configuration;

import java.io.Closeable;
import java.sql.Connection;
import java.util.List;
import java.util.Map;

/**
 * SQL 会话（对标 MyBatis SqlSession）。
 */
public interface SqlSession extends Closeable {

    <T> T selectOne(String statement);

    <T> T selectOne(String statement, Object parameter);

    <E> List<E> selectList(String statement);

    <E> List<E> selectList(String statement, Object parameter);

    <E> List<E> selectList(String statement, Object parameter, RowBounds rowBounds);

    <K, V> Map<K, V> selectMap(String statement, Object parameter, String mapKey);

    int insert(String statement);

    int insert(String statement, Object parameter);

    int update(String statement);

    int update(String statement, Object parameter);

    int delete(String statement);

    int delete(String statement, Object parameter);

    void commit();

    void commit(boolean force);

    void rollback();

    void rollback(boolean force);

    <T> T getMapper(Class<T> type);

    Connection getConnection();

    Configuration getConfiguration();

    ConnectionAccessor getConnectionAccessor();

    @Override
    void close();
}
