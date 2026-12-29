package com.zifang.util.zlang;

import com.zifang.util.zlang.ast.ZAst;
import com.zifang.util.zlang.ast.ZExpr;
import com.zifang.util.zlang.ast.ZStmt;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ZScript 解释器：树遍历求值
 * <p>
 * 值模型：null / Boolean / Integer·Long / Double / String / List / Map /
 * ZRange / ZFunction（含匿名 fn）/ 绑定进来的任意 Java 对象。
 * truthiness 口径只有 null 与 false 为假。作用域为词法链（块级），
 * return/break/continue 以轻量信号异常出栈。
 */
public class ZInterpreter {

    private final Map<String, Object> globals;
    private Env lastGlobalEnv;
    private Object lastValue;

    public ZInterpreter(Map<String, Object> bindings) {
        this.globals = bindings == null ? new LinkedHashMap<>() : bindings;
    }

    public Object run(List<ZStmt> program) {
        Env global = new Env(null);
        global.putAll(globals);
        lastGlobalEnv = global;
        lastValue = null;
        try {
            execBlock(program, global);
        } catch (ReturnSignal signal) {
            return signal.value;
        }
        return lastValue;
    }

    /** 最近一次 run 的全局环境（脚本定义的函数与全局变量可从这里取出） */
    public Env globalEnv() {
        if (lastGlobalEnv == null) {
            lastGlobalEnv = new Env(null);
            lastGlobalEnv.putAll(globals);
        }
        return lastGlobalEnv;
    }

    // ---------------------------------------------------------------- 环境

    public static final class Env {
        private final Env parent;
        private final Map<String, Object> values = new LinkedHashMap<>();

        public Env(Env parent) {
            this.parent = parent;
        }

        public Object get(String name, int line) {
            for (Env env = this; env != null; env = env.parent) {
                if (env.values.containsKey(name)) {
                    return env.values.get(name);
                }
            }
            throw new ZLangException("未定义变量: " + name, line);
        }

        /** 首次赋值即声明（lua 风格）：链上已存在则就地覆盖，否则在当前作用域定义 */
        public void assign(String name, Object value, int line) {
            for (Env env = this; env != null; env = env.parent) {
                if (env.values.containsKey(name)) {
                    env.values.put(name, value);
                    return;
                }
            }
            values.put(name, value);
        }

        public void define(String name, Object value) {
            values.put(name, value);
        }

        public void putAll(Map<String, Object> source) {
            if (source != null) {
                values.putAll(source);
            }
        }
    }

    /** 一等函数值 */
    public static final class ZFunction {
        public final String name;
        public final List<String> params;
        public final List<ZStmt> body;
        public final Env closure;

        public ZFunction(String name, List<String> params, List<ZStmt> body, Env closure) {
            this.name = name;
            this.params = params;
            this.body = body;
            this.closure = closure;
        }

        public Object call(ZInterpreter interpreter, List<Object> args, int line) {
            if (args.size() != params.size()) {
                throw new ZLangException("函数 " + name + " 期望 " + params.size()
                        + " 个参数，实际 " + args.size() + " 个", line);
            }
            Env local = new Env(closure);
            for (int i = 0; i < params.size(); i++) {
                local.define(params.get(i), args.get(i));
            }
            // 无 return 时隐式返回最后一个表达式语句的值（lua 口径）；
            // lastValue 是解释器级字段，嵌套调用按栈保存恢复
            Object saved = interpreter.lastValue;
            try {
                interpreter.execBlock(body, local);
                return interpreter.lastValue;
            } catch (ReturnSignal signal) {
                return signal.value;
            } finally {
                interpreter.lastValue = saved;
            }
        }
    }

    /** 调用一个 fn 一等值（内置高阶函数 map/filter/reduce/sort 用） */
    static Object callFn(ZInterpreter interp, Object fnValue, List<Object> args, int line) {
        if (fnValue instanceof ZFunction) {
            return ((ZFunction) fnValue).call(interp, args, line);
        }
        throw new ZLangException("期望函数值，实际 " + typeName(fnValue), line);
    }

    /** 区间值 a..b（含端点，步长 1） */
    public static final class ZRange {
        public final long from;
        public final long to;

        public ZRange(long from, long to) {
            this.from = from;
            this.to = to;
        }

