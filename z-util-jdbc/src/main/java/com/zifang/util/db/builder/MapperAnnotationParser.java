package com.zifang.util.db.builder;

import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.MappedStatement;
import com.zifang.util.db.mapping.ResultMap;
import com.zifang.util.db.mapping.ResultMapping;
import com.zifang.util.db.mapping.SelectKey;
import com.zifang.util.db.mapping.SqlCommandType;
import com.zifang.util.db.mapping.SqlSource;
import com.zifang.util.db.type.TypeHandler;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Iterator;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.stream.Stream;

/**
 * Mapper 接口注解解析：同时识别自有注解（com.zifang.util.db.define.*）与
 * MyBatis 原生注解（org.apache.ibatis.annotations.*，按类名反射读取，无硬依赖）。
 */
public class MapperAnnotationParser {

    private static final String DEFINE_PREFIX = "com.zifang.util.db.define.";
    private static final String MYBATIS_PREFIX = "org.apache.ibatis.annotations.";

    private final Configuration configuration;
    private final Class<?> mapperInterface;

    public MapperAnnotationParser(Configuration configuration, Class<?> mapperInterface) {
        this.configuration = configuration;
        this.mapperInterface = mapperInterface;
    }

    public void parse() {
        for (Method method : mapperInterface.getMethods()) {
            if (method.getDeclaringClass() == Object.class) continue;
            if (method.isDefault() || method.isBridge() || method.isSynthetic()) continue;
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers())) continue;
            String statementId = mapperInterface.getName() + "." + method.getName();
            if (configuration.hasStatement(statementId)) continue;
            Annotation[] anns = method.getAnnotations();
            SqlCommandType commandType = resolveCommandType(anns);
            if (commandType == null) continue;
            String sql = resolveSql(anns, commandType);
            if (sql == null) continue;

            MappedStatement ms = new MappedStatement();
            ms.setId(statementId);
            ms.setCommandType(commandType);
            ms.setSqlSource(XMLMapperParser.parseScriptSql(sql));

            Class<?> resultType = commandType == SqlCommandType.SELECT ? resolveResultType(method) : null;
            if (resultType != null) ms.setResultType(resultType);

            applyOptions(method, anns, ms);
            applyResults(method, anns, ms, resultType);
            applySelectKey(anns, ms);

