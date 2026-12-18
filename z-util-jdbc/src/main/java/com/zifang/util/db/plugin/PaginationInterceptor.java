package com.zifang.util.db.plugin;

import com.zifang.util.db.mapping.BoundSql;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.MappedStatement;
import com.zifang.util.db.mapping.ParameterMapping;
import com.zifang.util.db.mapping.SqlCommandType;
import com.zifang.util.db.session.StatementHandler;
import com.zifang.util.db.type.TypeHandler;
import com.zifang.util.db.type.TypeHandlerRegistry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;

/**
 * 本框架物理分页拦截器：拦截 StatementHandler.prepare()，
 * 依据 {@link PageContext} 执行 count 查询并改写分页 SQL。
 */
@Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {}))
public class PaginationInterceptor implements Interceptor {

    private static final String COUNT_ALIAS = "page_count_";

    private boolean countEnabled = true;

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        PageContext.PageParam param = PageContext.current();
        if (param == null) return invocation.proceed();
        StatementHandler handler = (StatementHandler) invocation.getTarget();
        MappedStatement ms = handler.getMappedStatement();
        if (ms != null && ms.getCommandType() != SqlCommandType.SELECT) {
            return invocation.proceed();
        }
        Connection connection = handler.getConnection();
        BoundSql boundSql = handler.getBoundSql();
        Configuration configuration = handler.getConfiguration();
        try {
            if (countEnabled && param.getTotal() == null) {
                param.setTotal(queryTotal(connection, boundSql, configuration));
            }
            PageDialect dialect = PageDialect.resolve(connection);
            String pageSql = dialect.buildPageSql(boundSql.getSql(), param.getOffset(), param.getSize());
            boundSql.setSql(pageSql);
            return invocation.proceed();
        } finally {
            PageContext.clear();
        }
    }

    @Override
    public Object plugin(Object target) {
        if (target instanceof StatementHandler) {
            return Plugin.wrap(target, this);
        }
        return target;
    }

    private long queryTotal(Connection connection, BoundSql boundSql, Configuration configuration) throws SQLException {
        String countSql = "SELECT COUNT(*) FROM ( " + boundSql.getSql() + " ) " + COUNT_ALIAS;
        try (PreparedStatement ps = connection.prepareStatement(countSql)) {
            bindParameters(ps, boundSql, configuration);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void bindParameters(PreparedStatement ps, BoundSql boundSql, Configuration configuration) throws SQLException {
        List<ParameterMapping> mappings = boundSql.getParameterMappings();
        TypeHandlerRegistry registry = configuration == null ? new TypeHandlerRegistry()
                : configuration.getTypeHandlerRegistry();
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

    public boolean isCountEnabled() { return countEnabled; }
    public void setCountEnabled(boolean countEnabled) { this.countEnabled = countEnabled; }
}