        public long size() {
            return to >= from ? to - from + 1 : 0;
        }

        public List<Object> toList() {
            List<Object> list = new ArrayList<>();
            for (long v = from; v <= to; v++) {
                list.add(narrow(v));
            }
            return list;
        }
    }

    static Object narrow(long v) {
        return v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE ? (Object) (int) v : (Object) v;
    }

    static final class ReturnSignal extends RuntimeException {
        final Object value;

        ReturnSignal(Object value) {
            super(null, null, false, false);
            this.value = value;
        }
    }

    static final class BreakSignal extends RuntimeException {
        BreakSignal() {
            super(null, null, false, false);
        }
    }

    static final class ContinueSignal extends RuntimeException {
        ContinueSignal() {
            super(null, null, false, false);
        }
    }

    // ---------------------------------------------------------------- 语句执行

    void execBlock(List<ZStmt> statements, Env env) {
        for (ZStmt stmt : statements) {
            exec(stmt, env);
        }
    }

    public void exec(ZStmt stmt, Env env) {
        if (stmt instanceof ZAst.ExprStmt) {
            lastValue = eval(((ZAst.ExprStmt) stmt).expr, env);
            return;
        }
        if (stmt instanceof ZAst.Block) {
            execBlock(((ZAst.Block) stmt).statements, env);
            return;
        }
        if (stmt instanceof ZAst.Assign) {
            ZAst.Assign assign = (ZAst.Assign) stmt;
            Object value = eval(assign.value, env);
            assignTo(assign.target, value, env, assign.line);
            return;
        }
        if (stmt instanceof ZAst.If) {
            ZAst.If node = (ZAst.If) stmt;
            if (truthy(eval(node.condition, env))) {
                execBlock(node.thenBranch, env);
                return;
            }
            for (int i = 0; i < node.elifConditions.size(); i++) {
                if (truthy(eval(node.elifConditions.get(i), env))) {
                    execBlock(node.elifBranches.get(i), env);
                    return;
                }
            }
            if (node.elseBranch != null) {
                execBlock(node.elseBranch, env);
            }
            return;
        }
        if (stmt instanceof ZAst.While) {
            ZAst.While node = (ZAst.While) stmt;
            while (truthy(eval(node.condition, env))) {
                runLoopBody(node.body, env);
            }
            return;
        }
        if (stmt instanceof ZAst.ForIn) {
            ZAst.ForIn node = (ZAst.ForIn) stmt;
            Object iterable = eval(node.iterable, env);
            for (Object item : iterate(iterable, node.line)) {
                env.define(node.varName, item);
                runLoopBody(node.body, env);
            }
            return;
        }
        if (stmt instanceof ZAst.FnDecl) {
            ZAst.FnDecl node = (ZAst.FnDecl) stmt;
            env.define(node.name, new ZFunction(node.name, node.params, node.body, env));
            return;
        }
        if (stmt instanceof ZAst.Return) {
            ZAst.Return node = (ZAst.Return) stmt;
            throw new ReturnSignal(node.value == null ? null : eval(node.value, env));
        }
        if (stmt instanceof ZAst.BreakOrContinue) {
            if (((ZAst.BreakOrContinue) stmt).signal == ZAst.LoopSignal.BREAK) {
                throw new BreakSignal();
            }
            throw new ContinueSignal();
        }
        throw new ZLangException("未知语句: " + stmt.getClass().getSimpleName());
    }

    private void runLoopBody(List<ZStmt> body, Env env) {
        try {
            execBlock(body, env);
        } catch (BreakSignal ignored) {
            // 终止循环
        } catch (ContinueSignal ignored) {
            // 进入下一轮
        }
    }

    private void assignTo(ZExpr target, Object value, Env env, int line) {
        if (target instanceof ZAst.Ident) {
            env.assign(((ZAst.Ident) target).name, value, ((ZAst.Ident) target).line);
            return;
        }
        if (target instanceof ZAst.Index) {
            ZAst.Index index = (ZAst.Index) target;
            Object container = eval(index.target, env);
            Object key = eval(index.index, env);
            indexAssign(container, key, value, index.line);
            return;
        }
        if (target instanceof ZAst.Member) {
            ZAst.Member member = (ZAst.Member) target;
            Object container = eval(member.target, env);
            if (container instanceof Map) {
                ((Map<Object, Object>) container).put(member.name, value);
                return;
            }
            throw new ZLangException("只有 Map 支持成员赋值: ." + member.name, member.line);
        }
        throw new ZLangException("非法赋值目标", line);
    }

