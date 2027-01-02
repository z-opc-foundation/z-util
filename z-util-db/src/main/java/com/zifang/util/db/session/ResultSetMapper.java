package com.zifang.util.db.session;

import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.MappedStatement;
import com.zifang.util.db.mapping.ResultMap;
import com.zifang.util.db.mapping.ResultMapping;
import com.zifang.util.db.support.MetaObject;
import com.zifang.util.db.type.TypeHandler;
import com.zifang.util.db.type.TypeHandlerRegistry;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ResultSet → Java 对象映射（显式 ResultMap、自动映射、嵌套查询/嵌套结果）。
 */
public final class ResultSetMapper {

    private static final Logger log = LoggerFactory.getLogger(ResultSetMapper.class);

    private ResultSetMapper() {
    }

    @SuppressWarnings("unchecked")
    public static <E> List<E> mapRows(Configuration config, MappedStatement ms, ResultSet rs, Executor executor) throws SQLException {
        List<E> out = new ArrayList<>();
        Class<?> targetType = resolveResultType(config, ms);
        ResultMap resultMap = resolveResultMap(config, ms);
        while (rs.next()) {
            out.add((E) mapRow(config, ms, targetType, resultMap, rs, executor));
        }
        return out;
    }

    public static Class<?> resolveResultType(Configuration config, MappedStatement ms) {
        ResultMap rm = resolveResultMap(config, ms);
        if (rm != null && rm.getType() != null) return rm.getType();
        if (ms.getResultType() != null) return ms.getResultType();
        return Map.class;
    }

    public static ResultMap resolveResultMap(Configuration config, MappedStatement ms) {
        if (ms.getResultMapId() == null) return null;
        return config.getResultMap(ms.getResultMapId());
    }

    @SuppressWarnings("unchecked")
    public static Object mapRow(Configuration config, MappedStatement ms, Class<?> targetType, ResultMap resultMap,
                                ResultSet rs, Executor executor) throws SQLException {
        if (Map.class.isAssignableFrom(targetType)) {
            return mapMap(rs);
        }
        if (isSimpleType(targetType)) {
            Object value = rs.getObject(1);
            return convert(config, value, targetType, null);
        }
        Object instance = instantiate(targetType);
        Map<String, Object> rowValues = readRow(rs);
        if (resultMap == null) {
            autoMap(config, instance, rs, rowValues, null);
            return instance;
        }
        applyResultMap(config, instance, resultMap, ms, rs, rowValues, executor, new HashSet<>());
        return instance;
    }

