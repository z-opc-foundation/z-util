package com.zifang.util.zlang;

import com.zifang.util.zlang.vm.ZCaller;
import com.zifang.util.zlang.vm.ZRange;
import com.zifang.util.zlang.vm.ZRuntime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ZScript 内置函数表（白名单）
 * <p>
 * 类型：type/str/num/int/bool/isnull；集合：len/push/pop/keys/values/contains/
 * index_of/reverse/sort/map/filter/reduce/range_of；字符串：upper/lower/trim/
 * split/join/replace/substring/starts_with/ends_with/index_of_str；数学：
 * abs/min/max/floor/ceil/round/sqrt/pow；杂项：print/now。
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
            System.out.println(out);
            return null;
        });
        reg("now", (i, a, l) -> System.currentTimeMillis());

        // ---------- 三 DSL 融合：SQL 查询 / 对象整形 ----------
        reg("query", (i, a, l) -> ZEngine.query(i, a, l));
        reg("shape", (i, a, l) -> ZEngine.shape(i, a, l));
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