    @SuppressWarnings("unchecked")
    private void indexAssign(Object container, Object key, Object value, int line) {
        if (container instanceof List) {
            List<Object> list = (List<Object>) container;
            int i = listIndex(list, key, line);
            list.set(i, value);
            return;
        }
        if (container instanceof Map) {
            ((Map<Object, Object>) container).put(key, value);
            return;
        }
        throw new ZLangException("只有 List 与 Map 支持索引赋值", line);
    }

    // ---------------------------------------------------------------- 表达式求值

    public Object eval(ZExpr expr, Env env) {
        if (expr instanceof ZAst.Literal) {
            return ((ZAst.Literal) expr).value;
        }
        if (expr instanceof ZAst.Ident) {
            ZAst.Ident ident = (ZAst.Ident) expr;
            return env.get(ident.name, ident.line);
        }
        if (expr instanceof ZAst.InterpString) {
            return renderInterp((ZAst.InterpString) expr, env);
        }
        if (expr instanceof ZAst.ListLit) {
            ZAst.ListLit node = (ZAst.ListLit) expr;
            List<Object> list = new ArrayList<>(node.items.size());
            for (ZExpr item : node.items) {
                list.add(eval(item, env));
            }
            return list;
        }
        if (expr instanceof ZAst.MapLit) {
            ZAst.MapLit node = (ZAst.MapLit) expr;
            Map<Object, Object> map = new LinkedHashMap<>();
            for (int i = 0; i < node.keys.size(); i++) {
                map.put(eval(node.keys.get(i), env), eval(node.values.get(i), env));
            }
            return map;
        }
        if (expr instanceof ZAst.RangeLit) {
            ZAst.RangeLit node = (ZAst.RangeLit) expr;
            return new ZRange(longOf(eval(node.from, env), "区间端点"), longOf(eval(node.to, env), "区间端点"));
        }
        if (expr instanceof ZAst.FnExpr) {
            ZAst.FnExpr node = (ZAst.FnExpr) expr;
            return new ZFunction("anonymous", node.params, node.body, env);
        }
        if (expr instanceof ZAst.Unary) {
            return evalUnary((ZAst.Unary) expr, env);
        }
        if (expr instanceof ZAst.Binary) {
            return evalBinary((ZAst.Binary) expr, env);
        }
        if (expr instanceof ZAst.Ternary) {
            ZAst.Ternary node = (ZAst.Ternary) expr;
            return truthy(eval(node.condition, env)) ? eval(node.thenExpr, env) : eval(node.elseExpr, env);
        }
        if (expr instanceof ZAst.Index) {
            ZAst.Index node = (ZAst.Index) expr;
            return indexGet(eval(node.target, env), eval(node.index, env), node.line);
        }
        if (expr instanceof ZAst.Member) {
            return evalMember((ZAst.Member) expr, env);
        }
        if (expr instanceof ZAst.SafeMember) {
            return evalSafeMember((ZAst.SafeMember) expr, env);
        }
        if (expr instanceof ZAst.Call) {
            return evalCall((ZAst.Call) expr, env);
        }
        throw new ZLangException("未知表达式: " + expr.getClass().getSimpleName());
    }

    private Object renderInterp(ZAst.InterpString node, Env env) {
        StringBuilder out = new StringBuilder();
        for (Object part : node.parts) {
            if (part instanceof String) {
                out.append(part);
            } else {
                out.append(display(eval((ZExpr) part, env)));
            }
        }
        return out.toString();
    }

    private Object evalUnary(ZAst.Unary node, Env env) {
        Object value = eval(node.operand, env);
        if (node.op == com.zifang.util.zlang.token.ZTokenType.NOT) {
            return !truthy(value);
        }
        if (node.op == com.zifang.util.zlang.token.ZTokenType.MINUS) {
            if (value instanceof Integer) {
                return -((Integer) value);
            }
            if (value instanceof Long) {
                return -((Long) value);
            }
            if (value instanceof Double) {
                return -((Double) value);
            }
            throw new ZLangException("取负只支持数字，实际 " + typeName(value), node.line);
        }
        throw new ZLangException("未知一元运算", node.line);
    }

