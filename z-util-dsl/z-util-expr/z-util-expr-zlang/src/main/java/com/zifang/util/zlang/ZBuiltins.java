package com.zifang.util.zlang;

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
    interface Builtin {
        Object apply(ZInterpreter interp, List<Object> args, int line);
    }

    private static final Map<String, Builtin> REGISTRY = new HashMap<>();

    private ZBuiltins() {
    }

    static {
        // ---------- 类型 ----------
        reg("type", (i, a, l) -> ZInterpreter.typeName(arg(a, 0, l)));
        reg("str", (i, a, l) -> ZInterpreter.str(arg(a, 0, l)));
        reg("num", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (ZInterpreter.isNumber(v)) {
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
                return ZInterpreter.narrow((long) Math.floor((Double) v));
            }
            return ZInterpreter.narrow(ZInterpreter.longOf(v, "int()"));
        });
        reg("bool", (i, a, l) -> ZInterpreter.truthy(arg(a, 0, l)));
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
            if (v instanceof ZInterpreter.ZRange) {
                return ZInterpreter.narrow(((ZInterpreter.ZRange) v).size());
            }
            throw new ZLangException("len() 不支持 " + ZInterpreter.typeName(v), l);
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
                return ((String) c).contains(ZInterpreter.str(v));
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
                return ((String) c).indexOf(ZInterpreter.str(v));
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
                    Object cmp = ZInterpreter.callFn(i, a.get(1), listOf(x, y), l);
                    return (int) ZInterpreter.longOf(cmp, "sort 比较结果");
                });
            } else {
                copy.sort((x, y) -> {
                    if (ZInterpreter.isNumber(x) && ZInterpreter.isNumber(y)) {
                        return Double.compare(ZInterpreter.doubleOf(x, 's', l), ZInterpreter.doubleOf(y, 's', l));
                    }
                    return ZInterpreter.str(x).compareTo(ZInterpreter.str(y));
                });
            }
            return copy;
        });
        reg("map", (i, a, l) -> {
            List<Object> list = requireList(a, l, "map()");
            List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(ZInterpreter.callFn(i, arg(a, 1, l), listOf(item), l));
            }
            return out;
        });
        reg("filter", (i, a, l) -> {
            List<Object> list = requireList(a, l, "filter()");
            List<Object> out = new ArrayList<>();
            for (Object item : list) {
                if (ZInterpreter.truthy(ZInterpreter.callFn(i, arg(a, 1, l), listOf(item), l))) {
                    out.add(item);
                }
            }
            return out;
        });
        reg("reduce", (i, a, l) -> {
            List<Object> list = requireList(a, l, "reduce()");
            Object acc = arg(a, 2, l);
            for (Object item : list) {
                acc = ZInterpreter.callFn(i, arg(a, 1, l), listOf(acc, item), l);
            }
            return acc;
        });
        reg("range_of", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (v instanceof ZInterpreter.ZRange) {
                return ((ZInterpreter.ZRange) v).toList();
            }
            throw new ZLangException("range_of() 目标必须是 range", l);
        });

        // ---------- 字符串 ----------
        reg("upper", (i, a, l) -> stringArg(a, l).toUpperCase());
        reg("lower", (i, a, l) -> stringArg(a, l).toLowerCase());
        reg("trim", (i, a, l) -> stringArg(a, l).trim());
        reg("split", (i, a, l) -> new ArrayList<>(List.of(stringArg(a, l).split(java.util.regex.Pattern.quote(
                ZInterpreter.str(arg(a, 1, l)))))));
        reg("join", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (!(v instanceof List)) {
                throw new ZLangException("join() 目标必须是 list", l);
            }
            String sep = a.size() > 1 ? ZInterpreter.str(arg(a, 1, l)) : "";
            StringBuilder out = new StringBuilder();
            for (Object item : (List<?>) v) {
                if (out.length() > 0) {
                    out.append(sep);
                }
                out.append(ZInterpreter.str(item));
            }
            return out.toString();
        });
        reg("replace", (i, a, l) -> stringArg(a, l).replace(
                ZInterpreter.str(arg(a, 1, l)), ZInterpreter.str(arg(a, 2, l))));
        reg("substring", (i, a, l) -> {
            String s = stringArg(a, l);
            int start = (int) ZInterpreter.longOf(arg(a, 1, l), "substring 起点");
            int end = a.size() > 2 ? (int) ZInterpreter.longOf(arg(a, 2, l), "substring 终点") : s.length();
            return s.substring(start, end);
        });
        reg("starts_with", (i, a, l) -> stringArg(a, l).startsWith(ZInterpreter.str(arg(a, 1, l))));
        reg("ends_with", (i, a, l) -> stringArg(a, l).endsWith(ZInterpreter.str(arg(a, 1, l))));

        // ---------- 数学 ----------
        reg("abs", (i, a, l) -> {
            Object v = arg(a, 0, l);
            if (v instanceof Double) {
                return Math.abs((Double) v);
            }
            return ZInterpreter.narrow(Math.abs(ZInterpreter.longOf(v, "abs()")));
        });
        reg("min", (i, a, l) -> extreme(a, l, true));
        reg("max", (i, a, l) -> extreme(a, l, false));
        reg("floor", (i, a, l) -> ZInterpreter.narrow((long) Math.floor(ZInterpreter.doubleOf(arg(a, 0, l), 'f', l))));
        reg("ceil", (i, a, l) -> ZInterpreter.narrow((long) Math.ceil(ZInterpreter.doubleOf(arg(a, 0, l), 'c', l))));
        reg("round", (i, a, l) -> ZInterpreter.narrow(Math.round(ZInterpreter.doubleOf(arg(a, 0, l), 'r', l))));
        reg("sqrt", (i, a, l) -> Math.sqrt(ZInterpreter.doubleOf(arg(a, 0, l), 's', l)));
        reg("pow", (i, a, l) -> Math.pow(ZInterpreter.doubleOf(arg(a, 0, l), 'p', l),
                ZInterpreter.doubleOf(arg(a, 1, l), 'p', l)));

        // ---------- 杂项 ----------
        reg("print", (i, a, l) -> {
            StringBuilder out = new StringBuilder();
            for (int j = 0; j < a.size(); j++) {
                if (j > 0) {
                    out.append(' ');
                }
                out.append(ZInterpreter.display(a.get(j)));
            }
            System.out.println(out);
            return null;
        });
        reg("now", (i, a, l) -> System.currentTimeMillis());
    }

    private static void reg(String name, Builtin builtin) {
        REGISTRY.put(name, builtin);
    }

    static Builtin lookup(String name) {
        return name == null ? null : REGISTRY.get(name);
    }

    static Object apply(Builtin builtin, ZInterpreter interp, List<Object> args, int line) {
        return builtin.apply(interp, args, line);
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
            double a = ZInterpreter.doubleOf(best, 'x', line);
            double b = ZInterpreter.doubleOf(args.get(i), 'x', line);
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
            throw new ZLangException("期望 string，实际 " + ZInterpreter.typeName(v), line);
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
