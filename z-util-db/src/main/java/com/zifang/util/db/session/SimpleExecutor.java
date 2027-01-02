package com.zifang.util.db.session;

import com.zifang.util.db.mapping.BoundSql;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.MappedStatement;
import com.zifang.util.db.mapping.SelectKey;
import com.zifang.util.db.mapping.SqlCommandType;
import com.zifang.util.db.mapping.SqlSource;
import com.zifang.util.db.support.MetaObject;
import com.zifang.util.db.type.TypeHandlerRegistry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 简单执行器：每次语句新建 StatementHandler 并在连接上执行，支持插件链与主键回填。
 */
public class SimpleExecutor implements Executor {

    private static final Logger log = LoggerFactory.getLogger(SimpleExecutor.class);

    private final Configuration configuration;
    private final ConnectionAccessor connectionAccessor;

    public SimpleExecutor(Configuration configuration, ConnectionAccessor connectionAccessor) {
        this.configuration = configuration;
        this.connectionAccessor = connectionAccessor;
    }

    @Override
    public Configuration getConfiguration() {
        return configuration;
    }

    @Override
    public ConnectionAccessor getConnectionAccessor() {
        return connectionAccessor;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return connectionAccessor.getConnection();
    }

    @Override
    public <E> List<E> query(MappedStatement ms, Object parameter) {
        return query(ms, parameter, RowBounds.DEFAULT);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <E> List<E> query(MappedStatement ms, Object parameter, RowBounds rowBounds) {
        BoundSql boundSql = ms.getSqlSource().getBoundSql(parameter);
        List<E> rows = doQuery(ms, boundSql);
        if (rowBounds != null && rowBounds != RowBounds.DEFAULT) {
            int from = Math.min(rowBounds.getOffset(), rows.size());
            int to = rowBounds.getLimit() == Integer.MAX_VALUE
                    ? rows.size() : Math.min(rows.size(), from + rowBounds.getLimit());
            return new java.util.ArrayList<>(rows.subList(from, to));
        }
        return rows;
    }

    @SuppressWarnings("unchecked")
    private <E> List<E> doQuery(MappedStatement ms, BoundSql boundSql) {
        try {
            Connection connection = connectionAccessor.getConnection();
            StatementHandler handler = configuration.newStatementHandler(ms, boundSql, connection);
            PreparedStatement ps = null;
            ResultSet rs = null;
            try {
                ps = handler.prepare();
                if (ms.getTimeout() > 0) ps.setQueryTimeout(ms.getTimeout());
                handler.parameterize(ps);
                rs = handler.query(ps);
                return (List<E>) ResultSetMapper.mapRows(configuration, ms, rs, this);
            } finally {
                closeQuietly(rs);
                closeQuietly(ps);
            }
        } catch (SQLException e) {
            throw new PersistenceException("查询失败 [" + ms.getId() + "]: " + e.getMessage(), e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T selectOne(MappedStatement ms, Object parameter) {
        List<T> rows = query(ms, parameter);
        if (rows.isEmpty()) return null;
        if (rows.size() > 1) {
            throw new PersistenceException("期望单条结果，实际返回 " + rows.size() + " 条 [" + ms.getId() + "]");
        }
        return rows.get(0);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <K, V> Map<K, V> selectMap(MappedStatement ms, Object parameter, String mapKey) {
        List<Object> rows = query(ms, parameter);
        Map<K, V> result = new LinkedHashMap<>();
        for (Object row : rows) {
            Object key;
            if (row instanceof Map) {
                key = ((Map<?, ?>) row).get(mapKey);
                if (key == null) key = findCaseInsensitive((Map<?, ?>) row, mapKey);
            } else {
                key = new MetaObject(row).getValue(mapKey);
            }
            result.put((K) key, (V) row);
        }
        return result;
    }

    private static Object findCaseInsensitive(Map<?, ?> map, String key) {
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (e.getKey() != null && String.valueOf(e.getKey()).equalsIgnoreCase(key)) return e.getValue();
        }
        return null;
    }

    @Override
    public int update(MappedStatement ms, Object parameter) {
        SelectKey selectKey = ms.getSelectKey();
        if (selectKey != null && selectKey.isBefore()) {
            executeSelectKey(selectKey, parameter);
        }
        int rows;
        try {
            Connection connection = connectionAccessor.getConnection();
            BoundSql boundSql = ms.getSqlSource().getBoundSql(parameter);
            StatementHandler handler = configuration.newStatementHandler(ms, boundSql, connection);
            PreparedStatement ps = null;
            try {
                ps = handler.prepare();
                if (ms.getTimeout() > 0) ps.setQueryTimeout(ms.getTimeout());
                handler.parameterize(ps);
                rows = handler.update(ps);
                if (ms.isUseGeneratedKeys()) {
                    backfillGeneratedKeys(ms, ps, parameter);
                }
            } finally {
                closeQuietly(ps);
            }
        } catch (SQLException e) {
            throw new PersistenceException("更新失败 [" + ms.getId() + "]: " + e.getMessage(), e);
        }
        if (selectKey != null && !selectKey.isBefore()) {
            executeSelectKey(selectKey, parameter);
        }
        return rows;
    }

    private void executeSelectKey(SelectKey selectKey, Object parameter) {
        if (selectKey.getSqlSource() == null) return;
        MappedStatement temp = new MappedStatement();
        temp.setId("selectKey");
        temp.setCommandType(SqlCommandType.SELECT);
        temp.setSqlSource(selectKey.getSqlSource());
        Class<?> resultType = selectKey.getResultType();
        if (resultType == null) resultType = resolvePropertyType(parameter, selectKey.getKeyProperty());
        temp.setResultType(resultType == null ? Object.class : resultType);
        List<Object> rows = query(temp, parameter);
        if (rows.isEmpty()) return;
        Object keyValue = rows.get(0);
        applyKey(parameter, selectKey.getKeyProperty(), selectKey.getKeyColumn(), keyValue);
    }

    private void backfillGeneratedKeys(MappedStatement ms, PreparedStatement ps, Object parameter) throws SQLException {
        ResultSet keys = ps.getGeneratedKeys();
        if (keys == null) return;
        try {
            if (keys.next()) {
                Object value = ms.getKeyColumn() != null ? keys.getObject(ms.getKeyColumn()) : keys.getObject(1);
                applyKey(parameter, ms.getKeyProperty(), ms.getKeyColumn(), value);
            }
        } finally {
            closeQuietly(keys);
        }
    }

    @SuppressWarnings("unchecked")
    private void applyKey(Object parameter, String keyProperty, String keyColumn, Object value) {
        if (parameter == null || value == null) return;
        String property = keyProperty;
        if ((property == null || property.isEmpty()) && keyColumn != null) {
            property = configuration.columnToProperty(keyColumn);
            property = Character.toLowerCase(property.charAt(0)) + property.substring(1);
        }
        if (property == null || property.isEmpty()) return;
        Object target = parameter;
        if (parameter instanceof com.zifang.util.db.mapping.ParameterResolver.SimpleParameter) {
            target = ((com.zifang.util.db.mapping.ParameterResolver.SimpleParameter) parameter).getValue();
        }
        if (target == null) return;
        Class<?> propertyType = resolvePropertyType(target, property);
        Object converted = ResultSetMapper.convert(configuration, value, propertyType, null);
        try {
            new MetaObject(target).setValue(property, converted);
        } catch (Exception e) {
            throw new PersistenceException("主键回填失败: "
                    + target.getClass().getName() + "." + property, e);
        }
    }

    private static Class<?> resolvePropertyType(Object parameter, String property) {
        if (parameter == null || property == null) return null;
        Object target = parameter;
        if (target instanceof Map) {
            Object v = ((Map<?, ?>) target).get(property);
            return v == null ? null : v.getClass();
        }
        if (target instanceof com.zifang.util.db.mapping.ParameterResolver.SimpleParameter) {
            return ((com.zifang.util.db.mapping.ParameterResolver.SimpleParameter) target).getValue() == null
                    ? null : ((com.zifang.util.db.mapping.ParameterResolver.SimpleParameter) target).getValue().getClass();
        }
        java.lang.reflect.Method setter = MetaObject.findSetter(target.getClass(), property);
        if (setter != null) return setter.getParameterTypes()[0];
        java.lang.reflect.Field f = MetaObject.findField(target.getClass(), property);
        return f == null ? null : f.getType();
    }

    @Override
    public void commit() throws SQLException {
        connectionAccessor.commit();
    }

    @Override
    public void rollback() throws SQLException {
        connectionAccessor.rollback();
    }

    @Override
    public void close() {
        connectionAccessor.close();
    }

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (Exception e) {
            log.warn("关闭 JDBC 资源失败: {}", closeable.getClass().getName(), e);
        }
    }
}
