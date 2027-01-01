package com.zifang.util.zlang.vm;

import com.zifang.util.zlang.ZLangException;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ZScript 运行时值模型：所有 VM 指令与内置函数共用的动态类型语义。
 * <p>
 * 值域：null / Boolean / Integer·Long / Double / String / List / Map /
 * {@link ZRange} / {@link ZClosure} / {@link ZEntry} / 绑定进来的任意 Java 对象。
 * truthiness 口径只有 null 与 false 为假。
 */
public final class ZRuntime {

    private ZRuntime() {
    }

    public static Object narrow(long v) {
        return v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE ? (Object) (int) v : (Object) v;
    }

    public static boolean isNumber(Object v) {
        return v instanceof Integer || v instanceof Long || v instanceof Double;
    }

    public static boolean truthy(Object v) {
        return v != null && !Boolean.FALSE.equals(v);
    }

    public static boolean valuesEqual(Object a, Object b) {
        if (a == null) {
            return b == null;
        }
        if (isNumber(a) && isNumber(b)) {
            return doubleOf(a, 'e', -1) == doubleOf(b, 'e', -1);
        }
        return a.equals(b);
    }

    public static long longOf(Object v, String what) {
        if (v instanceof Integer) {
            return (Integer) v;
        }
        if (v instanceof Long) {
            return (Long) v;
        }
        if (v instanceof Double) {
            return (long) (double) (Double) v;
        }
        if (what != null) {
            throw new ZLangException(what + "必须是整数，实际 " + typeName(v));
        }
        throw new ZLangException("不是整数: " + typeName(v));
    }

    public static double doubleOf(Object v, char op, int line) {
        if (v instanceof Double) {
            return (Double) v;
        }
        if (v instanceof Integer) {
            return (Integer) v;
        }
        if (v instanceof Long) {
            return (Long) v;
        }
        throw new ZLangException("运算符 " + op + " 只支持数字，实际 " + typeName(v), line);
    }

    public static Object add(Object left, Object right, int line) {
        if (left instanceof String || right instanceof String) {
            return display(left) + display(right);
        }
        if (left instanceof List && right instanceof List) {
            List<Object> merged = new ArrayList<>((List<Object>) left);
            merged.addAll((List<Object>) right);
            return merged;
        }
        return arith(left, right, line, '+');
    }

    public static Object arith(Object left, Object right, int line, char op) {
        if (left instanceof Double || right instanceof Double) {
            double a = doubleOf(left, op, line);
            double b = doubleOf(right, op, line);
            switch (op) {
                case '+':
                    return a + b;
                case '-':
                    return a - b;
                case '*':
                    return a * b;
                case '/':
                    return b == 0 ? Double.NaN : a / b;
                case '%':
                    return a % b;
                default:
                    throw new ZLangException("未知算术运算", line);
            }
        }
        if (isNumber(left) && isNumber(right)) {
            long a = longOf(left, null);
            long b = longOf(right, null);
            switch (op) {
                case '+':
                    return narrow(a + b);
                case '-':
                    return narrow(a - b);
                case '*':
                    return narrow(a * b);
                case '/':
                    if (b == 0) {
                        throw new ZLangException("整数除零", line);
                    }
                    return narrow(a / b);
                case '%':
                    if (b == 0) {
                        throw new ZLangException("整数取模零", line);
                    }
                    return narrow(a % b);
                default:
                    throw new ZLangException("未知算术运算", line);
            }
        }
        throw new ZLangException("运算符 " + op + " 不支持 " + typeName(left) + " 与 " + typeName(right), line);
    }

    public static Object pow(Object base, Object exp, int line) {
        if (!isNumber(base) || !isNumber(exp)) {
            throw new ZLangException("运算符 ** 只支持数字，实际 " + typeName(base) + " 与 " + typeName(exp), line);
        }
        if (!(base instanceof Double) && !(exp instanceof Double)) {
            long e = longOf(exp, null);
            if (e >= 0) {
                long result = 1;
                long b = longOf(base, null);
                for (long n = e; n > 0; n >>= 1) {
                    if ((n & 1) == 1) {
                        result *= b;
                    }
                    if (n > 1) {
                        b *= b;
                    }
                }
                return narrow(result);
            }
        }
        return Math.pow(doubleOf(base, '*', line), doubleOf(exp, '*', line));
    }

