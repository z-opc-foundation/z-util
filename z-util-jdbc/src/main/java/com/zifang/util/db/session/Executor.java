package com.zifang.util.db.session;

import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.MappedStatement;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/**
 * 执行器（对标 MyBatis Executor）：负责语句执行、结果映射与事务提交/回滚。
 */
public interface Executor {

    <E> List<E> query(MappedStatement ms, Object parameter);

    <E> List<E> query(MappedStatement ms, Object parameter, RowBounds rowBounds);

    <K, V> Map<K, V> selectMap(MappedStatement ms, Object parameter, String mapKey);

    <T> T selectOne(MappedStatement ms, Object parameter);

    int update(MappedStatement ms, Object parameter);

    void commit() throws SQLException;

    void rollback() throws SQLException;

    void close();

    Connection getConnection() throws SQLException;

    Configuration getConfiguration();

    ConnectionAccessor getConnectionAccessor();
}
