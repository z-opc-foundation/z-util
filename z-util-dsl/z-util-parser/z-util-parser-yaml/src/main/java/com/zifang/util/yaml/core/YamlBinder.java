package com.zifang.util.yaml.core;

import com.zifang.util.yaml.exception.YamlParseException;
import com.zifang.util.yaml.model.YamlArray;
import com.zifang.util.yaml.model.YamlMap;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collection;
import java.util.Map;

/**
 * YAML 模型到 JavaBean 的反射绑定
 * <p>
 * 按字段名对位（含父类字段），值类型做窄转换（数值/布尔/字符串/枚举），
 * 嵌套结构递归：Map→子 Bean、集合保持集合、YamlMap/YamlArray 因实现了
 * Map/List 接口可直接赋给相应类型字段。
 */
public final class YamlBinder {

    private YamlBinder() {
    }

    /**
     * 把解析出的节点绑定为目标类型
     *
     * @param node  解析节点（YamlMap/YamlArray/标量）
     * @param clazz 目标类型
     * @param <T>   目标泛型
     * @return T类型返回值
     */
    @SuppressWarnings("unchecked")
    public static <T> T bind(Object node, Class<T> clazz) {
        if (node == null) {
            return null;
        }
        if (clazz == Object.class) {
            return (T) node;
        }
        if (clazz.isInstance(node)) {
            return clazz.cast(node);
        }
        if (node instanceof Map) {
            if (Map.class.isAssignableFrom(clazz)) {
                return (T) node;
            }
            return bindBean((Map<?, ?>) node, clazz);
        }
        if (node instanceof Collection && Collection.class.isAssignableFrom(clazz)) {
            return (T) node;
        }
        // 标量 → 目标类型
        Object converted = convert(node, clazz);
        return clazz.cast(converted);
    }

    private static <T> T bindBean(Map<?, ?> map, Class<T> clazz) {
        T bean;
        try {
            bean = clazz.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new YamlParseException("目标类型缺少无参构造器: " + clazz.getName());
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Field field = findField(clazz, entry.getKey().toString());
            if (field == null) {
                // snakeyaml 口径：未知属性跳过
                continue;
            }
            Object value = coerce(entry.getValue(), field.getType(), field.getGenericType());
            field.setAccessible(true);
            try {
                field.set(bean, value);
            } catch (ReflectiveOperationException | IllegalArgumentException e) {
                throw new YamlParseException("字段赋值失败: " + clazz.getName() + "#" + field.getName()
                        + " <- " + (value == null ? "null" : value.getClass().getName()), e);
            }
        }
        return bean;
    }

    private static Field findField(Class<?> clazz, String name) {
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // 继续向父类找
            }
        }
        return null;
    }

    /** 把解析值转成字段可赋的形态（转换值类型 / 递归绑定嵌套 Bean） */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object coerce(Object value, Class<?> target, java.lang.reflect.Type generic) {
        if (value == null) {
            return null;
        }
        if (target == Object.class) {
            return value;
        }
        if (value instanceof Map) {
            if (Map.class.isAssignableFrom(target)) {
                return value;
            }
            return bindBean((Map<?, ?>) value, target);
        }
        if (value instanceof Collection) {
            if (Collection.class.isAssignableFrom(target)) {
                return value;
            }
            return value;
        }
        if (target.isInstance(value) && target != Object.class) {
            return value;
        }
        Object converted = convert(value, target);
        if (converted == null) {
            throw new YamlParseException("无法把 " + value.getClass().getName() + " 转换为 " + target.getName());
        }
        return converted;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object convert(Object value, Class<?> target) {
        if (target == String.class) {
            return String.valueOf(value);
        }
        if (value instanceof Number) {
            Number n = (Number) value;
            if (target == Integer.class || target == int.class) {
                return n.intValue();
            }
            if (target == Long.class || target == long.class) {
                return n.longValue();
            }
            if (target == Double.class || target == double.class) {
                return n.doubleValue();
            }
            if (target == Float.class || target == float.class) {
                return n.floatValue();
            }
            if (target == Short.class || target == short.class) {
                return n.shortValue();
            }
            if (target == Byte.class || target == byte.class) {
                return n.byteValue();
            }
            if (target == BigDecimal.class) {
                return new BigDecimal(n.toString());
            }
            if (target == BigInteger.class) {
                return new BigInteger(n.toString());
            }
        }
        if (value instanceof Boolean && (target == Boolean.class || target == boolean.class)) {
            return value;
        }
        if (value instanceof String) {
            String s = (String) value;
            if (target == Integer.class || target == int.class) {
                return Integer.valueOf(s);
            }
            if (target == Long.class || target == long.class) {
                return Long.valueOf(s);
            }
            if (target == Double.class || target == double.class) {
                return Double.valueOf(s);
            }
            if (target == Float.class || target == float.class) {
                return Float.valueOf(s);
            }
            if (target == Short.class || target == short.class) {
                return Short.valueOf(s);
            }
            if (target == Byte.class || target == byte.class) {
                return Byte.valueOf(s);
            }
            if (target == Boolean.class || target == boolean.class) {
                return Boolean.valueOf(s);
            }
            if (target == BigDecimal.class) {
                return new BigDecimal(s);
            }
            if (target == BigInteger.class) {
                return new BigInteger(s);
            }
            if (target.isEnum()) {
                return Enum.valueOf((Class<? extends Enum>) target, s);
            }
        }
        if (target == Character.class || target == char.class) {
            String s = value.toString();
            return s.length() == 1 ? s.charAt(0) : null;
        }
        return target.isInstance(value) ? value : null;
    }
}
