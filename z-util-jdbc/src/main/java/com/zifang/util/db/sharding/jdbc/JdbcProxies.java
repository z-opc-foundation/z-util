package com.zifang.util.db.sharding.jdbc;

import com.zifang.util.db.sharding.merge.QueryResult;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Types;
import java.util.Map;

/**
 * 基于 {@link QueryResult} 的动态代理 {@link ResultSet} / {@link ResultSetMetaData}，
 * 只实现常用读取方法，其余方法返回类型默认值。
 */
final class JdbcProxies {

    private JdbcProxies() {
    }

    static ResultSet resultSet(final QueryResult result) {
        final int[] cursor = {-1};
        final boolean[] closed = {false};
        final boolean[] wasNull = {false};
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String name = method.getName();
                if (name.equals("next")) {
                    if (cursor[0] + 1 < result.rowCount()) {
                        cursor[0]++;
                        return true;
                    }
                    cursor[0] = result.rowCount();
                    return false;
                }
                if (name.equals("close")) {
                    closed[0] = true;
                    return null;
                }
                if (name.equals("isClosed")) {
                    return closed[0];
                }
                if (name.equals("wasNull")) {
                    return wasNull[0];
                }
                if (name.equals("getRow")) {
                    return cursor[0] + 1;
                }
                if (name.equals("findColumn")) {
                    return result.indexOf(String.valueOf(args[0])) + 1;
                }
                if (name.equals("getMetaData")) {
                    return metaData(result);
                }
                if (name.equals("isBeforeFirst")) {
                    return cursor[0] < 0 && result.rowCount() > 0;
                }
                if (name.equals("isAfterLast")) {
                    return cursor[0] >= result.rowCount() && result.rowCount() > 0;
                }
                if (name.equals("isFirst")) {
                    return cursor[0] == 0 && result.rowCount() > 0;
                }
                if (name.equals("isLast")) {
                    return cursor[0] == result.rowCount() - 1 && result.rowCount() > 0;
                }
                if (name.equals("beforeFirst")) {
                    cursor[0] = -1;
                    return null;
                }
                if (name.equals("afterLast")) {
                    cursor[0] = result.rowCount();
                    return null;
                }
                if (name.equals("first") || name.equals("last")) {
                    if (result.rowCount() == 0) {
                        return false;
                    }
                    cursor[0] = name.equals("first") ? 0 : result.rowCount() - 1;
                    return true;
                }
                if (name.equals("previous")) {
                    if (cursor[0] - 1 >= 0) {
                        cursor[0]--;
                        return true;
                    }
                    cursor[0] = -1;
                    return false;
                }
                if (name.equals("getStatement")) {
                    return null;
                }
                if (name.equals("getType") || name.equals("getConcurrency")) {
                    return ResultSet.TYPE_FORWARD_ONLY;
                }
                if (name.startsWith("get") && args != null && args.length >= 1
                        && (args[0] instanceof Integer || args[0] instanceof String)) {
                    Object value = currentValue(result, cursor[0], args[0]);
                    wasNull[0] = value == null;
                    return convert(method.getReturnType(), value);
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class}, handler);
    }

    private static ResultSetMetaData metaData(final QueryResult result) {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                String name = method.getName();
                if (name.equals("getColumnCount")) {
                    return result.getColumns().size();
                }
                if (name.equals("getColumnLabel") || name.equals("getColumnName")) {
                    int idx = ((Integer) args[0]) - 1;
                    return idx >= 0 && idx < result.getColumns().size() ? result.getColumns().get(idx) : "";
                }
                if (name.equals("getColumnType")) {
                    return Types.OTHER;
                }
                if (name.equals("getColumnTypeName")) {
                    return "OTHER";
                }
                if (name.equals("getColumnClassName")) {
                    return Object.class.getName();
                }
                if (name.equals("getColumnDisplaySize")) {
                    return 0;
                }
                if (name.equals("isNullable")) {
                    return ResultSetMetaData.columnNullable;
                }
                if (name.equals("isAutoIncrement") || name.equals("isReadOnly") || name.equals("isWritable")) {
                    return false;
                }
                if (name.equals("getPrecision") || name.equals("getScale")) {
                    return 0;
                }
                if (name.equals("getTableName") || name.equals("getSchemaName") || name.equals("getCatalogName")) {
                    return "";
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (ResultSetMetaData) Proxy.newProxyInstance(ResultSetMetaData.class.getClassLoader(),
                new Class<?>[]{ResultSetMetaData.class}, handler);
    }

    private static Object currentValue(QueryResult result, int cursor, Object key) {
        if (cursor < 0 || cursor >= result.rowCount()) {
            throw new IllegalStateException("ResultSet 游标未定位到有效行");
        }
        int idx;
        if (key instanceof Integer) {
            idx = ((Integer) key) - 1;
        } else {
            idx = result.indexOf(String.valueOf(key));
        }
        if (idx < 0 || idx >= result.getColumns().size()) {
            throw new IllegalArgumentException("结果集中找不到列: " + key);
        }
        return result.getRows().get(cursor).get(idx);
    }

    private static Object convert(Class<?> target, Object value) {
        if (value == null) {
            if (target == boolean.class) {
                return false;
            }
            if (target == int.class) {
                return 0;
            }
            if (target == long.class) {
                return 0L;
            }
            if (target == double.class) {
                return 0d;
            }
            if (target == float.class) {
                return 0f;
            }
            if (target == short.class) {
                return (short) 0;
            }
            if (target == byte.class) {
                return (byte) 0;
            }
            return null;
        }
        if (target == Object.class || target.isInstance(value)) {
            return value;
        }
        if (target == String.class) {
            return value.toString();
        }
        if (target == int.class || target == Integer.class) {
            return value instanceof Number ? ((Number) value).intValue() : Integer.parseInt(value.toString());
        }
        if (target == long.class || target == Long.class) {
            return value instanceof Number ? ((Number) value).longValue() : Long.parseLong(value.toString());
        }
        if (target == double.class || target == Double.class) {
            return value instanceof Number ? ((Number) value).doubleValue() : Double.parseDouble(value.toString());
        }
        if (target == float.class || target == Float.class) {
            return value instanceof Number ? ((Number) value).floatValue() : Float.parseFloat(value.toString());
        }
        if (target == short.class || target == Short.class) {
            return value instanceof Number ? ((Number) value).shortValue() : Short.parseShort(value.toString());
        }
        if (target == boolean.class || target == Boolean.class) {
            return value instanceof Boolean ? value : Boolean.parseBoolean(value.toString());
        }
        if (target == BigDecimal.class) {
            return value instanceof BigDecimal ? value : new BigDecimal(value.toString());
        }
        return value;
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == double.class) {
            return 0d;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == char.class) {
            return (char) 0;
        }
        return null;
    }
}