    public static Object compare(Object left, Object right, char op, int line) {
        if (isNumber(left) && isNumber(right)) {
            double a = doubleOf(left, 'c', line);
            double b = doubleOf(right, 'c', line);
            switch (op) {
                case '<':
                    return a < b;
                case '>':
                    return a > b;
                case 'l':
                    return a <= b;
                case 'g':
                    return a >= b;
                default:
                    return false;
            }
        }
        if (left instanceof String && right instanceof String) {
            int cmp = ((String) left).compareTo((String) right);
            switch (op) {
                case '<':
                    return cmp < 0;
                case '>':
                    return cmp > 0;
                case 'l':
                    return cmp <= 0;
                case 'g':
                    return cmp >= 0;
                default:
                    return false;
            }
        }
        throw new ZLangException("比较只支持数字与字符串："
                + typeName(left) + " vs " + typeName(right), line);
    }

    /** in 成员判定：value in container */
    @SuppressWarnings("unchecked")
    public static Object in(Object value, Object container, int line) {
        if (container instanceof List) {
            return ((List<Object>) container).contains(value);
        }
        if (container instanceof Map) {
            return ((Map<Object, Object>) container).containsKey(value);
        }
        if (container instanceof String) {
            return ((String) container).contains(str(value));
        }
        if (container instanceof ZRange) {
            if (!isNumber(value)) {
                return false;
            }
            double d = doubleOf(value, 'i', line);
            ZRange range = (ZRange) container;
            return d == Math.rint(d) && (long) d >= range.from && (long) d <= range.to;
        }
        throw new ZLangException("运算符 in 不支持 " + typeName(container), line);
    }

    @SuppressWarnings("unchecked")
    public static Object indexGet(Object container, Object key, int line) {
        if (container instanceof List) {
            List<Object> list = (List<Object>) container;
            int i = listIndex(list.size(), key, line);
            return list.get(i);
        }
        if (container instanceof Map) {
            return ((Map<Object, Object>) container).get(key);
        }
        if (container instanceof ZRange) {
            ZRange range = (ZRange) container;
            int i = listIndex((int) range.size(), key, line);
            return narrow(range.from + i);
        }
        if (container instanceof String) {
            String s = (String) container;
            int i = listIndex(s.length(), key, line);
            return String.valueOf(s.charAt(i));
        }
        throw new ZLangException("类型 " + typeName(container) + " 不支持索引访问", line);
    }

    @SuppressWarnings("unchecked")
    public static void indexAssign(Object container, Object key, Object value, int line) {
        if (container instanceof List) {
            List<Object> list = (List<Object>) container;
            int i = listIndex(list.size(), key, line);
            list.set(i, value);
            return;
        }
        if (container instanceof Map) {
            ((Map<Object, Object>) container).put(key, value);
            return;
        }
        throw new ZLangException("只有 List 与 Map 支持索引赋值", line);
    }

    public static int listIndex(int size, Object key, int line) {
        long index = longOf(key, "索引");
        if (index < 0) {
            index += size;
        }
        if (index < 0 || index >= size) {
            throw new ZLangException("索引越界: " + key + "（长度 " + size + "）", line);
        }
        return (int) index;
    }

    @SuppressWarnings("unchecked")
    public static Object memberValue(Object target, String name, int line) {
        if (target instanceof Map) {
            return ((Map<Object, Object>) target).get(name);
        }
        if (target instanceof ZRange) {
            if ("size".equals(name)) {
                return narrow(((ZRange) target).size());
            }
        }
        return readAccessor(target, name, line);
    }

    public static Object readAccessor(Object target, String name, int line) {
        if (target == null) {
            throw new ZLangException("对 null 取成员 ." + name, line);
        }
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        String[] candidates = {"get" + cap, "is" + cap, name};
        for (String candidate : candidates) {
            try {
                Method method = target.getClass().getMethod(candidate);
                method.setAccessible(true);
                return method.invoke(target);
            } catch (ReflectiveOperationException ignored) {
                // 下一形态
            }
        }
        try {
            return target.getClass().getField(name).get(target);
        } catch (ReflectiveOperationException ignored) {
            // getter 形态都没有，报无成员
        }
        throw new ZLangException("对象 " + target.getClass().getSimpleName() + " 没有成员 ." + name, line);
    }

