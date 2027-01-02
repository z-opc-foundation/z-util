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

    // ---------------------------------------------------------------- 表达式模式语义

    /** 表达式模式真值：null / false / 0 / 空串 / 空集合 / 空数组 / 空 Map 为假 */
    public static boolean exprTruthy(Object v) {
        if (v == null) {
            return false;
        }
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue() != 0.0;
        }
        if (v instanceof String) {
            return !((String) v).isEmpty();
        }
        if (v instanceof Collection) {
            return !((Collection<?>) v).isEmpty();
        }
        if (v instanceof Map) {
            return !((Map<?, ?>) v).isEmpty();
        }
        if (v.getClass().isArray()) {
            return java.lang.reflect.Array.getLength(v) > 0;
        }
        return true;
    }

    private static double exprDouble(Object v, int line) {
        if (v == null) {
            return 0.0;
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (NumberFormatException e) {
                throw new ZLangException("Not a number: " + v, line, e);
            }
        }
        if (v instanceof Boolean) {
            return (Boolean) v ? 1.0 : 0.0;
        }
        throw new ZLangException("Not a number: " + v + " (" + typeName(v) + ")", line);
    }

    public static Object exprAdd(Object left, Object right, int line) {
        if (left instanceof String || right instanceof String) {
            return display(left) + display(right);
        }
        return exprArith(left, right, line, '+');
    }

    /** 表达式模式类型保留算术：整型 +-* 保留整型并窄化，否则按 double */
    public static Object exprArith(Object left, Object right, int line, char op) {
        if ((left instanceof Integer || left instanceof Long)
                && (right instanceof Integer || right instanceof Long)) {
            long a = longOf(left, null);
            long b = longOf(right, null);
            switch (op) {
                case '+':
                    return narrow(a + b);
                case '-':
                    return narrow(a - b);
                case '*':
                    return narrow(a * b);
                default:
                    throw new ZLangException("Unknown op: " + op, line);
            }
        }
        double a = exprDouble(left, line);
        double b = exprDouble(right, line);
        switch (op) {
            case '+':
                return a + b;
            case '-':
                return a - b;
            case '*':
                return a * b;
            default:
                throw new ZLangException("Unknown op: " + op, line);
        }
    }

    /** 表达式模式除法：始终真除小数；除数为 0 或任一操作数为 null 返回 null */
    public static Object exprDivide(Object left, Object right, int line) {
        if (left == null || right == null) {
            return null;
        }
        double a = exprDouble(left, line);
        double b = exprDouble(right, line);
        return b == 0d ? null : a / b;
    }

    public static Object exprMod(Object left, Object right, int line) {
        if ((left instanceof Integer || left instanceof Long)
                && (right instanceof Integer || right instanceof Long)) {
            long a = longOf(left, null);
            long b = longOf(right, null);
            return narrow(a % b);
        }
        return exprDouble(left, line) % exprDouble(right, line);
    }

    /** 表达式模式比较：null 视为最小，数字按 double，字符串按自然序 */
    public static int exprCompareValues(Object left, Object right, int line) {
        if (left == right) {
            return 0;
        }
        if (left instanceof Number && right instanceof Number) {
            return Double.compare(((Number) left).doubleValue(), ((Number) right).doubleValue());
        }
        if (left instanceof String && right instanceof String) {
            return ((String) left).compareTo((String) right);
        }
        if (left == null) {
            return -1;
        }
        if (right == null) {
            return 1;
        }
        throw new ZLangException("Cannot compare " + typeName(left) + " and " + typeName(right), line);
    }

    public static boolean exprCompare(Object left, Object right, char op, int line) {
        int cmp = exprCompareValues(left, right, line);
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

    /** 表达式模式索引：List 越界返回 null、Map 键转字符串、String 越界返回 null */
    public static Object exprIndexGet(Object container, Object index, int line) {
        if (container == null) {
            throw new ZLangException("Cannot index null", line);
        }
        if (container instanceof List) {
            int i = ((Number) index).intValue();
            List<?> list = (List<?>) container;
            if (i < 0) {
                i += list.size();
            }
            if (i < 0 || i >= list.size()) {
                return null;
            }
            return list.get(i);
        }
        if (container instanceof Map) {
            return ((Map<?, ?>) container).get(String.valueOf(index));
        }
        if (container.getClass().isArray()) {
            int i = ((Number) index).intValue();
            return java.lang.reflect.Array.get(container, i);
        }
        if (container instanceof String) {
            int i = ((Number) index).intValue();
            String str = (String) container;
            if (i < 0 || i >= str.length()) {
                return null;
            }
            return String.valueOf(str.charAt(i));
        }
        throw new ZLangException("Cannot index " + typeName(container), line);
    }

    private static final java.util.Set<String> FORBIDDEN_EXPR_MEMBERS = new java.util.HashSet<>(
            java.util.Arrays.asList(
                    "class", "getclass", "classloader", "getclassloader",
                    "forname", "loadclass", "findclass", "findsystemclass", "defineclass",
                    "newinstance", "getunsafe", "setaccessible", "trysetaccessible",
                    "getmethod", "getmethods", "getdeclaredmethod", "getdeclaredmethods",
                    "getfield", "getfields", "getdeclaredfield", "getdeclaredfields",
                    "getconstructor", "getconstructors", "getdeclaredconstructor",
                    "getdeclaredconstructors", "getdeclaredclasses", "getdeclaringclass",
                    "getenclosingclass", "getprotectiondomain", "getmodule", "getmodulelayer"));

    private static boolean isForbiddenExprMember(String name) {
        return name != null && FORBIDDEN_EXPR_MEMBERS.contains(name.toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean isDangerousExprTarget(Object target) {
        if (target instanceof Class
                || target instanceof ClassLoader
                || target instanceof Runtime
                || target instanceof ProcessBuilder
                || target instanceof Process
                || target instanceof java.lang.reflect.AccessibleObject
                || target instanceof java.lang.reflect.Member
                || target instanceof Thread
                || target instanceof ThreadGroup
                || target instanceof Module
                || target instanceof java.lang.invoke.MethodHandle
                || target instanceof java.lang.invoke.MethodHandles.Lookup
                || target instanceof java.lang.invoke.MethodType
                || target instanceof java.lang.Package
                || target instanceof java.util.ServiceLoader) {
            return true;
        }
        String className = target.getClass().getName();
        return className.equals("java.lang.System")
                || className.equals("sun.misc.Unsafe")
                || className.equals("jdk.internal.misc.Unsafe")
                || className.startsWith("java.lang.reflect.")
                || className.startsWith("java.lang.invoke.")
                || className.startsWith("javax.script.")
                || className.startsWith("sun.misc.")
                || className.startsWith("jdk.internal.");
    }

    private static final Object EXPR_INVOKE_NOT_FOUND = new Object();

    private static Object exprStringMethod(String s, String name, List<Object> args) {
        if ("length".equals(name) && args.size() == 0) {
            return s.length();
        }
        if ("size".equals(name) && args.size() == 0) {
            return s.length();
        }
        if ("empty".equals(name) && args.size() == 0) {
            return s.isEmpty();
        }
        if ("toUpperCase".equals(name) && args.size() == 0) {
            return s.toUpperCase();
        }
        if ("toLowerCase".equals(name) && args.size() == 0) {
            return s.toLowerCase();
        }
        if ("trim".equals(name) && args.size() == 0) {
            return s.trim();
        }
        if ("contains".equals(name) && args.size() == 1) {
            return s.contains(String.valueOf(args.get(0)));
        }
        if ("startsWith".equals(name) && args.size() == 1) {
            return s.startsWith(String.valueOf(args.get(0)));
        }
        if ("endsWith".equals(name) && args.size() == 1) {
            return s.endsWith(String.valueOf(args.get(0)));
        }
        if ("equals".equals(name) && args.size() == 1) {
            return s.equals(String.valueOf(args.get(0)));
        }
        if ("substring".equals(name) && args.size() == 1) {
            return s.substring(((Number) args.get(0)).intValue());
        }
        if ("substring".equals(name) && args.size() == 2) {
            return s.substring(((Number) args.get(0)).intValue(), ((Number) args.get(1)).intValue());
        }
        if ("indexOf".equals(name) && args.size() == 1) {
            return s.indexOf(String.valueOf(args.get(0)));
        }
        if ("charAt".equals(name) && args.size() == 1) {
            return s.charAt(((Number) args.get(0)).intValue());
        }
        return EXPR_INVOKE_NOT_FOUND;
    }

    private static Object exprCollectionMethod(Collection<?> target, String name, List<Object> args) {
        if ("size".equals(name) && args.size() == 0) {
            return target.size();
        }
        if ("empty".equals(name) && args.size() == 0) {
            return target.isEmpty();
        }
        if ("isEmpty".equals(name) && args.size() == 0) {
            return target.isEmpty();
        }
        if ("contains".equals(name) && args.size() == 1) {
            return target.contains(args.get(0));
        }
        return EXPR_INVOKE_NOT_FOUND;
    }

    private static Object exprMapMethod(Map<?, ?> target, String name, List<Object> args) {
        if ("size".equals(name) && args.size() == 0) {
            return target.size();
        }
        if ("empty".equals(name) && args.size() == 0) {
            return target.isEmpty();
        }
        if ("isEmpty".equals(name) && args.size() == 0) {
            return target.isEmpty();
        }
        if ("containsKey".equals(name) && args.size() == 1) {
            return target.containsKey(args.get(0));
        }
        if ("containsValue".equals(name) && args.size() == 1) {
            return target.containsValue(args.get(0));
        }
        return EXPR_INVOKE_NOT_FOUND;
    }

    /** 表达式模式属性访问：Map 按键 / String·List·数组便利属性 / bean getter·isXxx·字段（受 hostAccess 约束） */
    public static Object exprMemberValue(Object target, String name, boolean hostAccess, int line) {
        if (target == null) {
            throw new ZLangException("Cannot access property/method on null", line);
        }
        if (isDangerousExprTarget(target)) {
            throw new ZLangException("Access to property '" + name + "' on dangerous type "
                    + target.getClass().getName() + " is not allowed in ZLang sandbox", line);
        }
        if (target instanceof Map) {
            return ((Map<?, ?>) target).get(name);
        }
        if (isForbiddenExprMember(name)) {
            throw new ZLangException("Access to property '" + name + "' is not allowed in ZLang sandbox", line);
        }
        if (target instanceof List) {
            if ("size".equals(name) || "length".equals(name)) {
                return ((List<?>) target).size();
            }
            if ("empty".equals(name)) {
                return ((List<?>) target).isEmpty();
            }
        }
        if (target.getClass().isArray() && "length".equals(name)) {
            return java.lang.reflect.Array.getLength(target);
        }
        if (target instanceof String) {
            Object r = exprStringMethod((String) target, name, java.util.Collections.emptyList());
            if (r != EXPR_INVOKE_NOT_FOUND) {
                return r;
            }
            throw new ZLangException("Property '" + name + "' not found on String", line);
        }
        if (target instanceof Collection) {
            if ("size".equals(name)) {
                return ((Collection<?>) target).size();
            }
            if ("empty".equals(name)) {
                return ((Collection<?>) target).isEmpty();
            }
        }
        Class<?> cls = target.getClass();
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        String getter = "get" + cap;
        try {
            Method m = cls.getMethod(getter);
            if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                if (!hostAccess) {
                    throw new ZLangException(
                            "Host bean access '" + getter + "' is not allowed without host capability", line);
                }
                return invokeGetter(target, m, getter, line);
            }
        } catch (NoSuchMethodException ignored) {
            // 无该 getter，尝试 isXxx
        }
        String isser = "is" + cap;
        try {
            Method m = cls.getMethod(isser);
            if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
                if (!hostAccess) {
                    throw new ZLangException(
                            "Host bean access '" + isser + "' is not allowed without host capability", line);
                }
                return invokeGetter(target, m, isser, line);
            }
        } catch (NoSuchMethodException ignored) {
            // 无该 isXxx，尝试字段直取
        }
        if (!hostAccess) {
            throw new ZLangException(
                    "Host bean access '" + name + "' is not allowed without host capability", line);
        }
        try {
            java.lang.reflect.Field f = cls.getField(name);
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                return adapt(f.get(target));
            }
        } catch (NoSuchFieldException | IllegalAccessException ignored) {
            // 无公开字段，尝试 declared 字段
        }
        try {
            java.lang.reflect.Field f = cls.getDeclaredField(name);
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                f.setAccessible(true);
                return adapt(f.get(target));
            }
        } catch (NoSuchFieldException | IllegalAccessException ignored) {
            // 无 declared 字段，按属性不存在上报
        } catch (java.lang.reflect.InaccessibleObjectException e) {
            throw new ZLangException("Property '" + name + "' on " + cls.getSimpleName()
                    + " is not accessible (module does not open its package): " + e.getMessage(), line, e);
        }
        throw new ZLangException("Property '" + name + "' not found on " + cls.getSimpleName(), line);
    }

    private static Object invokeGetter(Object target, Method m, String getter, int line) {
        try {
            return adapt(m.invoke(target));
        } catch (java.lang.reflect.InvocationTargetException ite) {
            Throwable cause = ite.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new ZLangException("Getter " + getter + " threw: "
                    + (cause == null ? ite.getMessage() : cause.getMessage()), line,
                    cause == null ? ite : cause);
        } catch (IllegalAccessException ignored) {
            throw new ZLangException("Getter " + getter + " is not accessible", line);
        }
    }

    /** 表达式模式方法调用：String/List/Collection/Map 内置方法优先，其余反射公开实例方法（静态方法不可调用） */
    public static Object exprInvokeMethod(Object target, String name, List<Object> args, boolean hostAccess, int line) {
        if (target == null) {
            throw new ZLangException("Cannot access property/method on null", line);
        }
        if (isDangerousExprTarget(target)) {
            throw new ZLangException("Access to method '" + name + "' on dangerous type "
                    + target.getClass().getName() + " is not allowed in ZLang sandbox", line);
        }
        if (isForbiddenExprMember(name)) {
            throw new ZLangException("Access to method '" + name + "' is not allowed in ZLang sandbox", line);
        }
        if (target instanceof String) {
            Object r = exprStringMethod((String) target, name, args);
            if (r != EXPR_INVOKE_NOT_FOUND) {
                return r;
            }
        }
        if (target instanceof List) {
            Object r = exprCollectionMethod((List<?>) target, name, args);
            if (r != EXPR_INVOKE_NOT_FOUND) {
                return r;
            }
        }
        if (target instanceof Collection) {
            Object r = exprCollectionMethod((Collection<?>) target, name, args);
            if (r != EXPR_INVOKE_NOT_FOUND) {
                return r;
            }
        }
        if (target instanceof Map) {
            Object r = exprMapMethod((Map<?, ?>) target, name, args);
            if (r != EXPR_INVOKE_NOT_FOUND) {
                return r;
            }
        }
        if (!hostAccess && !(target instanceof Number) && !(target instanceof Boolean)) {
            throw new ZLangException(
                    "Host bean method '" + name + "' is not allowed without host capability", line);
        }
        for (Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(name)) {
                continue;
            }
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                continue;
            }
            if (m.getParameterTypes().length != args.size()) {
                continue;
            }
            try {
                return adapt(m.invoke(target, args.toArray()));
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException) {
                    throw (RuntimeException) cause;
                }
                throw new ZLangException("Method " + name + " threw: "
                        + (cause == null ? e.getMessage() : cause.getMessage()), line,
                        cause == null ? e : cause);
            } catch (IllegalAccessException ignored) {
                // 该方法不可访问，继续尝试其它重载
            }
        }
        throw new ZLangException("Method '" + name + "(" + args.size() + " args)' not found on "
                + target.getClass().getSimpleName(), line);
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
