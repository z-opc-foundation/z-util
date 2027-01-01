package com.zifang.util.zlang;

import com.zifang.util.expr.el.ElEvaluator;
import com.zifang.util.expr.obj.ObjEngine;
import com.zifang.util.expr.obj.ObjFunction;
import com.zifang.util.expr.obj.TableSource;
import com.zifang.util.expr.sql.engine.VirtualTableEngine;
import com.zifang.util.zlang.vm.ZCaller;
import com.zifang.util.zlang.vm.ZClosure;
import com.zifang.util.zlang.vm.ZRuntime;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 三 DSL 融合桥：把 EL / SQL / OBJ 收进 ZScript 的运行时。
 * <p>
 * 融合口径：EL 的表达式即 ZScript 原生表达式与 {@code ->} lambda；
 * SQL 变为内置函数 {@code query(sql, tables?)}（内存虚拟表引擎）；
 * OBJ 变为内置函数 {@code shape(spec, input?, tables?)}，spec 里原本写 EL 原文的槽位
 * （select.fields / where.expr / order.by / group.by / group.agg / keyBy.key / tree.id /
 * pivot.on / set.expr / 模板槽位）现在可以直接放 ZScript lambda，由本类包装成
 * {@link ObjFunction} 注入 {@link ObjEngine}；字符串 EL 槽位保持兼容。
 * <p>
 * 结果统一收敛进 ZScript 值模型（Long→int/long 窄化、BigDecimal→double 或整数、数组→list），
 * 这样 shape / query 的返回值可以直接参与脚本里的算术与比较。
 */
public final class ZEngine {

    private ZEngine() {
    }

    /**
     * {@code query(sql)} / {@code query(sql, tables)}：在内存虚拟表上执行 SQL。
     * tables 为「表名 → 行数组」的 map；缺省为空库（可执行不依赖表的 SELECT）。
     */
    public static Object query(ZCaller caller, List<Object> args, int line) {
        if (args.isEmpty() || args.get(0) == null) {
            throw new ZLangException("query(sql, tables?) 缺少 sql 参数", line);
        }
        Object sqlArg = args.get(0);
        if (!(sqlArg instanceof String)) {
            throw new ZLangException("query 的 sql 必须是 string，实际 " + ZRuntime.typeName(sqlArg), line);
        }
        VirtualTableEngine engine = new VirtualTableEngine();
        if (args.size() > 1 && args.get(1) != null) {
            for (Map.Entry<String, List<Map<String, Object>>> entry
                    : tablesOf(args.get(1), "query", line).entrySet()) {
                // tablesOf 每次调用都产出全新行 Map（独占），直接交给虚拟表接管，不再逐行拷贝第二遍
                engine.registerOwned(entry.getKey(), entry.getValue());
            }
        }
        try {
            return adapt(engine.query((String) sqlArg));
        } catch (RuntimeException e) {
            throw new ZLangException("query 执行失败: " + e.getMessage(), line, e);
        }
    }

    /**
     * {@code shape(spec)} / {@code shape(spec, input)} / {@code shape(spec, input, tables)}：
     * 执行对象整形程序。spec 槽位里的 ZScript 闭包按槽位语义接收当前行 / 组内行数组 / 模板上下文；
     * tables 供 from.table 与 from.sql 取数。
     */
    public static Object shape(ZCaller caller, List<Object> args, int line) {
        if (args.isEmpty()) {
            throw new ZLangException("shape(spec, input?, tables?) 缺少 spec 参数", line);
        }
        Object spec = args.get(0);
        Object input = args.size() > 1 ? args.get(1) : null;
        TableSource source = TableSource.none();
        if (args.size() > 2 && args.get(2) != null) {
            // tablesOf 产出的行由本次调用独占；TableSource 延迟建 SQL 引擎，只用 from.table 时零额外拷贝
            source = TableSource.ofOwned(tablesOf(args.get(2), "shape", line));
        }
        ObjEngine engine = new ObjEngine(source, v -> v instanceof ZClosure
                ? closure(caller, (ZClosure) v, line) : null,
                new ElEvaluator(caller == null || caller.hostAllowed()));
        try {
            return adapt(engine.shape(spec, input));
        } catch (ZLangException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ZLangException("shape 执行失败: " + e.getMessage(), line, e);
        }
    }

    /**
     * 原生整形算子的统一入口：{@code select/where/order/...} 内置函数在 ZBuiltins 里把参数
     * 组装成 OBJ spec，直接交给同一个 {@link ObjEngine} 执行，语义与 {@code shape()} 完全一致。
     */
    public static Object shapeNative(ZCaller caller, Object spec, Object input, int line) {
        ObjEngine engine = new ObjEngine(TableSource.none(), v -> v instanceof ZClosure
                ? closure(caller, (ZClosure) v, line) : null,
                new ElEvaluator(caller == null || caller.hostAllowed()));
        try {
            return adapt(engine.shape(spec, input));
        } catch (ZLangException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ZLangException("shape 执行失败: " + e.getMessage(), line, e);
        }
    }

