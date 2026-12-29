package com.zifang.util.db.session;

import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.MappedStatement;
import com.zifang.util.db.mapping.ParameterResolver;
import com.zifang.util.db.mapping.SqlCommandType;

import java.lang.annotation.Annotation;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Mapper 接口动态代理（对标 MyBatis MapperProxy）。
 */
public class MapperProxy implements InvocationHandler {

    private static final String MYBATIS_PARAM = "org.apache.ibatis.annotations.Param";
    private static final String MYBATIS_MAP_KEY = "org.apache.ibatis.annotations.MapKey";
    private static final String DEFINE_MAP_KEY = "com.zifang.util.db.define.MapKey";

    private final SqlSession sqlSession;
    private final Class<?> mapperInterface;
    private final Configuration configuration;

    public MapperProxy(SqlSession sqlSession, Class<?> mapperInterface) {
        this.sqlSession = sqlSession;
        this.mapperInterface = mapperInterface;
        this.configuration = sqlSession.getConfiguration();
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return handleObjectMethod(proxy, method, args);
        }
        if (method.isDefault()) {
            return InvocationHandler.invokeDefault(proxy, method, args);
        }
        RowBounds rowBounds = null;
        List<Object> actualArgs = new ArrayList<>();
        int paramIndex = 0;
        Annotation[][] paramAnnotations = method.getParameterAnnotations();
        java.lang.reflect.Parameter[] parameters = method.getParameters();
        int[] indexMap = new int[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            if (args != null && i < args.length && args[i] instanceof RowBounds) {
                rowBounds = (RowBounds) args[i];
                indexMap[i] = -1;
                continue;
            }
            indexMap[i] = paramIndex++;
            actualArgs.add(args == null || i >= args.length ? null : args[i]);
        }
        String statementId = mapperInterface.getName() + "." + method.getName();
        MappedStatement ms = configuration.getMappedStatement(statementId);

        Object parameter = resolveParameter(method, parameters, paramAnnotations, indexMap, actualArgs);
        String mapKey = annotationString(method.getAnnotations(), MYBATIS_MAP_KEY);
        if (mapKey == null) {
            mapKey = annotationString(method.getAnnotations(), DEFINE_MAP_KEY);
        }
        SqlCommandType commandType = ms.getCommandType();
        Class<?> returnType = method.getReturnType();

