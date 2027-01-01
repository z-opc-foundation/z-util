package com.zifang.util.yaml.core;

import com.zifang.util.yaml.model.YamlArray;
import com.zifang.util.yaml.model.YamlMap;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Map;

/**
 * 自研 YAML 序列化器
 * <p>
 * 把 Map/JavaBean/集合/标量写成块风格 YAML：嵌套映射走缩进、序列走 {@code -} 项
 * （序列项为映射时首键与 {@code -} 同行）、字符串按需加引号、空集合写 {@code {} []}。
 * JavaBean 取 getter 优先、public 字段兜底。
 */
public final class YamlEmitter {

    private YamlEmitter() {
    }

    /**
     * 序列化为块风格 YAML 文本
     *
     * @param root 待序列化对象
     * @return String类型返回值，root 为 null 时返回 "null\n"
     */
    public static String dump(Object root) {
        if (root == null) {
            return "null\n";
        }
        StringBuilder out = new StringBuilder();
        emitNode(root, 0, out, true);
        return out.toString();
    }

    /** inlineFirstLine=true 时第一行不再补缩进（"- " 前缀由调用方写入） */
    private static void emitNode(Object value, int indent, StringBuilder out, boolean inlineFirstLine) {
        String pad = " ".repeat(indent);
        if (value == null || isScalar(value)) {
            if (!inlineFirstLine) {
                out.append(pad);
            }
            out.append(YamlScalar.format(value)).append('\n');
            return;
        }
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            if (map.isEmpty()) {
                if (!inlineFirstLine) {
                    out.append(pad);
                }
                out.append("{}\n");
                return;
            }
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!inlineFirstLine || !first) {
                    out.append(pad);
                }
                out.append(YamlScalar.formatKey(entry.getKey() == null ? null : String.valueOf(entry.getKey()))).append(':');
                emitValue(entry.getValue(), indent, out, inlineFirstLine && first);
                first = false;
            }
            return;
        }
        if (value instanceof Collection) {
            Collection<?> collection = (Collection<?>) value;
            if (collection.isEmpty()) {
                if (!inlineFirstLine) {
                    out.append(pad);
                }
                out.append("[]\n");
                return;
            }
            boolean first = true;
            for (Object item : collection) {
                if (!inlineFirstLine || !first) {
                    out.append(pad);
                }
                out.append("- ");
                emitItem(item, indent + 2, out);
                first = false;
            }
            return;
        }
        // JavaBean
        emitNode(toMap(value), indent, out, inlineFirstLine);
    }

    /** key: 之后的值；inline 时值与 key 同行，否则换行 + 深一级缩进 */
    private static void emitValue(Object value, int indent, StringBuilder out, boolean inline) {
        if (value == null || isScalar(value)) {
            out.append(' ').append(YamlScalar.format(value)).append('\n');
            return;
        }
        if (value instanceof Map && ((Map<?, ?>) value).isEmpty()) {
            out.append(" {}\n");
            return;
        }
        if (value instanceof Collection && ((Collection<?>) value).isEmpty()) {
            out.append(" []\n");
            return;
        }
        out.append('\n');
        emitNode(value, indent + 2, out, false);
    }

    /** 序列项元素："- " 已写入；标量/空集合同行，映射/序列首行直接接内容，其余换行缩进 */
    private static void emitItem(Object item, int indent, StringBuilder out) {
        if (item == null || isScalar(item)) {
            out.append(' ').append(YamlScalar.format(item)).append('\n');
            return;
        }
        if (item instanceof Map) {
            if (((Map<?, ?>) item).isEmpty()) {
                out.append(" {}\n");
            } else {
                emitNode(item, indent, out, true);
            }
            return;
        }
        if (item instanceof Collection) {
            if (((Collection<?>) item).isEmpty()) {
                out.append(" []\n");
            } else {
                emitNode(item, indent, out, true);
            }
            return;
        }
        out.append('\n');
        emitNode(toMap(item), indent, out, false);
    }

    private static boolean isScalar(Object v) {
        return v instanceof String || v instanceof Number || v instanceof Boolean || v instanceof Character;
    }

    /**
     * JavaBean 转 Map：getter 优先（getX/isX），public 字段兜底
     */
    public static Map<String, Object> toMap(Object bean) {
        YamlMap map = new YamlMap();
        Class<?> clazz = bean.getClass();
        for (Method method : clazz.getMethods()) {
            if (method.getDeclaringClass() == Object.class || Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            String name = method.getName();
            int params = method.getParameterCount();
            if (params != 0) {
                continue;
            }
            String property;
            if (name.startsWith("get") && name.length() > 3) {
                property = Character.toLowerCase(name.charAt(3)) + name.substring(4);
            } else if (name.startsWith("is") && name.length() > 2
                    && method.getReturnType() == boolean.class) {
                property = Character.toLowerCase(name.charAt(2)) + name.substring(3);
            } else {
                continue;
            }
            try {
                map.put(property, method.invoke(bean));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("读取属性失败: " + clazz.getName() + "#" + name, e);
            }
        }
        if (!map.isEmpty()) {
            return map;
        }
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                try {
                    map.put(field.getName(), field.get(bean));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("读取字段失败: " + clazz.getName() + "#" + field.getName(), e);
                }
            }
        }
        return map;
    }
}
