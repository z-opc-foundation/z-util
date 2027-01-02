package com.zifang.util.db.type;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 类型处理器：Java 类型与 JDBC 参数/结果列之间的双向转换。
 * 对标 MyBatis TypeHandler，可注册自定义实现。
 */
public interface TypeHandler<T> {

    void setParameter(PreparedStatement ps, int i, T parameter, Integer jdbcType) throws SQLException;

    T getResult(ResultSet rs, String columnName) throws SQLException;

    T getResult(ResultSet rs, int columnIndex) throws SQLException;
}