    private static Object mapMap(ResultSet rs) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            row.put(md.getColumnLabel(i), rs.getObject(i));
        }
        return row;
    }

    private static Map<String, Object> readRow(ResultSet rs) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            row.put(md.getColumnLabel(i), rs.getObject(i));
        }
        return row;
    }

    private static void applyResultMap(Configuration config, Object instance, ResultMap resultMap, MappedStatement ms,
                                       ResultSet rs, Map<String, Object> rowValues, Executor executor,
                                       Set<Object> visiting) throws SQLException {
        if (instance == null) return;
        Set<String> consumed = new HashSet<>();
        for (ResultMapping mapping : resultMap.getMappings()) {
            String property = mapping.getProperty();
            if (property == null) continue;
            if (mapping.getNestedSelect() != null) {
                Object keyValue = columnValue(mapping.getColumn(), rs, rowValues);
                if (keyValue == null) continue;
                String nestedId = resolveStatementId(config, ms, mapping.getNestedSelect());
                MappedStatement nested = config.getMappedStatement(nestedId);
                Object nestedParam = (keyValue != null && isSimpleType(keyValue.getClass()))
                        ? new com.zifang.util.db.mapping.ParameterResolver.SimpleParameter(keyValue, "value")
                        : keyValue;
                List<Object> nestedRows = executor.query(nested, nestedParam);
                Object value;
                if (mapping.isMany()) {
                    value = nestedRows;
                } else {
                    value = nestedRows.isEmpty() ? null : nestedRows.get(0);
                }
                safeSet(instance, property, value);
                continue;
            }
            if (mapping.getNestedResultMap() != null) {
                ResultMap nested = config.getResultMap(mapping.getNestedResultMap());
                if (nested == null) continue;
                Object nestedObj = instantiate(nested.getType());
                applyResultMap(config, nestedObj, nested, ms, rs, rowValues, executor, visiting);
                safeSet(instance, property, nestedObj);
                continue;
            }
            String column = mapping.getColumn();
            if (column == null) continue;
            consumed.add(column.toUpperCase());
            Object raw = columnValue(column, rs, rowValues);
            Object value;
            if (mapping.getTypeHandler() != null) {
                try {
                    value = ((TypeHandler<Object>) mapping.getTypeHandler()).getResult(rs, column);
                } catch (SQLException e) {
                    value = convert(config, raw, mapping.getJavaType(), null);
                }
            } else {
                value = convert(config, raw, mapping.getJavaType(), mapping.getTypeHandler());
            }
            if (value != null || config.isCallSettersOnNulls()) {
                safeSet(instance, property, value);
            }
        }
        if (resultMap.isAutoMapping()) {
            autoMap(config, instance, rs, rowValues, consumed);
        }
    }

    private static void autoMap(Configuration config, Object instance, ResultSet rs, Map<String, Object> rowValues,
                                Set<String> consumed) {
        ResultSetMetaData md;
        int columnCount;
        try {
            md = rs.getMetaData();
            columnCount = md.getColumnCount();
        } catch (SQLException e) {
            return;
        }
        Class<?> type = instance.getClass();
        for (int i = 1; i <= columnCount; i++) {
            String label;
            try {
                label = md.getColumnLabel(i);
            } catch (SQLException e) {
                continue;
            }
            if (label == null || label.isEmpty()) continue;
            if (consumed != null && consumed.contains(label.toUpperCase())) continue;
            String property = findMappableProperty(config, type, label);
            if (property == null) continue;
            Object raw = rowValues.get(label);
            if (raw == null && !config.isCallSettersOnNulls()) continue;
            Class<?> propertyType = resolvePropertyType(type, property);
            Object value = convert(config, raw, propertyType, null);
            try {
                new MetaObject(instance).setValue(property, value);
            } catch (Exception e) {
                throw new PersistenceException("自动映射属性失败: " + type.getName() + "." + property, e);
            }
        }
    }

    private static String findMappableProperty(Configuration config, Class<?> type, String label) {
        if (hasProperty(type, label)) return label;
        String camel = config.columnToProperty(label);
        if (!camel.equals(label) && hasProperty(type, camel)) return camel;
        // 大小写不敏感匹配（H2 返回大写列名）
        String lower = label.toLowerCase();
        if (hasProperty(type, lower)) return lower;
        String camelLower = config.columnToProperty(lower);
        if (!camelLower.equals(lower) && hasProperty(type, camelLower)) return camelLower;
        return null;
    }

    private static boolean hasProperty(Class<?> type, String name) {
        if (MetaObject.findSetter(type, name) != null) return true;
        java.lang.reflect.Field f = MetaObject.findField(type, name);
        return f != null && !java.lang.reflect.Modifier.isStatic(f.getModifiers());
    }

    private static Class<?> resolvePropertyType(Class<?> type, String property) {
        try {
            java.lang.reflect.Method setter = MetaObject.findSetter(type, property);
            if (setter != null) return setter.getParameterTypes()[0];
            java.lang.reflect.Field f = MetaObject.findField(type, property);
            if (f != null) return f.getType();
        } catch (Exception e) {
            throw new PersistenceException("解析属性类型失败: " + type.getName() + "." + property, e);
        }
        return Object.class;
    }

    private static Object columnValue(String column, ResultSet rs, Map<String, Object> rowValues) throws SQLException {
        if (column == null) return null;
        if (rowValues.containsKey(column)) return rowValues.get(column);
        for (Map.Entry<String, Object> e : rowValues.entrySet()) {
            if (e.getKey().equalsIgnoreCase(column)) return e.getValue();
        }
        try {
            return rs.getObject(column);
        } catch (SQLException e) {
            log.warn("读取结果列失败: {}", column, e);
            throw e;
        }
    }

    private static void safeSet(Object instance, String property, Object value) {
        try {
            new MetaObject(instance).setValue(property, value);
        } catch (Exception e) {
            throw new PersistenceException("结果映射写入属性失败: "
                    + (instance == null ? "null" : instance.getClass().getName()) + "." + property, e);
        }
    }

    private static String resolveStatementId(Configuration config, MappedStatement ms, String ref) {
        if (config.hasStatement(ref)) return ref;
        int dot = ms.getId().lastIndexOf('.');
        if (dot > 0) {
            String candidate = ms.getId().substring(0, dot + 1) + ref;
            if (config.hasStatement(candidate)) return candidate;
        }
        return ref;
    }

    public static Object convert(Configuration config, Object raw, Class<?> targetType, TypeHandler<?> handler) {
        if (raw == null) return null;
        TypeHandlerRegistry registry = config.getTypeHandlerRegistry();
        if (targetType == null || targetType == Object.class) return raw;
        if (targetType.isInstance(raw)) return raw;
        Object converted = registry.read(raw, targetType);
        if (converted != null && !targetType.isInstance(converted)) {
            // 兜底：通过目标类型 handler 读取（例如 LocalDateTime 从 Timestamp）
            if (raw instanceof java.sql.Timestamp && targetType == LocalDateTime.class) {
                return ((java.sql.Timestamp) raw).toLocalDateTime();
            }
            if (raw instanceof java.sql.Date && targetType == LocalDate.class) {
                return ((java.sql.Date) raw).toLocalDate();
            }
            if (raw instanceof java.sql.Time && targetType == LocalTime.class) {
                return ((java.sql.Time) raw).toLocalTime();
            }
        }
        return converted;
    }

    public static boolean isSimpleType(Class<?> type) {
        if (type == null) return false;
        if (type.isPrimitive() || type.isEnum()) return true;
        return type == String.class || type == Integer.class || type == Long.class || type == Short.class
                || type == Byte.class || type == Double.class || type == Float.class || type == Boolean.class
                || type == Character.class || type == BigDecimal.class || type == BigInteger.class
                || type == Date.class || type == java.sql.Date.class || type == java.sql.Time.class
                || type == java.sql.Timestamp.class || type == LocalDateTime.class || type == LocalDate.class
                || type == LocalTime.class || type == byte[].class || type == Number.class
                || CharSequence.class.isAssignableFrom(type);
    }

    private static Object instantiate(Class<?> type) {
        if (type == null) return null;
        try {
            Constructor<?> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Exception e) {
            throw new PersistenceException("无法实例化结果类型: " + type.getName(), e);
        }
    }
}
