package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.ZMessage;

import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Queue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 解析 {@code @ZField(defaultValue = "...")} 声明的默认值。
 * <p>
 * 支持：字符串（带引号时支持转义与空串 {@code ""}）、布尔、整数/浮点/BigInteger/BigDecimal、
 * 字符、枚举（名称或序号）、数组、Collection、Map 以及嵌套 {@code @ZMessage} 对象字面量。
 * 未声明默认值（注解默认空串）返回 {@link #hasDefault} false，由调用方保持 Java 字段默认值。
 */
public final class DefaultValueParser {

    private DefaultValueParser() {
    }

    public static boolean hasDefault(SchemaRegistry.FieldDescriptor fd) {
        String raw = fd.getDefaultValue();
        return raw != null && !raw.isEmpty();
    }

    public static Object parse(SchemaRegistry.FieldDescriptor fd) throws IOException {
        if (!hasDefault(fd)) {
            return null;
        }
        try {
            return parseFieldValue(fd, fd.getDefaultValue());
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("Invalid defaultValue for field " + fd.getName()
                    + " (" + fd.getJavaType().getName() + "): " + fd.getDefaultValue(), e);
        }
    }

    private static Object parseFieldValue(SchemaRegistry.FieldDescriptor fd, String raw) throws IOException {
        if (fd.isCollection()) {
            return parseCollection(fd.getJavaType(), fd.getElementType(), raw);
        }
        if (fd.isMap()) {
            return parseMap(fd, fd.getJavaType(), fd.getElementType(), raw);
        }
        return parseValue(fd.getJavaType(), raw);
    }

    private static Object parseValue(Class<?> type, String raw) throws IOException {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.equalsIgnoreCase("null")) {
            return null;
        }
        if (type == String.class) {
            String decoded = decodeQuoted(trimmed);
            return decoded != null ? decoded : raw;
        }
        if (type == boolean.class || type == Boolean.class) {
            String s = stripQuotesIfAny(trimmed);
            if (s.equalsIgnoreCase("true") || s.equals("1")) {
                return Boolean.TRUE;
            }
            if (s.equalsIgnoreCase("false") || s.equals("0")) {
                return Boolean.FALSE;
            }
            throw new IOException("无法解析为 boolean: " + raw);
        }
        if (type == char.class || type == Character.class) {
            String s = stripQuotesIfAny(trimmed);
            if (s.length() != 1) {
                throw new IOException("char 默认值必须是单字符: " + raw);
            }
            return s.charAt(0);
        }
        if (type == byte.class || type == Byte.class) {
            return Byte.parseByte(stripQuotesIfAny(trimmed));
        }
        if (type == short.class || type == Short.class) {
            return Short.parseShort(stripQuotesIfAny(trimmed));
        }
        if (type == int.class || type == Integer.class) {
            return Integer.parseInt(stripQuotesIfAny(trimmed));
        }
        if (type == long.class || type == Long.class) {
            String s = stripQuotesIfAny(trimmed);
            if (s.endsWith("L") || s.endsWith("l")) {
                s = s.substring(0, s.length() - 1);
            }
            return Long.parseLong(s);
        }
        if (type == float.class || type == Float.class) {
            String s = stripQuotesIfAny(trimmed);
            if (s.endsWith("f") || s.endsWith("F")) {
                s = s.substring(0, s.length() - 1);
            }
            return Float.parseFloat(s);
        }
        if (type == double.class || type == Double.class) {
            String s = stripQuotesIfAny(trimmed);
            if (s.endsWith("d") || s.endsWith("D")) {
                s = s.substring(0, s.length() - 1);
            }
            return Double.parseDouble(s);
        }
        if (type == BigInteger.class) {
            return new BigInteger(stripQuotesIfAny(trimmed));
        }
        if (type == BigDecimal.class) {
            return new BigDecimal(stripQuotesIfAny(trimmed));
        }
        if (type.isEnum()) {
            String s = stripQuotesIfAny(trimmed);
            Object[] constants = type.getEnumConstants();
            for (Object c : constants) {
                if (((Enum<?>) c).name().equalsIgnoreCase(s)) {
                    return c;
                }
            }
            try {
                int ordinal = Integer.parseInt(s);
                if (ordinal >= 0 && ordinal < constants.length) {
                    return constants[ordinal];
                }
            } catch (NumberFormatException ignored) {
                // fall through
            }
            throw new IOException("无法解析枚举默认值 " + type.getName() + ": " + raw);
        }
        if (type.isArray()) {
            return parseArray(type.getComponentType(), raw);
        }
        if (type.isAnnotationPresent(ZMessage.class)) {
            return parseNestedMessage(type, raw);
        }
        if (type == Object.class) {
            String unquoted = decodeQuoted(trimmed);
            if (unquoted != null) {
                return unquoted;
            }
            if (trimmed.equalsIgnoreCase("true") || trimmed.equalsIgnoreCase("false")) {
                return Boolean.parseBoolean(trimmed);
            }
            try {
                if (trimmed.matches("[-+]?\\d+")) {
                    long l = Long.parseLong(trimmed);
                    if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
                        return (int) l;
                    }
                    return l;
                }
                if (trimmed.matches("[-+]?(\\d+\\.\\d*|\\.\\d+|\\d+[eE][-+]?\\d+)")) {
                    return Double.parseDouble(trimmed);
                }
            } catch (NumberFormatException ignored) {
                // fall through
            }
            return raw;
        }
        throw new IOException("不支持的默认值类型: " + type.getName());
    }

    private static Object parseArray(Class<?> componentType, String raw) throws IOException {
        List<String> parts = bracketItems(raw, '[', ']');
        Object arr = Array.newInstance(componentType, parts.size());
        for (int i = 0; i < parts.size(); i++) {
            Object v = parseValue(componentType, parts.get(i).trim());
            Array.set(arr, i, v);
        }
        return arr;
    }

    private static Object parseCollection(Class<?> fieldType, Class<?> elementType, String raw) throws IOException {
        List<String> parts = bracketItems(raw, '[', ']');
        Class<?> elem = elementType != null ? elementType : Object.class;
        List<Object> values = new ArrayList<>();
        for (String part : parts) {
            values.add(parseValue(elem, part.trim()));
        }
        if (!fieldType.isInterface()) {
            try {
                Constructor<?> ctor = fieldType.getConstructor();
                Object instance = ctor.newInstance();
                if (!(instance instanceof Collection)) {
                    throw new IOException("Collection 默认值字段类型非法: " + fieldType.getName());
                }
                @SuppressWarnings("unchecked")
                Collection<Object> coll = (Collection<Object>) instance;
                coll.addAll(values);
                return coll;
            } catch (IOException e) {
                throw e;
            } catch (ReflectiveOperationException e) {
                throw new IOException("无法实例化集合默认值类型: " + fieldType.getName(), e);
            }
        }
        Collection<Object> coll;
        if (SortedSet.class.isAssignableFrom(fieldType) || NavigableSet.class.isAssignableFrom(fieldType)) {
            coll = new TreeSet<>();
        } else if (Set.class.isAssignableFrom(fieldType)) {
            coll = new LinkedHashSet<>();
        } else if (Deque.class.isAssignableFrom(fieldType) || Queue.class.isAssignableFrom(fieldType)) {
            coll = new LinkedList<>();
        } else {
            coll = new ArrayList<>();
        }
        coll.addAll(values);
        return coll;
    }

    private static Object parseMap(SchemaRegistry.FieldDescriptor fd, Class<?> fieldType,
                                   Class<?> valueType, String raw) throws IOException {
        Map<String, String> entries = objectItems(raw);
        Class<?> keyType = String.class;
        Type generic = fd.getField().getGenericType();
        if (generic instanceof ParameterizedType) {
            Type[] args = ((ParameterizedType) generic).getActualTypeArguments();
            if (args.length >= 2 && args[0] instanceof Class) {
                keyType = (Class<?>) args[0];
            }
        }
        Class<?> valType = valueType != null ? valueType : Object.class;
        Map<Object, Object> map = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : entries.entrySet()) {
            Object key = parseValue(keyType, e.getKey().trim());
            Object value = parseValue(valType, e.getValue().trim());
            map.put(key, value);
        }
        if (!fieldType.isInterface()) {
            try {
                Constructor<?> ctor = fieldType.getConstructor();
                Object instance = ctor.newInstance();
                if (!(instance instanceof Map)) {
                    throw new IOException("Map 默认值字段类型非法: " + fieldType.getName());
                }
                @SuppressWarnings("unchecked")
                Map<Object, Object> target = (Map<Object, Object>) instance;
                target.putAll(map);
                return target;
            } catch (IOException e) {
                throw e;
            } catch (ReflectiveOperationException e) {
                throw new IOException("无法实例化 Map 默认值类型: " + fieldType.getName(), e);
            }
        }
        if (SortedMap.class.isAssignableFrom(fieldType) || NavigableMap.class.isAssignableFrom(fieldType)) {
            return new TreeMap<>(map);
        }
        return map;
    }

    private static Object parseNestedMessage(Class<?> type, String raw) throws IOException {
        Map<String, String> entries = objectItems(raw);
        SchemaRegistry.SchemaDescriptor schema = SchemaRegistry.get(type);
        Object instance;
        try {
            Constructor<?> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            instance = ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IOException("无法实例化嵌套消息默认值类型: " + type.getName(), e);
        }
        java.util.Set<Integer> providedIds = new java.util.HashSet<>();
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            String key = entry.getKey().trim();
            SchemaRegistry.FieldDescriptor fd = null;
            if (key.matches("\\d+")) {
                try {
                    fd = schema.getFieldsById().get(Integer.parseInt(key));
                } catch (NumberFormatException ignored) {
                    // fall through
                }
            }
            if (fd == null) {
                String name = key;
                String decoded = decodeQuoted(key);
                if (decoded != null) {
                    name = decoded;
                }
                fd = schema.getFieldsByName().get(name);
                if (fd == null) {
                    for (SchemaRegistry.FieldDescriptor candidate : schema.getFields()) {
                        if (candidate.getName().equalsIgnoreCase(name)) {
                            fd = candidate;
                            break;
                        }
                    }
                }
            }
            if (fd == null) {
                throw new IOException("嵌套消息默认值中不存在字段: " + key + " (" + type.getName() + ")");
            }
            Object value = parseFieldValue(fd, entry.getValue().trim());
            providedIds.add(fd.getId());
            if (value != null || !fd.getJavaType().isPrimitive()) {
                try {
                    fd.getField().set(instance, value);
                } catch (IllegalAccessException e) {
                    throw new IOException("无法设置嵌套消息字段 " + fd.getName(), e);
                }
            }
        }
        // 嵌套消息中未提供且自身声明了默认值的字段也应用默认值
        for (SchemaRegistry.FieldDescriptor fd : schema.getFields()) {
            if (fd.getRemoved() != null && !fd.getRemoved().isEmpty()) {
                continue;
            }
            if (providedIds.contains(fd.getId())) {
                continue;
            }
            if (!hasDefault(fd)) {
                continue;
            }
            try {
                Object value = parse(fd);
                if (value != null || !fd.getJavaType().isPrimitive()) {
                    fd.getField().set(instance, value);
                }
            } catch (IllegalAccessException e) {
                throw new IOException("无法设置嵌套消息字段 " + fd.getName(), e);
            }
        }
        return instance;
    }

    private static List<String> bracketItems(String raw, char open, char close) throws IOException {
        String trimmed = raw.trim();
        if (trimmed.length() < 2 || trimmed.charAt(0) != open || trimmed.charAt(trimmed.length() - 1) != close) {
            throw new IOException("默认值需要以 " + open + "..." + close + " 包裹: " + raw);
        }
        String body = trimmed.substring(1, trimmed.length() - 1).trim();
        if (body.isEmpty()) {
            return new ArrayList<>();
        }
        return splitTopLevel(body, ',');
    }

    private static Map<String, String> objectItems(String raw) throws IOException {
        String trimmed = raw.trim();
        if (trimmed.length() < 2 || trimmed.charAt(0) != '{' || trimmed.charAt(trimmed.length() - 1) != '}') {
            throw new IOException("对象默认值需要以 {...} 包裹: " + raw);
        }
        Map<String, String> result = new LinkedHashMap<>();
        String body = trimmed.substring(1, trimmed.length() - 1).trim();
        if (body.isEmpty()) {
            return result;
        }
        for (String part : splitTopLevel(body, ',')) {
            int sep = findTopLevelSeparator(part);
            if (sep < 0) {
                throw new IOException("对象默认值条目缺少 ':' 或 '=': " + part);
            }
            String key = part.substring(0, sep).trim();
            String value = part.substring(sep + 1).trim();
            result.put(key, value);
        }
        return result;
    }

    private static int findTopLevelSeparator(String s) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '[' || c == '{' || c == '(') {
                depth++;
            } else if (c == ']' || c == '}' || c == ')') {
                depth--;
            } else if (depth == 0 && (c == ':' || c == '=')) {
                return i;
            }
        }
        return -1;
    }

    private static List<String> splitTopLevel(String s, char delimiter) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                current.append(c);
                if (c == '\\' && i + 1 < s.length()) {
                    current.append(s.charAt(++i));
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
                current.append(c);
            } else if (c == '[' || c == '{' || c == '(') {
                depth++;
                current.append(c);
            } else if (c == ']' || c == '}' || c == ')') {
                depth--;
                current.append(c);
            } else if (c == delimiter && depth == 0) {
                parts.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString().trim());
        return parts;
    }

    private static String stripQuotesIfAny(String s) throws IOException {
        String decoded = decodeQuoted(s);
        return decoded != null ? decoded : s;
    }

    private static String decodeQuoted(String s) {
        if (s == null || s.length() < 2) {
            return null;
        }
        char q = s.charAt(0);
        if ((q != '"' && q != '\'') || s.charAt(s.length() - 1) != q) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < s.length() - 1; i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() - 1) {
                char next = s.charAt(++i);
                switch (next) {
                    case 'n': out.append('\n'); break;
                    case 'r': out.append('\r'); break;
                    case 't': out.append('\t'); break;
                    case '\\': out.append('\\'); break;
                    case '"': out.append('"'); break;
                    case '\'': out.append('\''); break;
                    default: out.append(next); break;
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