    /**
     * ZScript 闭包 → 槽位函数：0 参闭包不收上下文，1 参收当前行 / 行数组 / 模板上下文。
     * 上下文先经 {@link #adapt} 收敛进值模型——from.sql 里 AVG 之类的 BigDecimal 若漏进来，
     * 脚本里的算术与比较会因为不认它而出错或静默判 false。
     */
    private static ObjFunction closure(ZCaller caller, ZClosure closure, int line) {
        int arity = closure.proto.params == null ? 0 : closure.proto.params.size();
        if (arity > 1) {
            // 槽位调用只传 1 个上下文，多参 lambda 在 VM 层才会报「期望 N 个参数，实际 1 个」；
            // 提前在包装处报错并点明槽位 lambda 的参数上限，避免用户对着匿名函数的报错不明所以
            throw ZLangException.of("E_ARG_COUNT", "函数 " + closure.proto.name + " 期望 " + arity
                    + " 个参数，实际 1 个（槽位 lambda 最多 1 参：只接收当前行 / 组内行数组 / 模板上下文）", line);
        }
        return input -> {
            List<Object> callArgs = arity == 0 ? Collections.emptyList()
                    : Collections.singletonList(adapt(input));
            return caller.call(closure, callArgs, line);
        };
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<Map<String, Object>>> tablesOf(Object arg, String fn, int line) {
        if (!(arg instanceof Map)) {
            throw new ZLangException(fn + " 的 tables 必须是 map（表名 → 行数组），实际 "
                    + ZRuntime.typeName(arg), line);
        }
        Map<String, List<Map<String, Object>>> out = new LinkedHashMap<>();
        for (Map.Entry<Object, Object> table : ((Map<Object, Object>) arg).entrySet()) {
            String name = String.valueOf(table.getKey());
            Object rowsArg = table.getValue();
            if (rowsArg == null) {
                out.put(name, new ArrayList<>());
                continue;
            }
            if (!(rowsArg instanceof List)) {
                throw new ZLangException(fn + " 的 tables 里表 \"" + name + "\" 必须是行数组（list），实际 "
                        + ZRuntime.typeName(rowsArg), line);
            }
            List<?> rows = (List<?>) rowsArg;
            List<Map<String, Object>> converted = new ArrayList<>(rows.size());
            for (int i = 0; i < rows.size(); i++) {
                Object row = rows.get(i);
                if (!(row instanceof Map)) {
                    throw new ZLangException(fn + " 的 tables 里表 \"" + name + "\" 第 " + i
                            + " 行不是对象，实际 " + ZRuntime.typeName(row), line);
                }
                Map<String, Object> copy = new LinkedHashMap<>();
                for (Map.Entry<Object, Object> cell : ((Map<Object, Object>) row).entrySet()) {
                    copy.put(String.valueOf(cell.getKey()), cell.getValue());
                }
                converted.add(copy);
            }
            out.put(name, converted);
        }
        return out;
    }

    /** 宿主引擎结果 → ZScript 值模型：递归收敛数字/数组，使产出可直接参与脚本运算 */
    @SuppressWarnings("unchecked")
    static Object adapt(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Map) {
            Map<Object, Object> out = new LinkedHashMap<>();
            for (Map.Entry<Object, Object> entry : ((Map<Object, Object>) v).entrySet()) {
                out.put(entry.getKey(), adapt(entry.getValue()));
            }
            return out;
        }
        if (v instanceof List) {
            List<Object> out = new ArrayList<>(((List<?>) v).size());
            for (Object item : (List<?>) v) {
                out.add(adapt(item));
            }
            return out;
        }
        if (v instanceof BigDecimal) {
            BigDecimal bd = (BigDecimal) v;
            if (bd.scale() <= 0) {
                try {
                    return ZRuntime.narrow(bd.longValueExact());
                } catch (ArithmeticException ignored) {
                    return bd.doubleValue();
                }
            }
            return bd.doubleValue();
        }
        if (v instanceof Long) {
            return ZRuntime.narrow((Long) v);
        }
        if (v instanceof Short || v instanceof Byte) {
            return ((Number) v).intValue();
        }
        if (v instanceof Float) {
            return ((Float) v).doubleValue();
        }
        if (v instanceof Object[]) {
            Object[] array = (Object[]) v;
            List<Object> out = new ArrayList<>(array.length);
            for (Object item : array) {
                out.add(adapt(item));
            }
            return out;
        }
        return v;
    }
}
