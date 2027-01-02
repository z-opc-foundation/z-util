package com.zifang.util.db.session;

import com.zifang.util.db.mapping.BoundSql;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.MappedStatement;
import com.zifang.util.db.mapping.ParameterMapping;
import com.zifang.util.db.type.TypeHandler;
import com.zifang.util.db.type.TypeHandlerRegistry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;

/**
 * 默认语句处理器。
 */
public class DefaultStatementHandler implements StatementHandler {

    private final MappedStatement mappedStatement;
    private final BoundSql boundSql;
    private final Configuration configuration;
    private Connection connection;

    public DefaultStatementHandler(MappedStatement mappedStatement, BoundSql boundSql, Configuration configuration) {
        this.mappedStatement = mappedStatement;
        this.boundSql = boundSql;
        this.configuration = configuration;
    }

    public DefaultStatementHandler(MappedStatement mappedStatement, BoundSql boundSql, Configuration configuration,
                                   Connection connection) {
        this.mappedStatement = mappedStatement;
        this.boundSql = boundSql;
        this.configuration = configuration;
        this.connection = connection;
    }

    public void setConnection(Connection connection) {
        this.connection = connection;
    }

    @Override
    public MappedStatement getMappedStatement() { return mappedStatement; }

    @Override
    public Configuration getConfiguration() { return configuration; }

    @Override
    public BoundSql getBoundSql() { return boundSql; }

    @Override
    public Connection getConnection() { return connection; }

    @Override
    public PreparedStatement prepare() throws SQLException {
        if (connection == null) throw new IllegalStateException("StatementHandler 未绑定连接");
        if (mappedStatement.isUseGeneratedKeys()) {
            return connection.prepareStatement(boundSql.getSql(), Statement.RETURN_GENERATED_KEYS);
        }
        return connection.prepareStatement(boundSql.getSql());
    }

    @Override
    public void parameterize(PreparedStatement ps) throws SQLException {
        List<ParameterMapping> mappings = boundSql.getParameterMappings();
        TypeHandlerRegistry registry = configuration.getTypeHandlerRegistry();
        for (int i = 0; i < mappings.size(); i++) {
            ParameterMapping mapping = mappings.get(i);
            Object value = boundSql.resolveValue(mapping);
            if (value == null) {
                Integer jt = mapping.getJdbcType();
                ps.setNull(i + 1, jt == null ? Types.NULL : jt);
                continue;
            }
            TypeHandler<Object> handler = (TypeHandler<Object>) mapping.getTypeHandler();
            if (handler == null) handler = registry.getTypeHandler((Class<Object>) value.getClass());
            handler.setParameter(ps, i + 1, value, mapping.getJdbcType());
        }
    }

    @Override
    public ResultSet query(PreparedStatement ps) throws SQLException {
        return ps.executeQuery();
    }

    @Override
    public int update(PreparedStatement ps) throws SQLException {
        return ps.executeUpdate();
    }
}
