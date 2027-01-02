package com.zifang.util.zlang;

import com.zifang.util.zlang.vm.ZCaller;
import com.zifang.util.zlang.vm.ZClosure;
import com.zifang.util.zlang.vm.ZRange;
import com.zifang.util.zlang.vm.ZRuntime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ZScript 内置函数表（白名单）
 * <p>
 * 类型：type/str/num/int/bool/isnull；集合：len/push/pop/keys/values/contains/
 * index_of/reverse/sort/map/filter/reduce/range_of；字符串：upper/lower/trim/
 * split/join/replace/substring/starts_with/ends_with；数学：
 * abs/min/max/floor/ceil/round/sqrt/pow；杂项：print/now；
 * 三 DSL 融合：query/shape；
 * 对象整形原生算子：select/where/order/limit/one/group/fold/keyBy/tree/pivot/unpivot/get/set；
 * 对象整形原生聚合：sum/avg/count/count_distinct/first/last/distinct。
 * 整形与聚合统一委托 {@link ZEngine#shapeNative}，与 {@code shape(spec)} 共用同一 ZShapeEngine 语义。
 * 查不到即「未定义函数」，无动态注册面。
 */
public final class ZBuiltins {

    @FunctionalInterface
    public interface Builtin {
        Object apply(ZCaller caller, List<Object> args, int line);
    }

    private static final Map<String, Builtin> REGISTRY = new HashMap<>();

    private ZBuiltins() {
    }

    static {
        // ---------- 类型 ----------
        reg("type", (i, a, l) -> ZRuntime.typeName(arg(a, 0, l)));
        reg("str", (i, a, l) -> ZRuntime.str(arg(a, 0, l)));
        reg("num", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (ZRuntime.isNumber(v)) {
                return v;
            }
            String s = String.valueOf(v).trim();
            try {
                return s.contains(".") ? Double.valueOf(s) : (Object) Integer.valueOf(s);
            } catch (NumberFormatException e) {
                return Double.valueOf(s);
            }
        });
        reg("int", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (v instanceof Double) {
                return ZRuntime.narrow((long) Math.floor((Double) v));
            }
            return ZRuntime.narrow(ZRuntime.longOf(v, "int()"));
        });
        reg("bool", (i, a, l) -> ZRuntime.truthy(arg(a, 0, l)));
        reg("isnull", (i, a, l) -> arg(a, 0, l) == null);

        // ---------- 集合 ----------
        reg("len", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (v instanceof String) {
                return ((String) v).length();
            }
            if (v instanceof List) {
                return ((List<?>) v).size();
            }
            if (v instanceof Map) {
                return ((Map<?, ?>) v).size();
            }
            if (v instanceof ZRange) {
                return ZRuntime.narrow(((ZRange) v).size());
            }
            throw new ZLangException("len() 不支持 " + ZRuntime.typeName(v), l);
        });
        reg("push", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (!(v instanceof List)) {
                throw new ZLangException("push() 目标必须是 list", l);
            }
            for (int j = 1; j < a.size(); j++) {
                ((List<Object>) v).add(a.get(j));
            }
            return v;
        });
        reg("pop", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (!(v instanceof List) || ((List<?>) v).isEmpty()) {
                throw new ZLangException("pop() 目标必须是非空 list", l);
            }
            return ((List<Object>) v).remove(((List<?>) v).size() - 1);
        });
        reg("keys", (i, a, l) -> new ArrayList<>(((Map<?, ?>) requireMap(a, l)).keySet()));
        reg("values", (i, a, l) -> new ArrayList<>(((Map<?, ?>) requireMap(a, l)).values()));
        reg("contains", (i, a, l) -> {
            Object c = arg(a, 0, l);
            Object v = arg(a, 1, l);
            if (c instanceof List) {
                return ((List<?>) c).contains(v);
            }
            if (c instanceof Map) {
                return ((Map<?, ?>) c).containsKey(v);
            }
            if (c instanceof String) {
                return ((String) c).contains(ZRuntime.str(v));
            }
            throw new ZLangException("contains() 目标必须是 list/map/string", l);
        });
        reg("index_of", (i, a, l) -> {
            Object c = arg(a, 0, l);
            Object v = arg(a, 1, l);
            if (c instanceof List) {
                return ((List<?>) c).indexOf(v);
            }
            if (c instanceof String) {
                return ((String) c).indexOf(ZRuntime.str(v));
            }
            throw new ZLangException("index_of() 目标必须是 list/string", l);
        });
        reg("reverse", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (!(v instanceof List)) {
                throw new ZLangException("reverse() 目标必须是 list", l);
            }
            List<Object> copy = new ArrayList<>((List<Object>) v);
            Collections.reverse(copy);
            return copy;
        });
        reg("sort", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (!(v instanceof List)) {
                throw new ZLangException("sort() 目标必须是 list", l);
            }
            List<Object> copy = new ArrayList<>((List<Object>) v);
            if (a.size() > 1) {
                copy.sort((x, y) -> {
                    Object cmp = ZCaller.invoke(i, a.get(1), listOf(x, y), l);
                    return (int) ZRuntime.longOf(cmp, "sort 比较结果");
                });
            } else {
                copy.sort((x, y) -> {
                    if (ZRuntime.isNumber(x) && ZRuntime.isNumber(y)) {
                        return Double.compare(ZRuntime.doubleOf(x, 's', l), ZRuntime.doubleOf(y, 's', l));
                    }
                    return ZRuntime.str(x).compareTo(ZRuntime.str(y));
                });
            }
            return copy;
        });
        reg("map", (i, a, l) -> {
            List<Object> list = requireList(a, l, "map()");
            List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(ZCaller.invoke(i, arg(a, 1, l), listOf(item), l));
            }
            return out;
        });
        reg("filter", (i, a, l) -> {
            List<Object> list = requireList(a, l, "filter()");
            List<Object> out = new ArrayList<>();
            for (Object item : list) {
                if (ZRuntime.truthy(ZCaller.invoke(i, arg(a, 1, l), listOf(item), l))) {
                    out.add(item);
                }
            }
            return out;
        });
        reg("reduce", (i, a, l) -> {
            List<Object> list = requireList(a, l, "reduce()");
            Object acc = arg(a, 2, l);
            for (Object item : list) {
                acc = ZCaller.invoke(i, arg(a, 1, l), listOf(acc, item), l);
            }
            return acc;
        });
        reg("range_of", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (v instanceof ZRange) {
                return ((ZRange) v).toList();
            }
            throw new ZLangException("range_of() 目标必须是 range", l);
        });

        // ---------- 字符串 ----------
        reg("upper", (i, a, l) -> stringArg(a, l).toUpperCase());
        reg("lower", (i, a, l) -> stringArg(a, l).toLowerCase());
        reg("trim", (i, a, l) -> stringArg(a, l).trim());
        reg("split", (i, a, l) -> new ArrayList<>(List.of(stringArg(a, l).split(java.util.regex.Pattern.quote(
                ZRuntime.str(arg(a, 1, l)))))));
        reg("join", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (!(v instanceof List)) {
                throw new ZLangException("join() 目标必须是 list", l);
            }
            String sep = a.size() > 1 ? ZRuntime.str(arg(a, 1, l)) : "";
            StringBuilder out = new StringBuilder();
            for (Object item : (List<?>) v) {
                if (out.length() > 0) {
                    out.append(sep);
                }
                out.append(ZRuntime.str(item));
            }
            return out.toString();
        });
        reg("replace", (i, a, l) -> stringArg(a, l).replace(
                ZRuntime.str(arg(a, 1, l)), ZRuntime.str(arg(a, 2, l))));
        reg("substring", (i, a, l) -> {
            String s = stringArg(a, l);
            int start = (int) ZRuntime.longOf(arg(a, 1, l), "substring 起点");
            int end = a.size() > 2 ? (int) ZRuntime.longOf(arg(a, 2, l), "substring 终点") : s.length();
            return s.substring(start, end);
        });
        reg("starts_with", (i, a, l) -> stringArg(a, l).startsWith(ZRuntime.str(arg(a, 1, l))));
        reg("ends_with", (i, a, l) -> stringArg(a, l).endsWith(ZRuntime.str(arg(a, 1, l))));

        // ---------- 数学 ----------
        reg("abs", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (v instanceof Double) {
                return Math.abs((Double) v);
            }
            return ZRuntime.narrow(Math.abs(ZRuntime.longOf(v, "abs()")));
        });
        reg("min", (i, a, l) -> extreme(a, l, true));
        reg("max", (i, a, l) -> extreme(a, l, false));
        reg("floor", (i, a, l) -> ZRuntime.narrow((long) Math.floor(ZRuntime.doubleOf(arg(a, 0, l), 'f', l))));
        reg("ceil", (i, a, l) -> ZRuntime.narrow((long) Math.ceil(ZRuntime.doubleOf(arg(a, 0, l), 'c', l))));
        reg("round", (i, a, l) -> ZRuntime.narrow(Math.round(ZRuntime.doubleOf(arg(a, 0, l), 'r', l))));
        reg("sqrt", (i, a, l) -> Math.sqrt(ZRuntime.doubleOf(arg(a, 0, l), 's', l)));
        reg("pow", (i, a, l) -> Math.pow(ZRuntime.doubleOf(arg(a, 0, l), 'p', l),
                ZRuntime.doubleOf(arg(a, 1, l), 'p', l)));

        // ---------- 杂项 ----------
        reg("print", (i, a, l) -> {
            StringBuilder out = new StringBuilder();
            for (int j = 0; j < a.size(); j++) {
                if (j > 0) {
                    out.append(' ');
                }
                out.append(ZRuntime.display(a.get(j)));
            }
            i.output(out.toString(), l);
            return null;
        });
        reg("now", (i, a, l) -> System.currentTimeMillis());

        // ---------- 三 DSL 融合：SQL 查询 / 对象整形 ----------
        reg("query", (i, a, l) -> ZEngine.query(i, a, l));
        // 内嵌 SQL 语句（编译期由 ZHandler.compileSql 生成的隐藏入口，操作脚本表变量）
        reg("__zlang_sql__", (i, a, l) -> ZEngine.nativeSql(i, a, l));
        reg("shape", (i, a, l) -> ZEngine.shape(i, a, l));

        // ---------- 对象整形原生算子（委托 ZShapeEngine，字符串槽位为表达式，lambda 槽位由 ZEngine 桥接） ----------
        reg("select", (i, a, l) -> {
            Map<String, Object> spec = spec("select");
            if (a.size() > 1) {
                spec.put("fields", a.get(1));
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("where", (i, a, l) -> {
            Map<String, Object> spec = spec("where");
            spec.put("expr", arg(a, 1, l));
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("order", (i, a, l) -> {
            Map<String, Object> spec = spec("order");
            Object by = a.size() > 2 ? new ArrayList<>(a.subList(1, a.size())) : a.get(1);
            spec.put("by", by);
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("limit", (i, a, l) -> {
            Map<String, Object> spec = spec("limit");
            spec.put("n", arg(a, 1, l));
            if (a.size() > 2) {
                spec.put("offset", a.get(2));
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("one", (i, a, l) -> {
            Map<String, Object> spec = spec("one");
            if (a.size() > 1) {
                spec.put("index", a.get(1));
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("group", (i, a, l) -> {
            Map<String, Object> spec = spec("group");
            if (a.size() > 1 && a.get(1) != null) {
                spec.put("by", a.get(1));
            }
            if (a.size() > 2 && a.get(2) != null) {
                spec.put("agg", requireSpecMap(a.get(2), "group 的 agg", l));
            }
            if (a.size() > 3 && a.get(3) != null) {
                mergeExtras(spec, requireSpecMap(a.get(3), "group 的 opts", l));
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("fold", (i, a, l) -> {
            Map<String, Object> spec = spec("fold");
            if (a.size() > 1 && a.get(1) != null) {
                spec.put("agg", requireSpecMap(a.get(1), "fold 的 agg", l));
            }
            if (a.size() > 2 && a.get(2) != null) {
                mergeExtras(spec, requireSpecMap(a.get(2), "fold 的 opts", l));
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("keyBy", (i, a, l) -> {
            Map<String, Object> spec = spec("keyBy");
            spec.put("key", arg(a, 1, l));
            if (a.size() > 2 && a.get(2) != null) {
                spec.put("into", a.get(2));
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("tree", (i, a, l) -> {
            Map<String, Object> spec = spec("tree");
            if (a.size() == 2 && a.get(1) instanceof Map) {
                mergeExtras(spec, requireSpecMap(a.get(1), "tree 的配置", l));
            } else {
                spec.put("id", arg(a, 1, l));
                spec.put("parent", arg(a, 2, l));
                if (a.size() > 3 && a.get(3) != null) {
                    spec.put("children", a.get(3));
                }
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("pivot", (i, a, l) -> {
            Map<String, Object> spec = spec("pivot");
            if (a.size() == 2 && a.get(1) instanceof Map) {
                mergeExtras(spec, requireSpecMap(a.get(1), "pivot 的配置", l));
            } else {
                if (a.size() > 1 && a.get(1) != null) {
                    spec.put("by", a.get(1));
                }
                spec.put("on", arg(a, 2, l));
                if (a.size() > 3 && a.get(3) != null) {
                    spec.put("value", a.get(3));
                }
                if (a.size() > 4 && a.get(4) != null) {
                    spec.put("agg", a.get(4));
                }
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("unpivot", (i, a, l) -> {
            Map<String, Object> spec = spec("unpivot");
            if (a.size() == 2 && a.get(1) instanceof Map) {
                mergeExtras(spec, requireSpecMap(a.get(1), "unpivot 的配置", l));
            } else {
                if (a.size() > 1 && a.get(1) != null) {
                    spec.put("cols", a.get(1));
                }
                if (a.size() > 2 && a.get(2) != null) {
                    spec.put("keep", a.get(2));
                }
                if (a.size() > 3 && a.get(3) != null) {
                    spec.put("as", a.get(3));
                }
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("get", (i, a, l) -> {
            Map<String, Object> spec = spec("get");
            spec.put("path", arg(a, 1, l));
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });
        reg("set", (i, a, l) -> {
            Map<String, Object> spec = spec("set");
            spec.put("path", arg(a, 1, l));
            Object value = arg(a, 2, l);
            if (value instanceof ZClosure) {
                spec.put("expr", value);
            } else {
                spec.put("value", value);
            }
            return ZEngine.shapeNative(i, spec, arg(a, 0, l), l);
        });

        // ---------- 对象整形原生聚合（与 Aggregates 语义一致：忽略 null、可选 distinct、整型 SUM 返回整数） ----------
        reg("sum", (i, a, l) -> aggregate(i, a, l, "SUM"));
        reg("avg", (i, a, l) -> aggregate(i, a, l, "AVG"));
        reg("count", (i, a, l) -> {
            if (a.size() == 1) {
                Object rows = arg(a, 0, l);
                if (rows instanceof List) {
                    return ZRuntime.narrow(((List<?>) rows).size());
                }
                if (rows instanceof Map) {
                    return ZRuntime.narrow(((Map<?, ?>) rows).size());
                }
                throw ZLangException.of("E_TYPE", "count() 需要 list 或 map，实际 " + ZRuntime.typeName(rows), l);
            }
            List<Object> values = aggValues(i, arg(a, 0, l), a.get(1), l);
            if (a.size() > 2 && ZRuntime.truthy(a.get(2))) {
                values = dedupe(values);
            }
            return ZRuntime.narrow(values.size());
        });
        reg("count_distinct", (i, a, l) -> {
            Object selector = a.size() > 1 ? a.get(1) : null;
            List<Object> values = dedupe(aggValues(i, arg(a, 0, l), selector, l));
            return ZRuntime.narrow(values.size());
        });
        reg("first", (i, a, l) -> aggregate(i, a, l, "FIRST"));
        reg("last", (i, a, l) -> aggregate(i, a, l, "LAST"));
        reg("distinct", (i, a, l) -> {
            Object input = arg(a, 0, l);
            if (a.size() > 1 && a.get(1) != null) {
                return new ArrayList<>(dedupe(aggValues(i, input, a.get(1), l)));
            }
            if (!(input instanceof List)) {
                throw ZLangException.of("E_TYPE", "distinct() 需要 list，实际 " + ZRuntime.typeName(input), l);
            }
            Set<String> seen = new LinkedHashSet<>();
            List<Object> out = new ArrayList<>();
            for (Object item : (List<?>) input) {
                if (seen.add(aggKey(item))) {
                    out.add(item);
                }
            }
            return out;
        });
    }

    private static Map<String, Object> spec(String op) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("op", op);
        return spec;
    }

    private static Map<String, Object> requireSpecMap(Object v, String what, int line) {
        if (!(v instanceof Map)) {
            throw ZLangException.of("E_TYPE", what + " 必须是 map，实际 " + ZRuntime.typeName(v), line);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) v).entrySet()) {
            out.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return out;
    }

    private static void mergeExtras(Map<String, Object> spec, Map<String, Object> extras) {
        for (Map.Entry<String, Object> entry : extras.entrySet()) {
            if (!"op".equals(entry.getKey())) {
                spec.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private static Object aggregate(ZCaller caller, List<Object> a, int line, String name) {
        Object rows = arg(a, 0, line);
        Object selector = a.size() > 1 ? a.get(1) : null;
        boolean distinct = a.size() > 2 && ZRuntime.truthy(a.get(2));
        List<Object> values = aggValues(caller, rows, selector, line);
        if (distinct) {
            values = dedupe(values);
        }
        switch (name) {
            case "FIRST":
                return values.isEmpty() ? null : values.get(0);
            case "LAST":
                return values.isEmpty() ? null : values.get(values.size() - 1);
            case "SUM": {
                double sum = 0d;
                boolean integral = true;
                for (Object v : values) {
                    sum += aggNumber(v, line);
                    integral &= aggIntegral(v);
                }
                return integral ? ZRuntime.narrow((long) sum) : (Object) sum;
            }
            case "AVG": {
                if (values.isEmpty()) {
                    return null;
                }
                double sum = 0d;
                for (Object v : values) {
                    sum += aggNumber(v, line);
                }
                return sum / values.size();
            }
            default:
                throw new ZLangException("未知聚合: " + name, line);
        }
    }

    /** 取聚合值序列：selector 为字段/点路径字符串或接收当前行的 lambda；null 表示直接聚合 list 元素；忽略 null */
    private static List<Object> aggValues(ZCaller caller, Object rowsArg, Object selector, int line) {
        if (rowsArg instanceof Map && selector == null) {
            throw ZLangException.of("E_TYPE", "聚合需要 list 输入，实际 " + ZRuntime.typeName(rowsArg), line);
        }
        if (!(rowsArg instanceof List)) {
            throw ZLangException.of("E_TYPE", "聚合需要 list 输入，实际 " + ZRuntime.typeName(rowsArg), line);
        }
        if (selector != null && !(selector instanceof String) && !(selector instanceof ZClosure)) {
            throw ZLangException.of("E_TYPE", "聚合选择器必须是字段名或 lambda，实际 "
                    + ZRuntime.typeName(selector), line);
        }
        List<?> rows = (List<?>) rowsArg;
        List<Object> values = new ArrayList<>(rows.size());
        for (Object row : rows) {
            Object v;
            if (selector == null) {
                v = row;
            } else if (selector instanceof ZClosure) {
                v = caller.call(selector, listOf(row), line);
            } else {
                v = pathValue(row, (String) selector);
            }
            v = ZRuntime.adapt(v);
            if (v != null) {
                values.add(v);
            }
        }
        return values;
    }

    private static List<Object> dedupe(List<Object> values) {
        Set<String> seen = new LinkedHashSet<>();
        List<Object> out = new ArrayList<>(values.size());
        for (Object v : values) {
            if (seen.add(aggKey(v))) {
                out.add(v);
            }
        }
        return out;
    }

    /** 与 shape.Values.key 一致：同值 Long/Integer/Double 归到同一键 */
    private static String aggKey(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d)) {
                return String.valueOf((long) d);
            }
        }
        return String.valueOf(v);
    }

    private static double aggNumber(Object v, int line) {
        if (!(v instanceof Number)) {
            throw ZLangException.of("E_TYPE", "聚合只接受数值列, 实际拿到 " + ZRuntime.typeName(v) + ": " + v, line);
        }
        return ((Number) v).doubleValue();
    }

    private static boolean aggIntegral(Object v) {
        if (v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte) {
            return true;
        }
        if (v instanceof java.math.BigDecimal) {
            return ((java.math.BigDecimal) v).scale() <= 0;
        }
        double d = ((Number) v).doubleValue();
        return d == Math.floor(d) && !Double.isInfinite(d);
    }

    private static Object pathValue(Object root, String path) {
        if (path == null || path.isEmpty()) {
            return root;
        }
        Object current = root;
        for (String seg : path.split("\\.")) {
            if (current == null) {
                return null;
            }
            if (current instanceof Map) {
                current = ((Map<?, ?>) current).get(seg);
            } else if (current instanceof List) {
                List<?> list = (List<?>) current;
                int index;
                try {
                    index = Integer.parseInt(seg);
                } catch (NumberFormatException e) {
                    return null;
                }
                if (index < 0 || index >= list.size()) {
                    return null;
                }
                current = list.get(index);
            } else {
                return null;
            }
        }
        return current;
    }

    private static void reg(String name, Builtin builtin) {
        REGISTRY.put(name, builtin);
    }

    public static Builtin lookup(String name) {
        return name == null ? null : REGISTRY.get(name);
    }

    public static Object apply(Builtin builtin, ZCaller caller, List<Object> args, int line) {
        return builtin.apply(caller, args, line);
    }

    private static Object extreme(List<Object> args, int line, boolean min) {
        if (args.size() == 1 && args.get(0) instanceof List) {
            args = new ArrayList<>((List<?>) args.get(0));
        }
        if (args.isEmpty()) {
            throw new ZLangException(min ? "min() 至少要一个参数" : "max() 至少要一个参数", line);
        }
        Object best = args.get(0);
        for (int i = 1; i < args.size(); i++) {
            double a = ZRuntime.doubleOf(best, 'x', line);
            double b = ZRuntime.doubleOf(args.get(i), 'x', line);
            if (min ? b < a : b > a) {
                best = args.get(i);
            }
        }
        return best;
    }

    private static Object arg(List<Object> args, int index, int line) {
        if (index >= args.size()) {
            throw new ZLangException("缺少第 " + (index + 1) + " 个参数", line);
        }
        return args.get(index);
    }

    private static String stringArg(List<Object> args, int line) {
        Object v = arg(args, 0, line);
        if (!(v instanceof String)) {
            throw new ZLangException("期望 string，实际 " + ZRuntime.typeName(v), line);
        }
        return (String) v;
    }

    private static List<Object> requireList(List<Object> args, int line, String name) {
        Object v = arg(args, 0, line);
        if (!(v instanceof List)) {
            throw new ZLangException(name + " 目标必须是 list", line);
        }
        return (List<Object>) v;
    }

    private static Map<?, ?> requireMap(List<Object> args, int line) {
        Object v = arg(args, 0, line);
        if (!(v instanceof Map)) {
            throw new ZLangException("目标必须是 map", line);
        }
        return (Map<?, ?>) v;
    }

    private static List<Object> listOf(Object... items) {
        List<Object> list = new ArrayList<>(items.length);
        Collections.addAll(list, items);
        return list;
    }


}