    public static Object invokeJavaMethod(Object receiver, String name, List<Object> args, int line) {
        if (receiver == null) {
            throw new ZLangException("对 null 调用方法 ." + name, line);
        }
        for (Method method : receiver.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.size()) {
                continue;
            }
            try {
                method.setAccessible(true);
                return adapt(method.invoke(receiver, args.toArray()));
            } catch (java.lang.reflect.InvocationTargetException ite) {
                Throwable cause = ite.getCause();
                if (cause instanceof ZLangException) {
                    throw (ZLangException) cause;
                }
                throw new ZLangException("调用方法 ." + name + " 失败: "
                        + (cause == null ? ite.getMessage() : cause.getMessage()), line,
                        cause == null ? ite : cause);
            } catch (IllegalAccessException | IllegalArgumentException ignored) {
                // 尝试下一个重载
            }
        }
        throw new ZLangException("对象 " + receiver.getClass().getSimpleName()
                + " 没有匹配的方法 ." + name + "(" + args.size() + " 参数)", line);
    }

    /** 把宿主类型收敛进 ZScript 值模型（数组→List、数值窄化、char→String） */
    public static Object adapt(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof char[]) {
            return new String((char[]) v);
        }
        if (v instanceof Object[]) {
            List<Object> list = new ArrayList<>();
            for (Object item : (Object[]) v) {
                list.add(adapt(item));
            }
            return list;
        }
        if (v instanceof Collection) {
            return v;
        }
        if (v instanceof Character) {
            return String.valueOf(v);
        }
        if (v instanceof Long) {
            return narrow((Long) v);
        }
        return v;
    }

    /** 迭代语义：List/ZRange/Map(产出 entry)/String(产出单字符) */
    @SuppressWarnings("unchecked")
    public static List<Object> iterate(Object v, int line) {
        if (v instanceof List) {
            return (List<Object>) v;
        }
        if (v instanceof ZRange) {
            return ((ZRange) v).toList();
        }
        if (v instanceof Map) {
            List<Object> entries = new ArrayList<>(((Map<?, ?>) v).size());
            for (Map.Entry<?, ?> entry : ((Map<Object, Object>) v).entrySet()) {
                entries.add(new ZEntry(entry.getKey(), entry.getValue()));
            }
            return entries;
        }
        if (v instanceof String) {
            String s = (String) v;
            List<Object> chars = new ArrayList<>(s.length());
            for (int i = 0; i < s.length(); i++) {
                chars.add(String.valueOf(s.charAt(i)));
            }
            return chars;
        }
        throw new ZLangException("类型 " + typeName(v) + " 不可迭代", line);
    }

    /** 展示字符串：字符串原样，其余走 str() 口径 */
    public static String display(Object v) {
        return v instanceof String ? (String) v : str(v);
    }

    public static String str(Object v) {
        if (v == null) {
            return "null";
        }
        if (v instanceof Double) {
            double d = (Double) v;
            if (d == Math.floor(d) && !Double.isInfinite(d) && Math.abs(d) < 1E15) {
                long asLong = (long) d;
                if (asLong == d) {
                    return asLong + ".0";
                }
            }
            return String.valueOf(d);
        }
        if (v instanceof Map) {
            StringBuilder out = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) v).entrySet()) {
                if (!first) {
                    out.append(", ");
                }
                out.append(str(entry.getKey())).append(": ").append(str(entry.getValue()));
                first = false;
            }
            return out.append("}").toString();
        }
        if (v instanceof List) {
            StringBuilder out = new StringBuilder("[");
            boolean first = true;
            for (Object item : (List<?>) v) {
                if (!first) {
                    out.append(", ");
                }
                out.append(str(item));
                first = false;
            }
            return out.append("]").toString();
        }
        if (v instanceof ZRange) {
            ZRange range = (ZRange) v;
            return range.from + ".." + range.to;
        }
        if (v instanceof ZClosure) {
            return "fn " + ((ZClosure) v).name();
        }
        if (v instanceof Map.Entry) {
            return str(((Map.Entry<?, ?>) v).getKey()) + "=" + str(((Map.Entry<?, ?>) v).getValue());
        }
        return String.valueOf(v);
    }

    public static String typeName(Object v) {
        if (v == null) {
            return "null";
        }
        if (v instanceof Integer || v instanceof Long) {
            return "int";
        }
        if (v instanceof Double) {
            return "double";
        }
        if (v instanceof String) {
            return "string";
        }
        if (v instanceof Boolean) {
            return "bool";
        }
        if (v instanceof List) {
            return "list";
        }
        if (v instanceof Map) {
            return "map";
        }
        if (v instanceof ZRange) {
            return "range";
        }
        if (v instanceof ZClosure) {
            return "fn";
        }
        return v.getClass().getSimpleName();
    }

    /** 构造有序 Map 字面量：stack 上为 k1,v1,...,kn,vn（自底向上） */
    public static Map<Object, Object> makeMap(List<Object> kvPairs) {
        Map<Object, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kvPairs.size(); i += 2) {
            map.put(kvPairs.get(i), kvPairs.get(i + 1));
        }
        return map;
    }
}