        if (commandType == SqlCommandType.SELECT) {
            return executeSelect(statementId, parameter, rowBounds, ms, returnType, method, mapKey);
        }
        int rows = sqlSession.update(statementId, parameter);
        return adaptUpdateResult(returnType, rows);
    }

    private Object executeSelect(String statementId, Object parameter, RowBounds rowBounds, MappedStatement ms,
                                 Class<?> returnType, Method method, String mapKey) {
        if (returnType == Optional.class) {
            Object one = sqlSession.selectOne(statementId, parameter);
            return Optional.ofNullable(one);
        }
        if (returnType.isArray()) {
            List<Object> list = sqlSession.selectList(statementId, parameter,
                    rowBounds == null ? RowBounds.DEFAULT : rowBounds);
            Class<?> component = returnType.getComponentType();
            Object arr = Array.newInstance(component, list.size());
            for (int i = 0; i < list.size(); i++) Array.set(arr, i, list.get(i));
            return arr;
        }
        if (Collection.class.isAssignableFrom(returnType)) {
            List<Object> list = sqlSession.selectList(statementId, parameter,
                    rowBounds == null ? RowBounds.DEFAULT : rowBounds);
            if (Set.class.isAssignableFrom(returnType)) return new LinkedHashSet<>(list);
            if (returnType.isInterface() || returnType.isAssignableFrom(ArrayList.class)) {
                return new ArrayList<>(list);
            }
            throw new PersistenceException("不支持的集合返回类型: " + returnType.getName());
        }
        if (Map.class.isAssignableFrom(returnType)) {
            if (mapKey != null && !mapKey.isEmpty()) {
                return executeSelectMap(statementId, parameter, mapKey);
            }
            return sqlSession.selectOne(statementId, parameter);
        }
        List<Object> rows = sqlSession.selectList(statementId, parameter,
                rowBounds == null ? RowBounds.DEFAULT : rowBounds);
        if (rows.isEmpty()) return defaultReturnValue(returnType);
        if (rows.size() > 1) {
            throw new PersistenceException("期望单条结果，实际返回 " + rows.size() + " 条 [" + statementId + "]");
        }
        Object value = rows.get(0);
        if (value == null) return defaultReturnValue(returnType);
        return adaptScalarResult(returnType, value);
    }

    private Object adaptScalarResult(Class<?> returnType, Object value) {
        if (value instanceof Number) {
            Number n = (Number) value;
            if (returnType == int.class || returnType == Integer.class) return n.intValue();
            if (returnType == long.class || returnType == Long.class) return n.longValue();
            if (returnType == short.class || returnType == Short.class) return n.shortValue();
            if (returnType == byte.class || returnType == Byte.class) return n.byteValue();
            if (returnType == double.class || returnType == Double.class) return n.doubleValue();
            if (returnType == float.class || returnType == Float.class) return n.floatValue();
            if (returnType == boolean.class || returnType == Boolean.class) return n.intValue() != 0;
            if (returnType == String.class) return String.valueOf(value);
        }
        if (value instanceof Boolean && (returnType == boolean.class || returnType == Boolean.class)) return value;
        return value;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map executeSelectMap(String statementId, Object parameter, String mapKey) {
        MappedStatement ms = configuration.getMappedStatement(statementId);
        List<Object> rows = sqlSession.selectList(statementId, parameter);
        Map result = new LinkedHashMap<>();
        for (Object row : rows) {
            Object key;
            if (row instanceof Map) {
                Map<?, ?> rowMap = (Map<?, ?>) row;
                key = rowMap.get(mapKey);
                if (key == null && !rowMap.containsKey(mapKey)) {
                    for (Map.Entry<?, ?> e : rowMap.entrySet()) {
                        if (e.getKey() != null && String.valueOf(e.getKey()).equalsIgnoreCase(mapKey)) {
                            key = e.getValue();
                            break;
                        }
                    }
                }
            } else {
                key = new com.zifang.util.db.support.MetaObject(row).getValue(mapKey);
            }
            result.put(key, row);
        }
        return result;
    }

    private Object adaptUpdateResult(Class<?> returnType, int rows) {
        if (returnType == void.class || returnType == Void.class) return null;
        if (returnType == int.class || returnType == Integer.class) return rows;
        if (returnType == long.class || returnType == Long.class) return (long) rows;
        if (returnType == boolean.class || returnType == Boolean.class) return rows > 0;
        if (returnType == short.class || returnType == Short.class) return (short) rows;
        if (returnType == byte.class || returnType == Byte.class) return (byte) rows;
        return rows;
    }

    private Object defaultReturnValue(Class<?> returnType) {
        if (!returnType.isPrimitive()) return null;
        if (returnType == boolean.class) return false;
        if (returnType == long.class) return 0L;
        if (returnType == double.class) return 0d;
        if (returnType == float.class) return 0f;
        if (returnType == short.class) return (short) 0;
        if (returnType == byte.class) return (byte) 0;
        if (returnType == char.class) return (char) 0;
        return 0;
    }

    private Object resolveParameter(Method method, java.lang.reflect.Parameter[] parameters,
                                    Annotation[][] annotations, int[] indexMap, List<Object> actualArgs) {
        int count = actualArgs.size();
        if (count == 0) return null;
        boolean hasParamAnnotation = false;
        boolean hasMultiParamNames = false;
        for (Annotation[] anns : annotations) {
            if (methodParamName(anns) != null) hasParamAnnotation = true;
        }
        if (count == 1) {
            Object single = actualArgs.get(0);
            if (hasParamAnnotation) {
                String name = methodParamName(annotations[firstParamIndex(parameters, indexMap)]);
                Map<String, Object> map = new LinkedHashMap<>();
                map.put(name, single);
                map.put("param1", single);
                map.put("value", single);
                return map;
            }
            if (single == null || isSimpleParameter(single)) {
                String declared = declaredName(parameters, indexMap);
                return new ParameterResolver.SimpleParameter(single, declared, "value", "param1", "arg0");
            }
            return single;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        int p = 0;
        for (int i = 0; i < parameters.length; i++) {
            if (indexMap[i] < 0) continue;
            Object value = actualArgs.get(indexMap[i]);
            String name = methodParamName(annotations[i]);
            if (name == null) name = declaredFallback(parameters[i], p);
            map.put(name, value);
            map.put("param" + (p + 1), value);
            map.put("arg" + p, value);
            p++;
        }
        return map;
    }

    private static int firstParamIndex(java.lang.reflect.Parameter[] parameters, int[] indexMap) {
        for (int i = 0; i < indexMap.length; i++) if (indexMap[i] == 0) return i;
        return 0;
    }

    private static String declaredName(java.lang.reflect.Parameter[] parameters, int[] indexMap) {
        int idx = firstParamIndex(parameters, indexMap);
        return declaredFallback(parameters[idx], 0);
    }

    private static String declaredFallback(java.lang.reflect.Parameter parameter, int index) {
        String name = parameter.getName();
        if (name != null && !name.startsWith("arg")) return name;
        return "arg" + index;
    }

    private static String methodParamName(Annotation[] annotations) {
        for (Annotation a : annotations) {
            if (a.annotationType().getName().equals(MYBATIS_PARAM)
                    || a.annotationType().getName().equals("com.zifang.util.db.define.Param")) {
                try {
                    Object v = a.annotationType().getMethod("value").invoke(a);
                    if (v != null && !String.valueOf(v).isEmpty()) return String.valueOf(v);
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
        return null;
    }

    private static String annotationString(Annotation[] annotations, String fqn) {
        for (Annotation a : annotations) {
            if (a.annotationType().getName().equals(fqn)) {
                try {
                    Object v = a.annotationType().getMethod("value").invoke(a);
                    return v == null ? null : String.valueOf(v);
                } catch (Exception ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    public static boolean isSimpleParameter(Object value) {
        if (value == null) return true;
        Class<?> c = value.getClass();
        if (ResultSetMapper.isSimpleType(c)) return true;
        return c == Class.class;
    }

    private Object handleObjectMethod(Object proxy, Method method, Object[] args) throws Throwable {
        switch (method.getName()) {
            case "equals":
                return proxy == (args != null && args.length > 0 ? args[0] : null);
            case "hashCode":
                return System.identityHashCode(proxy);
            case "toString":
                return "MapperProxy[" + mapperInterface.getName() + "]";
            default:
                try {
                    return method.invoke(this, args);
                } catch (InvocationTargetException e) {
                    throw e.getTargetException();
                }
        }
    }
}