    private Object evalBinary(ZAst.Binary node, Env env) {
        com.zifang.util.zlang.token.ZTokenType op = node.op;
        if (op == com.zifang.util.zlang.token.ZTokenType.AND) {
            Object left = eval(node.left, env);
            return truthy(left) ? eval(node.right, env) : left;
        }
        if (op == com.zifang.util.zlang.token.ZTokenType.OR) {
            Object left = eval(node.left, env);
            return truthy(left) ? left : eval(node.right, env);
        }
        if (op == com.zifang.util.zlang.token.ZTokenType.ELVIS) {
            Object left = eval(node.left, env);
            return truthy(left) ? left : eval(node.right, env);
        }
        Object left = eval(node.left, env);
        Object right = eval(node.right, env);
        switch (op) {
            case PLUS:
                return add(left, right, node.line);
            case MINUS:
                return arith(left, right, node.line, '-');
            case STAR:
                return arith(left, right, node.line, '*');
            case SLASH:
                return arith(left, right, node.line, '/');
            case PERCENT:
                return arith(left, right, node.line, '%');
            case EQ:
                return valuesEqual(left, right);
            case NEQ:
                return !valuesEqual(left, right);
            case LT:
            case GT:
            case LTE:
            case GTE:
                return compare(left, right, op, node.line);
            default:
                throw new ZLangException("未知二元运算: " + op, node.line);
        }
    }