            // 语句可能在结果映射构建期间被注册（不应覆盖），仅在不存在时登记
            if (!configuration.hasStatement(statementId)) {
                configuration.addMappedStatement(ms);
            }
        }
    }

    private SqlCommandType resolveCommandType(Annotation[] anns) {
        for (Annotation a : anns) {
            String type = a.annotationType().getName();
            if (type.equals(DEFINE_PREFIX + "Select") || type.equals(MYBATIS_PREFIX + "Select")
                    || type.equals(MYBATIS_PREFIX + "SelectProvider")) return SqlCommandType.SELECT;
            if (type.equals(DEFINE_PREFIX + "Insert") || type.equals(MYBATIS_PREFIX + "Insert")
                    || type.equals(MYBATIS_PREFIX + "InsertProvider")) return SqlCommandType.INSERT;
            if (type.equals(DEFINE_PREFIX + "Update") || type.equals(MYBATIS_PREFIX + "Update")
                    || type.equals(MYBATIS_PREFIX + "UpdateProvider")) return SqlCommandType.UPDATE;
            if (type.equals(DEFINE_PREFIX + "Delete") || type.equals(MYBATIS_PREFIX + "Delete")
                    || type.equals(MYBATIS_PREFIX + "DeleteProvider")) return SqlCommandType.DELETE;
        }
        return null;
    }

    private String resolveSql(Annotation[] anns, SqlCommandType commandType) {
        String simple = commandType.name().charAt(0) + commandType.name().substring(1).toLowerCase();
        for (Annotation a : anns) {
            String type = a.annotationType().getName();
            if (type.equals(DEFINE_PREFIX + simple) || type.equals(MYBATIS_PREFIX + simple)) {
                Object v = invoke(a, "value");
                if (v instanceof String) return (String) v;
                if (v instanceof String[]) {
                    return String.join(" ", (String[]) v);
                }
            }
        }
        // Provider 注解：执行 provider 方法得到 SQL（支持无参/单参）
        String providerName = MYBATIS_PREFIX + simple + "Provider";
        for (Annotation a : anns) {
            if (a.annotationType().getName().equals(providerName)) {
                Object typeObj = invoke(a, "type");
                Object methodObj = invoke(a, "method");
                if (typeObj instanceof Class) {
                    String methodName = methodObj == null ? "provide" : String.valueOf(methodObj);
                    if (methodName.isEmpty()) methodName = "provide";
                    return invokeProvider((Class<?>) typeObj, methodName);
                }
            }
        }
        return null;
    }

    private String invokeProvider(Class<?> providerType, String methodName) {
        try {
            Object provider = providerType.getDeclaredConstructor().newInstance();
            for (Method m : providerType.getMethods()) {
                if (!m.getName().equals(methodName)) continue;
                if (m.getParameterCount() == 0) {
                    Object v = m.invoke(provider);
                    if (v != null) return String.valueOf(v);
                }
            }
            throw new IllegalStateException("Provider 方法未返回 SQL: " + providerType.getName() + "." + methodName);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new IllegalStateException("调用 Mapper Provider 失败: " + providerType.getName()
                    + "." + methodName, cause);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("调用 Mapper Provider 失败: " + providerType.getName()
                    + "." + methodName, e);
        }
    }

    private void applyOptions(Method method, Annotation[] anns, MappedStatement ms) {
        Annotation options = find(anns, DEFINE_PREFIX + "Options", MYBATIS_PREFIX + "Options");
        boolean useGeneratedKeys = false;
        String keyProperty = null;
        String keyColumn = null;
        int timeout = -1;
        if (options != null) {
            Object ugk = invoke(options, "useGeneratedKeys");
            if (ugk instanceof Boolean) useGeneratedKeys = (Boolean) ugk;
            Object kp = invoke(options, "keyProperty");
            if (kp instanceof String && !((String) kp).isEmpty()) keyProperty = (String) kp;
            Object kc = invoke(options, "keyColumn");
            if (kc instanceof String && !((String) kc).isEmpty()) keyColumn = (String) kc;
            Object t = invoke(options, "timeout");
            if (t instanceof Integer) timeout = (Integer) t;
        }
        Annotation insert = find(anns, DEFINE_PREFIX + "Insert");
        if (insert != null) {
            Object rgk = invoke(insert, "returnGeneratedKeys");
            if (rgk instanceof Boolean && (Boolean) rgk) useGeneratedKeys = true;
        }
        if (useGeneratedKeys) {
            ms.setUseGeneratedKeys(true);
            if (keyProperty == null) keyProperty = "id";
        }
        if (keyProperty != null) ms.setKeyProperty(keyProperty);
        if (keyColumn != null) ms.setKeyColumn(keyColumn);
        if (timeout > 0) ms.setTimeout(timeout);
    }

    private void applyResults(Method method, Annotation[] anns, MappedStatement ms, Class<?> resultType) {
        Annotation results = find(anns, DEFINE_PREFIX + "Results", MYBATIS_PREFIX + "Results");
        if (results == null) {
            applyResultMapRef(anns, ms);
            return;
        }
        Object valueObj = invoke(results, "value");
        if (!(valueObj instanceof Annotation[])) return;
        Annotation[] resultAnns = (Annotation[]) valueObj;
        Class<?> mappingType = resultType != null ? resultType : Map.class;
        String id = null;
        Object idObj = invoke(results, "id");
        if (idObj instanceof String && !((String) idObj).isEmpty()) {
            id = mapperInterface.getName() + "." + idObj;
        } else {
            id = ms.getId() + "-Inline";
        }
        ResultMap resultMap = new ResultMap(id, mappingType);
        for (Annotation ra : resultAnns) {
            String property = str(invoke(ra, "property"));
            String column = str(invoke(ra, "column"));
            Object isId = invoke(ra, "id");
            ResultMapping mapping = new ResultMapping();
            mapping.setProperty(property);
            mapping.setColumn(column);
            mapping.setId(isId instanceof Boolean && (Boolean) isId);
            Object javaType = invoke(ra, "javaType");
            if (javaType instanceof Class && javaType != void.class && javaType != Void.class) {
                mapping.setJavaType((Class<?>) javaType);
            }
            Object th = invoke(ra, "typeHandler");
            if (th instanceof Class && TypeHandler.class.isAssignableFrom((Class<?>) th)) {
                try {
                    mapping.setTypeHandler((TypeHandler<?>) ((Class<?>) th).getDeclaredConstructor().newInstance());
                } catch (Exception ignored) {
                    // ignore
                }
            }
            Object one = invoke(ra, "one");
            Object many = invoke(ra, "many");
            if (one != null && one instanceof Annotation) {
                String select = str(invoke((Annotation) one, "select"));
                if (select != null && !select.isEmpty()) mapping.setNestedSelect(select);
            }
            if (many != null && many instanceof Annotation) {
                String select = str(invoke((Annotation) many, "select"));
                if (select != null && !select.isEmpty()) {
                    mapping.setNestedSelect(select);
                    mapping.setMany(true);
                }
            }
            resultMap.addMapping(mapping);
        }
        configuration.addResultMap(resultMap);
        ms.setResultMapId(id);
    }

    private void applyResultMapRef(Annotation[] anns, MappedStatement ms) {
        Annotation ref = find(anns, MYBATIS_PREFIX + "ResultMap", DEFINE_PREFIX + "ResultMap");
        if (ref == null) return;
        Object v = invoke(ref, "value");
        String id = null;
        if (v instanceof String) id = (String) v;
        else if (v instanceof String[] && ((String[]) v).length > 0) id = ((String[]) v)[0];
        if (id == null || id.isEmpty()) return;
        if (configuration.getResultMap(id) != null) {
            ms.setResultMapId(id);
            return;
        }
        if (id.contains(".")) {
            ms.setResultMapId(id);
            return;
        }
        // XML 可能尚未解析，按 mapper 接口命名空间延迟定位
        ms.setResultMapId(mapperInterface.getName() + "." + id);
    }

    private void applySelectKey(Annotation[] anns, MappedStatement ms) {
        Annotation sk = find(anns, DEFINE_PREFIX + "SelectKey", MYBATIS_PREFIX + "SelectKey");
        if (sk == null) return;
        Object statement = invoke(sk, "statement");
        String sql = null;
        if (statement instanceof String) sql = (String) statement;
        else if (statement instanceof String[]) sql = String.join(" ", (String[]) statement);
        if (sql == null) return;
        String keyProperty = str(invoke(sk, "keyProperty"));
        String keyColumn = str(invoke(sk, "keyColumn"));
        Object before = invoke(sk, "before");
        Object resultType = invoke(sk, "resultType");
        Class<?> rt = resultType instanceof Class && resultType != void.class ? (Class<?>) resultType : null;
        SqlSource sqlSource = XMLMapperParser.parseScriptSql(sql);
        ms.setSelectKey(new SelectKey(sqlSource, keyProperty, keyColumn,
                before instanceof Boolean && (Boolean) before, rt));
    }

    private static Class<?> resolveResultType(Method method) {
        Type type = method.getGenericReturnType();
        Class<?> raw = method.getReturnType();
        if (raw == void.class || raw == Void.class) return null;
        if (raw == Optional.class) {
            Type inner = firstTypeArg(type);
            return toClass(inner, Map.class);
        }
        if (raw == OptionalInt.class) return Integer.class;
        if (raw == OptionalLong.class) return Long.class;
        if (raw == OptionalDouble.class) return Double.class;
        if (Collection.class.isAssignableFrom(raw) || Iterable.class.isAssignableFrom(raw)
                || Iterator.class.isAssignableFrom(raw) || Stream.class.isAssignableFrom(raw)) {
            Type inner = firstTypeArg(type);
            return toClass(inner, Map.class);
        }
        if (raw.isArray()) return raw.getComponentType();
        if (Map.class.isAssignableFrom(raw)) {
            if (find(method.getAnnotations(), MYBATIS_PREFIX + "MapKey", DEFINE_PREFIX + "MapKey") != null) {
                return toClass(secondTypeArg(type), Map.class);
            }
            return raw;
        }
        if (raw == Object.class) return Map.class;
        return raw;
    }

    private static Type firstTypeArg(Type type) {
        if (type instanceof ParameterizedType) {
            Type[] args = ((ParameterizedType) type).getActualTypeArguments();
            if (args.length > 0) return args[0];
        }
        return null;
    }

    private static Type secondTypeArg(Type type) {
        if (type instanceof ParameterizedType) {
            Type[] args = ((ParameterizedType) type).getActualTypeArguments();
            if (args.length > 1) return args[1];
        }
        return null;
    }

    private static Class<?> toClass(Type type, Class<?> fallback) {
        if (type instanceof Class) return (Class<?>) type;
        if (type instanceof ParameterizedType) {
            return (Class<?>) ((ParameterizedType) type).getRawType();
        }
        if (type instanceof WildcardType) {
            Type[] upper = ((WildcardType) type).getUpperBounds();
            if (upper.length > 0 && upper[0] instanceof Class) return (Class<?>) upper[0];
        }
        return fallback;
    }

    private static Annotation find(Annotation[] anns, String... fqns) {
        for (Annotation a : anns) {
            for (String fqn : fqns) {
                if (a.annotationType().getName().equals(fqn)) return a;
            }
        }
        return null;
    }

    private static Object invoke(Annotation annotation, String member) {
        if (annotation == null) return null;
        try {
            Method m = annotation.annotationType().getMethod(member);
            m.setAccessible(true);
            return m.invoke(annotation);
        } catch (Exception e) {
            return null;
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
