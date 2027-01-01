package com.zifang.util.db.scripting;

import com.zifang.util.db.support.MetaObject;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * MyBatis OGNL 子集求值器：支持属性路径、下标、方法调用、逻辑/比较/算术/三目。
 * <p>
 * 用于动态 SQL 的 {@code test} 表达式与 {@code ${}} 文本替换。
 */
public final class ExpressionEvaluator {

    private final Object root;
    private final Map<String, Object> variables;

    public ExpressionEvaluator(Object root, Map<String, Object> variables) {
        this.root = root;
        this.variables = variables;
    }

    public static boolean evalBoolean(String expression, Object root, Map<String, Object> variables) {
        Object v = new ExpressionEvaluator(root, variables).evaluate(expression);
        return truthy(v);
    }

    public static Object evalObject(String expression, Object root, Map<String, Object> variables) {
        return new ExpressionEvaluator(root, variables).evaluate(expression);
    }

    public Object evaluate(String expression) {
        if (expression == null) return null;
        Parser p = new Parser(tokenize(expression), root, variables);
        Object v = p.parseTernary();
        if (p.pos < p.tokens.size()) {
            throw new IllegalArgumentException("表达式存在未解析部分: " + expression);
        }
        return v;
    }

    public static boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) {
            Number n = (Number) v;
            return n.doubleValue() != 0d;
        }
        if (v instanceof CharSequence) return ((CharSequence) v).length() > 0;
        if (v instanceof Collection) return !((Collection<?>) v).isEmpty();
        if (v instanceof Map) return !((Map<?, ?>) v).isEmpty();
        if (v.getClass().isArray()) return java.lang.reflect.Array.getLength(v) > 0;
        return true;
    }

    // ------------------------------------------------------------------ tokenizer

    private static List<String> tokenize(String s) {
        List<String> out = new ArrayList<>();
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) { i++; continue; }
            if (c == '\'' || c == '"') {
                int j = i + 1;
                StringBuilder sb = new StringBuilder();
                while (j < n && s.charAt(j) != c) {
                    if (s.charAt(j) == '\\' && j + 1 < n) { sb.append(s.charAt(j + 1)); j += 2; }
                    else { sb.append(s.charAt(j)); j++; }
                }
                out.add(String.valueOf(c) + sb + c);
                i = j + 1;
                continue;
            }
            if (Character.isDigit(c)) {
                int j = i;
                while (j < n && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '.')) j++;
                out.add(s.substring(i, j));
                i = j;
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                int j = i;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) j++;
                out.add(s.substring(i, j));
                i = j;
                continue;
            }
            if (i + 1 < n) {
                String two = s.substring(i, i + 2);
                if (two.equals("==") || two.equals("!=") || two.equals("<=") || two.equals(">=")
                        || two.equals("&&") || two.equals("||")) {
                    out.add(two);
                    i += 2;
                    continue;
                }
            }
            out.add(String.valueOf(c));
            i++;
        }
        return out;
    }

    // ------------------------------------------------------------------ parser

    private static final class Parser {
        final List<String> tokens;
        final Object root;
        final Map<String, Object> vars;
        int pos;
        int skipDepth;

        Parser(List<String> tokens, Object root, Map<String, Object> vars) {
            this.tokens = tokens;
            this.root = root;
            this.vars = vars;
        }

        String peek() { return pos < tokens.size() ? tokens.get(pos) : null; }
        String next() { return tokens.get(pos++); }
        boolean match(String t) {
            if (t.equals(peek())) { pos++; return true; }
            return false;
        }

        Object parseTernary() {
            Object cond = parseOr();
            if (match("?")) {
                boolean condTruth = truthy(cond);
                Object a;
                if (condTruth) {
                    a = parseTernary();
                } else {
                    skipDepth++;
                    try {
                        a = parseTernary();
                    } finally {
                        skipDepth--;
                    }
                }
                if (!match(":")) throw new IllegalArgumentException("缺少 ':'");
                Object b;
                if (condTruth) {
                    skipDepth++;
                    try {
                        b = parseTernary();
                    } finally {
                        skipDepth--;
                    }
                } else {
                    b = parseTernary();
                }
                return condTruth ? a : b;
            }
            return cond;
        }

        Object parseOr() {
            Object left = parseAnd();
            while (peek() != null && (peek().equals("||") || peek().equals("or"))) {
                next();
                boolean leftTruth = truthy(left);
                Object right;
                if (leftTruth) {
                    skipDepth++;
                    try {
                        right = parseAnd();
                    } finally {
                        skipDepth--;
                    }
                } else {
                    right = parseAnd();
                }
                left = leftTruth || truthy(right);
            }
            return left;
        }

        Object parseAnd() {
            Object left = parseEquality();
            while (peek() != null && (peek().equals("&&") || peek().equals("and"))) {
                next();
                boolean leftTruth = truthy(left);
                Object right;
                if (!leftTruth) {
                    skipDepth++;
                    try {
                        right = parseEquality();
                    } finally {
                        skipDepth--;
                    }
                } else {
                    right = parseEquality();
                }
                left = leftTruth && truthy(right);
            }
            return left;
        }

        Object parseEquality() {
            Object left = parseRelational();
            while (peek() != null && (peek().equals("==") || peek().equals("!=") || peek().equals("eq") || peek().equals("neq"))) {
                String op = next();
                Object right = parseRelational();
                if (skipDepth == 0) {
                    boolean eq = equalsValue(left, right);
                    left = (op.equals("!=") || op.equals("neq")) ? !eq : eq;
                }
            }
            return left;
        }

        Object parseRelational() {
            Object left = parseAdditive();
            while (peek() != null && (peek().equals("<") || peek().equals("<=") || peek().equals(">") || peek().equals(">=")
                    || peek().equals("lt") || peek().equals("lte") || peek().equals("gt") || peek().equals("gte"))) {
                String op = next();
                Object right = parseAdditive();
                if (skipDepth == 0) {
                    left = compare(left, right, op);
                }
            }
            return left;
        }

        Object parseAdditive() {
            Object left = parseMultiplicative();
            while (peek() != null && (peek().equals("+") || peek().equals("-"))) {
                String op = next();
                Object right = parseMultiplicative();
                if (skipDepth == 0) {
                    left = arithmetic(left, right, op);
                }
            }
            return left;
        }

        Object parseMultiplicative() {
            Object left = parseUnary();
            while (peek() != null && (peek().equals("*") || peek().equals("/") || peek().equals("%"))) {
                String op = next();
                Object right = parseUnary();
                if (skipDepth == 0) {
                    left = arithmetic(left, right, op);
                }
            }
            return left;
        }

        Object parseUnary() {
            if (peek() != null && (peek().equals("!") || peek().equals("not"))) {
                next();
                return !truthy(parseUnary());
            }
            if (peek() != null && peek().equals("-")) {
                next();
                Object v = parseUnary();
                return v instanceof Number ? negate((Number) v) : null;
            }
            return parsePostfix();
        }

        Object parsePostfix() {
            Object value = parsePrimary();
            while (peek() != null) {
                if (peek().equals(".")) {
                    next();
                    String name = next();
                    if (peek() != null && peek().equals("(")) {
                        List<Object> args = parseArgs();
                        value = invoke(value, name, args);
                    } else {
                        value = property(value, name);
                    }
                } else if (peek().equals("[")) {
                    next();
                    Object idx = parseTernary();
                    if (!match("]")) throw new IllegalArgumentException("缺少 ']'");
                    value = index(value, idx);
                } else {
                    break;
                }
            }
            return value;
        }

        List<Object> parseArgs() {
            List<Object> args = new ArrayList<>();
            if (!match("(")) throw new IllegalArgumentException("缺少 '('");
            if (match(")")) return args;
            do {
                args.add(parseTernary());
            } while (match(","));
            if (!match(")")) throw new IllegalArgumentException("缺少 ')'");
            return args;
        }

        Object parsePrimary() {
            String t = peek();
            if (t == null) throw new IllegalArgumentException("表达式意外结束");
            if (t.equals("(")) {
                next();
                Object v = parseTernary();
                if (!match(")")) throw new IllegalArgumentException("缺少 ')'");
                return v;
            }
            next();
            if (t.startsWith("'") || t.startsWith("\"")) {
                return t.substring(1, t.length() - 1);
            }
            if ("null".equals(t)) return null;
            if ("true".equals(t)) return Boolean.TRUE;
            if ("false".equals(t)) return Boolean.FALSE;
            if (Character.isDigit(t.charAt(0))) {
                return t.contains(".") ? (Object) new BigDecimal(t) : (Object) Long.parseLong(t);
            }
            if ("_parameter".equals(t)) return root;
            if (vars != null && vars.containsKey(t)) return vars.get(t);
            if ("array".equals(t) && root != null && root.getClass().isArray()) return root;
            if ("list".equals(t) && root instanceof java.util.List) return root;
            if ("collection".equals(t) && root instanceof java.util.Collection) return root;
            return property(root, t);
        }

        @SuppressWarnings("unchecked")
        Object property(Object target, String name) {
            if (skipDepth > 0 || target == null) return null;
            if (target instanceof Map) {
                Map<Object, Object> m = (Map<Object, Object>) target;
                return m.get(name);
            }
            return MetaObject.step(target, name);
        }

        @SuppressWarnings("unchecked")
        Object index(Object target, Object idx) {
            if (skipDepth > 0 || target == null || idx == null) return null;
            if (target instanceof Map) return ((Map<Object, Object>) target).get(idx);
            if (target instanceof List) {
                int i = ((Number) idx).intValue();
                List<Object> l = (List<Object>) target;
                return i >= 0 && i < l.size() ? l.get(i) : null;
            }
            if (target.getClass().isArray()) {
                int i = ((Number) idx).intValue();
                return i >= 0 && i < java.lang.reflect.Array.getLength(target) ? java.lang.reflect.Array.get(target, i) : null;
            }
            if (target instanceof String) {
                int i = ((Number) idx).intValue();
                return i >= 0 && i < ((String) target).length() ? String.valueOf(((String) target).charAt(i)) : null;
            }
            return null;
        }

        @SuppressWarnings("unchecked")
        Object invoke(Object target, String name, List<Object> args) {
            if (skipDepth > 0 || target == null) return null;
            if (target instanceof Map) {
                if ("size".equals(name)) return ((Map<?, ?>) target).size();
                if ("isEmpty".equals(name)) return ((Map<?, ?>) target).isEmpty();
                if ("containsKey".equals(name)) return ((Map<Object, Object>) target).containsKey(args.get(0));
                if ("get".equals(name)) return ((Map<Object, Object>) target).get(args.get(0));
            }
            if ("size".equals(name) || "length".equals(name)) {
                if (target instanceof Collection) return ((Collection<?>) target).size();
                if (target.getClass().isArray()) return java.lang.reflect.Array.getLength(target);
                if (target instanceof String) return ((String) target).length();
            }
            if ("isEmpty".equals(name) && target instanceof Collection) return ((Collection<?>) target).isEmpty();
            if ("isEmpty".equals(name) && target instanceof String) return ((String) target).isEmpty();
            if ("toString".equals(name) && args.isEmpty()) return String.valueOf(target);
            IllegalArgumentException lastConversionError = null;
            for (Method m : target.getClass().getMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != args.size()) continue;
                try {
                    Object[] converted = new Object[args.size()];
                    Class<?>[] types = m.getParameterTypes();
                    for (int i = 0; i < args.size(); i++) {
                        Object a = args.get(i);
                        if (a == null || types[i].isInstance(a)) converted[i] = a;
                        else if (a instanceof Number) {
                            Number n = (Number) a;
                            if (types[i] == int.class || types[i] == Integer.class) converted[i] = n.intValue();
                            else if (types[i] == long.class || types[i] == Long.class) converted[i] = n.longValue();
                            else if (types[i] == double.class || types[i] == Double.class) converted[i] = n.doubleValue();
                            else converted[i] = a;
                        } else converted[i] = a;
                    }
                    return m.invoke(target, converted);
                } catch (java.lang.reflect.InvocationTargetException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    if (cause instanceof RuntimeException) {
                        throw (RuntimeException) cause;
                    }
                    throw new IllegalStateException("表达式调用方法失败: " + name, cause);
                } catch (IllegalArgumentException e) {
                    lastConversionError = e;
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("表达式方法不可访问: " + name, e);
                }
            }
            if (lastConversionError != null) {
                throw new IllegalStateException("表达式方法参数转换失败: " + name, lastConversionError);
            }
            return null;
        }

        static boolean equalsValue(Object a, Object b) {
            if (a == null && b == null) return true;
            if (a == null || b == null) return false;
            if (a instanceof Number && b instanceof Number) {
                return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString())) == 0;
            }
            return a.equals(b) || String.valueOf(a).equals(String.valueOf(b));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        static Object compare(Object a, Object b, String op) {
            int cmp;
            if (a == null || b == null) return false;
            if (a instanceof Number && b instanceof Number) {
                cmp = new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()));
            } else if (a instanceof Comparable && a.getClass().isInstance(b)) {
                cmp = ((Comparable) a).compareTo(b);
            } else {
                cmp = String.valueOf(a).compareTo(String.valueOf(b));
            }
            switch (op) {
                case "<": case "lt": return cmp < 0;
                case "<=": case "lte": return cmp <= 0;
                case ">": case "gt": return cmp > 0;
                case ">=": case "gte": return cmp >= 0;
                default: return false;
            }
        }

        static Object arithmetic(Object a, Object b, String op) {
            if ("+".equals(op) && (a instanceof String || b instanceof String)) {
                return String.valueOf(a) + String.valueOf(b);
            }
            if (a == null || b == null) return null;
            BigDecimal x = new BigDecimal(a.toString());
            BigDecimal y = new BigDecimal(b.toString());
            BigDecimal r;
            switch (op) {
                case "+": r = x.add(y); break;
                case "-": r = x.subtract(y); break;
                case "*": r = x.multiply(y); break;
                case "/": r = x.divide(y, 8, java.math.RoundingMode.HALF_UP); break;
                default: r = x.remainder(y); break;
            }
            if (!a.toString().contains(".") && !b.toString().contains(".") && !"/".equals(op)) return r.longValue();
            return r;
        }

        static Object negate(Number n) {
            return n instanceof Double || n instanceof Float ? (Object) (-n.doubleValue()) : (Object) (-n.longValue());
        }
    }
}
