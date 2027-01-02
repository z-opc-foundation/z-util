package com.zifang.util.db.session;

import com.zifang.util.db.mapping.BoundSql;
import com.zifang.util.db.mapping.MappedStatement;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 语句处理器：插件链中被拦截的主要扩展点（对标 MyBatis StatementHandler）。
 */
public interface StatementHandler {

    MappedStatement getMappedStatement();

    com.zifang.util.db.mapping.Configuration getConfiguration();

    BoundSql getBoundSql();

    Connection getConnection();

    PreparedStatement prepare() throws SQLException;

    void parameterize(PreparedStatement ps) throws SQLException;

    ResultSet query(PreparedStatement ps) throws SQLException;

    int update(PreparedStatement ps) throws SQLException;
}
