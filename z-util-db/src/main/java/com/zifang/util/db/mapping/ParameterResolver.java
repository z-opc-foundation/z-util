package com.zifang.util.db.mapping;

import com.zifang.util.db.scripting.ExpressionEvaluator;
import com.zifang.util.db.support.MetaObject;

import java.util.Map;

/**
 * 参数解析：把 {@code #{property}} 解析为实际值。
 * 查找顺序：动态变量（foreach item / bind）→ 单值参数包装 → Map/POJO 属性 → 表达式兜底。
 */
public final class ParameterResolver {

    private ParameterResolver() {
    }

    public static Object resolve(String property, Object parameterObject, Map<String, Object> variables) {
        if (property == null || property.isEmpty()) return parameterObject;
        String root = rootName(property);
        if (variables != null && variables.containsKey(root)) {
            return new MetaObject(variables).getValue(property);
        }
        if (parameterObject == null) return null;
        if (parameterObject instanceof SimpleParameter) {
            SimpleParameter sp = (SimpleParameter) parameterObject;
            for (String n : sp.names) {
                if (n.equals(property) || n.equals(root)) return sp.value;
            }
            // 单值简单参数：任意占位符都取唯一参数值（MyBatis 单参数语义）
            return sp.value;
        }
        if (parameterObject instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) parameterObject;
            if (map.containsKey(root) || map.containsKey(property)) {
                return new MetaObject(map).getValue(property);
            }
            Object value = new MetaObject(map).getValue(property);
            if (value != null) return value;
        } else {
            Object value = new MetaObject(parameterObject).getValue(property);
            if (value != null) return value;
            // 支持直接以 _parameter 访问整个参数对象
            if ("_parameter".equals(property)) return parameterObject;
        }
        try {
            return ExpressionEvaluator.evalObject(property, parameterObject, variables);
        } catch (Exception e) {
            throw new IllegalArgumentException("解析参数表达式失败: " + property, e);
        }
    }

    private static String rootName(String property) {
        int cut = property.length();
        int dot = property.indexOf('.');
        int br = property.indexOf('[');
        if (dot >= 0) cut = Math.min(cut, dot);
        if (br >= 0) cut = Math.min(cut, br);
        return property.substring(0, cut);
    }

    /** 单值简单参数包装（保留原始参数名以便 #{anyName} 可引用）。 */
    public static class SimpleParameter {
        final Object value;
        final String[] names;

        public SimpleParameter(Object value, String... names) {
            this.value = value;
            this.names = names == null ? new String[0] : names;
        }

        public Object getValue() { return value; }

        public String[] getNames() { return names; }
    }

    /** 兼容旧占位：单值参数 Map 标记键。 */
    public static final class SingleValueParameter {
        public static final String KEY = "__simple_parameter__";
    }
}