    private Object add(Object left, Object right, int line) {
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

    private Object arith(Object left, Object right, int line, char op) {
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

    private boolean compare(Object left, Object right, com.zifang.util.zlang.token.ZTokenType op, int line) {
        if (isNumber(left) && isNumber(right)) {
            double a = doubleOf(left, 'c', line);
            double b = doubleOf(right, 'c', line);
            switch (op) {
                case LT:
                    return a < b;
                case GT:
                    return a > b;
                case LTE:
                    return a <= b;
                case GTE:
                    return a >= b;
                default:
                    return false;
            }
        }
        if (left instanceof String && right instanceof String) {
            int cmp = ((String) left).compareTo((String) right);
            switch (op) {
                case LT:
                    return cmp < 0;
                case GT:
                    return cmp > 0;
                case LTE:
                    return cmp <= 0;
                case GTE:
                    return cmp >= 0;
                default:
                    return false;
            }
        }
        throw new ZLangException("比较只支持数字与字符串："
                + typeName(left) + " vs " + typeName(right), line);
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

    static long longOf(Object v, String what) {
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

    static double doubleOf(Object v, char op, int line) {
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

    @SuppressWarnings("unchecked")
    private Object indexGet(Object container, Object key, int line) {
        if (container instanceof List) {
            List<Object> list = (List<Object>) container;
            int i = listIndex(list, key, line);
            return list.get(i);
        }
        if (container instanceof Map) {
            return ((Map<Object, Object>) container).get(key);
        }
        if (container instanceof ZRange) {
            ZRange range = (ZRange) container;
            return narrow(range.from + listIndex(range.toList(), key, line));
        }
        if (container instanceof String) {
            String s = (String) container;
            int i = listIndex(s.length(), key, line);
            return String.valueOf(s.charAt(i));
        }
        throw new ZLangException("类型 " + typeName(container) + " 不支持索引访问", line);
    }

    private int listIndex(List<?> list, Object key, int line) {
        return listIndex(list.size(), key, line);
    }

    private int listIndex(int size, Object key, int line) {
        long index = longOf(key, "索引");
        if (index < 0) {
            index += size;
        }
        if (index < 0 || index >= size) {
            throw new ZLangException("索引越界: " + key + "（长度 " + size + "）", line);
        }
        return (int) index;
    }

    private Object evalMember(ZAst.Member node, Env env) {
        Object target = eval(node.target, env);
        return memberValue(target, node.name, node.line);
    }

    private Object evalSafeMember(ZAst.SafeMember node, Env env) {
        Object target = eval(node.target, env);
        if (target == null) {
            return null;
        }
        return memberValue(target, node.name, node.line);
    }

    private Object memberValue(Object target, String name, int line) {
        if (target instanceof Map) {
            return ((Map<Object, Object>) target).get(name);
        }
        if (target instanceof ZRange) {
            if ("size".equals(name)) {
                return narrow(((ZRange) target).size());
            }
        }
        // Java 对象：getter / isX 优先，public 无参方法兜底，public 字段兜底
        Object viaAccessor = readAccessor(target, name, line);
        return viaAccessor;
    }

    private Object readAccessor(Object target, String name, int line) {
        if (target == null) {
            throw new ZLangException("对 null 取成员 ." + name, line);
        }
        String[] candidates = {
                "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1),
                "is" + Character.toUpperCase(name.charAt(0)) + name.substring(1),
                name
        };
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

    private Object evalCall(ZAst.Call node, Env env) {
        if (node.callee instanceof ZAst.Member) {
            ZAst.Member member = (ZAst.Member) node.callee;
            Object receiver = eval(member.target, env);
            List<Object> args = evalArgs(node.args, env);
            // 内置类型方法式调用（舒适语法，吸收自 groovy）："abc".upper() → upper("abc")，
            // 名字命中内置函数且 receiver 为内置类型时优先；其余走 Java 反射
            ZBuiltins.Builtin builtin = ZBuiltins.lookup(member.name);
            boolean builtinReceiver = receiver instanceof String || receiver instanceof List
                    || receiver instanceof Map || receiver instanceof ZRange;
            if (builtin != null && builtinReceiver) {
                List<Object> full = new ArrayList<>(args.size() + 1);
                full.add(receiver);
                full.addAll(args);
                return ZBuiltins.apply(builtin, this, full, node.line);
            }
            return invokeJavaMethod(receiver, member.name, args, node.line);
        }
        Object callee;
        boolean builtinFallback = false;
        if (node.callee instanceof ZAst.Ident) {
            String name = ((ZAst.Ident) node.callee).name;
            try {
                callee = env.get(name, node.line);
            } catch (ZLangException e) {
                callee = name;
                builtinFallback = true;
            }
        } else {
            callee = eval(node.callee, env);
        }
        List<Object> args = evalArgs(node.args, env);
        if (callee instanceof ZFunction) {
            return ((ZFunction) callee).call(this, args, node.line);
        }
        ZBuiltins.Builtin builtin = ZBuiltins.lookup(builtinFallback ? String.valueOf(callee) : null);
        if (builtin != null) {
            return ZBuiltins.apply(builtin, this, args, node.line);
        }
        if (builtinFallback) {
            throw new ZLangException("未定义函数: " + callee, node.line);
        }
        throw new ZLangException("不可调用的值: " + typeName(callee), node.line);
    }

    private List<Object> evalArgs(List<ZExpr> args, Env env) {
        List<Object> values = new ArrayList<>(args.size());
        for (ZExpr arg : args) {
            values.add(eval(arg, env));
        }
        return values;
    }

    private Object invokeJavaMethod(Object receiver, String name, List<Object> args, int line) {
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
            } catch (Exception ignored) {
                // 尝试下一个重载
            }
        }
        throw new ZLangException("对象 " + receiver.getClass().getSimpleName()
                + " 没有匹配的方法 ." + name + "(" + args.size() + " 参数)", line);
    }

    /** 把宿主类型收敛进 ZScript 值模型（数组→List、数值窄化、char→String） */
    static Object adapt(Object v) {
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

    /** Map 迭代条目的自有包装（ getKey/getValue 公开可反射，避开 JDK 内部类 JPMS 封锁） */
    public static final class ZEntry {
        public final Object key;
        public final Object value;

        public ZEntry(Object key, Object value) {
            this.key = key;
            this.value = value;
        }

        public Object getKey() {
            return key;
        }

        public Object getValue() {
            return value;
        }
    }

    /** 迭代语义：List/ZRange/Map(产出 entry)/String(产出单字符) */
    @SuppressWarnings("unchecked")
    static Iterable<Object> iterate(Object v, int line) {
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
    static String display(Object v) {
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
        if (v instanceof ZFunction) {
            return "fn " + ((ZFunction) v).name;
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
        if (v instanceof ZFunction) {
            return "fn";
        }
        return v.getClass().getSimpleName();
    }
}
