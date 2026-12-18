package com.zifang.util.db.support;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Map;

/**
 * 轻量属性访问器：支持 Map、POJO getter/字段、嵌套路径与下标 {@code a.b[0].c}。
 */
public class MetaObject {

    private final Object target;

    public MetaObject(Object target) {
        this.target = target;
    }

    public Object getTarget() {
        return target;
    }

    /**
     * 读取属性路径；任意环节缺失返回 null。
     */
    public Object getValue(String property) {
        if (property == null || property.isEmpty()) return null;
        Object current = target;
        for (String token : split(property)) {
            current = step(current, token);
            if (current == null) return null;
        }
        return current;
    }

    public boolean hasGetter(String property) {
        return getValue(property) != null;
    }

    /**
     * 写入属性路径（生成主键回填等）；Map 直接 put，POJO 优先 setter 再字段。
     */
    @SuppressWarnings("unchecked")
    public void setValue(String property, Object value) {
        if (property == null || property.isEmpty()) return;
        String[] parts = split(property);
        Object current = target;
        for (int i = 0; i < parts.length - 1; i++) {
            current = step(current, parts[i]);
            if (current == null) throw new IllegalArgumentException("无法写入路径: " + property);
        }
        String last = parts[parts.length - 1];
        if (current instanceof Map) {
            ((Map<String, Object>) current).put(last, value);
            return;
        }
        if (last.endsWith("]") && last.contains("[")) {
            int idx = last.indexOf('[');
            String name = last.substring(0, idx);
            int n = Integer.parseInt(last.substring(idx + 1, last.length() - 1));
            Object container = step(current, name);
            if (container != null && container.getClass().isArray()) {
                Array.set(container, n, value);
                return;
            }
            if (container instanceof java.util.List) {
                ((java.util.List<Object>) container).set(n, value);
                return;
            }
        }
        Method setter = findSetter(current.getClass(), last);
        if (setter != null) {
            try {
                setter.invoke(current, value);
                return;
            } catch (Exception ignored) {
                // fall through to field
            }
        }
        Field f = findField(current.getClass(), last);
        if (f != null) {
            try {
                f.setAccessible(true);
                f.set(current, value);
            } catch (Exception e) {
                throw new IllegalArgumentException("无法写入属性: " + property, e);
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static Object step(Object current, String token) {
        if (current == null) return null;
        if (token.isEmpty()) return current;
        if (token.contains("[")) {
            int idx = token.indexOf('[');
            String name = token.substring(0, idx);
            String inside = token.substring(idx + 1, token.length() - 1);
            Object container = name.isEmpty() ? current : step(current, name);
            if (container == null) return null;
            if (inside.startsWith("'") || inside.startsWith("\"")) {
                return step(container, inside.substring(1, inside.length() - 1));
            }
            int i = Integer.parseInt(inside.trim());
            if (container.getClass().isArray()) {
                return i >= 0 && i < Array.getLength(container) ? Array.get(container, i) : null;
            }
            if (container instanceof java.util.List) {
                java.util.List<Object> list = (java.util.List<Object>) container;
                return i >= 0 && i < list.size() ? list.get(i) : null;
            }
            if (container instanceof Collection) {
                int c = 0;
                for (Object o : (Collection<Object>) container) if (c++ == i) return o;
                return null;
            }
            return null;
        }
        if (current instanceof Map) {
            Map<Object, Object> map = (Map<Object, Object>) current;
            if (map.containsKey(token)) return map.get(token);
            return null;
        }
        if (current instanceof Collection && ("size".equals(token) || "length".equals(token))) {
            return ((Collection<?>) current).size();
        }
        if (current.getClass().isArray() && "length".equals(token)) {
            return Array.getLength(current);
        }
        Method getter = findGetter(current.getClass(), token);
        if (getter != null) {
            try {
                return getter.invoke(current);
            } catch (Exception ignored) {
                // ignore
            }
        }
        Field f = findField(current.getClass(), token);
        if (f != null) {
            try {
                f.setAccessible(true);
                return f.get(current);
            } catch (Exception ignored) {
                // ignore
            }
        }
        return null;
    }

    public static Method findGetter(Class<?> type, String name) {
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (String prefix : new String[]{"get", "is", ""}) {
            String candidate = prefix.isEmpty() ? name : prefix + cap;
            try {
                Method m = type.getMethod(candidate);
                if (m.getReturnType() != void.class && !Modifier.isStatic(m.getModifiers())) return m;
            } catch (NoSuchMethodException ignored) {
                // continue
            }
        }
        return null;
    }

    public static Method findSetter(Class<?> type, String name) {
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (Method m : type.getMethods()) {
            if (m.getName().equals("set" + cap) && m.getParameterCount() == 1) return m;
        }
        return null;
    }

    public static Field findField(Class<?> type, String name) {
        Class<?> c = type;
        while (c != null && c != Object.class) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    /** 按 . 与 [..] 拆分属性路径。 */
    static String[] split(String property) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < property.length(); i++) {
            char ch = property.charAt(i);
            if (ch == '[') {
                depth++;
                cur.append(ch);
            } else if (ch == ']') {
                depth--;
                cur.append(ch);
            } else if (ch == '.' && depth == 0) {
                parts.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        if (cur.length() > 0) parts.add(cur.toString());
        return parts.toArray(new String[0]);
    }
}
