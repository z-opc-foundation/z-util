package com.zifang.util.zlang;

import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.opt.ZOptimizer;
import com.zifang.util.zlang.vm.ZClosure;
import com.zifang.util.zlang.vm.ZDebugFrame;
import com.zifang.util.zlang.vm.ZDebugSession;
import com.zifang.util.zlang.vm.ZSession;
import com.zifang.util.zlang.vm.ZVm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ZScript 门面：自研脚本语言（根级模块 z-util-expr，零第三方依赖）
 * <p>
 * 管线：G4 词法（ZlangLexer.g4 + DynamicLexer）→ G4 语法（ZlangParser.g4 + G4TreeParser）
 * → ZHandler 枚举逐语法点产 ZOpcode 执行码 → ZOptimizer 多趟优化 → ZVm 栈式执行。
 * 语言特性：动态类型；算术/比较/逻辑/三目；if/elif/else、while、for-in；
 * 具名与匿名函数（一等值，闭包捕获词法作用域）；list/map/range 字面量；
 * 花括号/美元花括号字符串插值；Elvis、安全导航、方法式内置调用；
 * 语法糖：{@code ??} 空合并、{@code **} 幂、{@code +=}-{@code %=} 复合赋值、
 * {@code and/or/not} 关键字、{@code ->} lambda、{@code in} 成员判定；
 * Java 对象绑定后的属性访问与方法调用；try/catch/finally、throw、switch/case/default、
 * import 模块、执行预算（maxSteps/maxDepth/timeoutMillis）；60 个内置函数白名单
 * （含对象整形原生算子 select/where/order/limit/one/group/fold/keyBy/tree/pivot/unpivot/get/set
 * 与聚合 sum/avg/count/count_distinct/first/last/distinct）。
 * <p>
 * 闭包语义（注意）：lambda 按变量槽捕获词法作用域（同 JS {@code var}/Python），
 * 不做每次迭代新绑定——循环里 {@code fns.push(() -> i)} 收集到的闭包共享同一个 {@code i}，
 * 循环结束后统一看到末值；需要快照值时在循环体内赋给局部变量再捕获。
 * <p>
 * 用法：
 * <pre>
 * ZLang lang = ZLang.create().bind("name", "zifang");
 * Object v = lang.eval("greeting = \"hi {name}\"; len(greeting)");
 * lang.call("main");
 * </pre>
 * 安全边界：脚本只能访问绑定变量与内置白名单，无 IO/反射类加载面；
 * 方法调用仅限被绑定对象的公开访问器。
 * <p>
 * 调试：{@link #breakpoint(int)} / {@link #breakpoint(String, int)} 注册断点，
 * {@link #onBreak(ZVm.DebugHook)} 命中回调（可读当前帧行号、函数名、作用域变量、调用栈、单步）。
 */
public class ZLang {

    private final Map<String, Object> bindings;
    private final Map<String, String> modules = new java.util.LinkedHashMap<>();
    private final Map<String, String> moduleSourceNames = new java.util.LinkedHashMap<>();
    private ZChunk program;
    private ZVm vm;
    private ZSession lastSession;

    private long maxSteps = 0;
    private int maxDepth = 512;
    private long timeoutMillis = 0;
    private String entryFunction;
    private List<Object> entryArgs = java.util.Collections.emptyList();

    private ZLang(Map<String, Object> bindings) {
        this.bindings = bindings;
    }

    public static ZLang create() {
        return new ZLang(new HashMap<>());
    }

    public static ZLang of(Map<String, Object> bindings) {
        return new ZLang(bindings == null ? new HashMap<>() : bindings);
    }

    /** 一站式：缺省绑定与默认引擎下直接编译并执行一段脚本（简单场景快捷入口） */
    public static Object runSource(String source) {
        return ZLang.create().eval(source);
    }

    /** 绑定变量（Java 对象/集合/标量均可，脚本内以名字访问） */
    public ZLang bind(String name, Object value) {
        bindings.put(name, value);
        return this;
    }

    /**
     * 注册脚本模块（供 {@code import 名字 [as 别名]} 或 {@code import { a, b as c } from 名字} 使用）。
     * 模块源码在独立作用域执行；有显式 {@code export} 时只暴露显式导出（本地/重导出/星号），
     * 否则兼容隐式导出全部顶层绑定；同一次运行内按名缓存、循环导入报错。
     */
    public ZLang module(String name, String source) {
        return module(name, source, null);
    }

    /** 注册脚本模块并附带来源脚本名（工程多脚本场景：日志/错误/断点按脚本名归属） */
    public ZLang module(String name, String source, String scriptName) {
        if (name == null || name.trim().isEmpty()) {
            throw new ZLangException("模块名不能为空");
        }
        if (source == null) {
            throw new ZLangException("模块源码不能为空: " + name);
        }
        modules.put(name, source);
        if (scriptName == null) {
            moduleSourceNames.remove(name);
        } else {
            moduleSourceNames.put(name, scriptName);
        }
        if (vm != null) {
            vm.registerModuleSourceName(name, scriptName);
        }
        return this;
    }

    /** 最大执行指令数（0 = 不限）；超限抛 E_LIMIT，脚本无法 catch 拦截 */
    public ZLang maxSteps(long maxSteps) {
        this.maxSteps = maxSteps < 0 ? 0 : maxSteps;
        if (vm != null) {
            vm.setMaxSteps(this.maxSteps);
        }
        return this;
    }

    /** 最大调用深度（0 = 不限，默认 512） */
    public ZLang maxDepth(int maxDepth) {
        this.maxDepth = maxDepth < 0 ? 0 : maxDepth;
        if (vm != null) {
            vm.setMaxDepth(this.maxDepth);
        }
        return this;
    }

    /** 最大墙钟时长（毫秒，0 = 不限） */
    public ZLang timeoutMillis(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis < 0 ? 0 : timeoutMillis;
        if (vm != null) {
            vm.setTimeoutMillis(this.timeoutMillis);
        }
        return this;
    }

    /** 编译脚本（语法错误在此抛出）；保留已注册的断点与调试回调 */
    public ZLang compile(String source) {
        return compile(source, null);
    }

    /** 编译脚本并附带来源脚本名（工程多脚本场景：错误/日志/快照带脚本归属） */
    public ZLang compile(String source, String sourceName) {
        this.program = ZCompiler.compile(source, sourceName);
        ZOptimizer.optimize(program);
        ZVm next = new ZVm(bindings, modules, moduleSourceNames);
        if (vm != null) {
            vm.copyDebugStateTo(next);
        }
        next.setMaxSteps(maxSteps).setMaxDepth(maxDepth).setTimeoutMillis(timeoutMillis);
        this.vm = next;
        return this;
    }

    /**
     * 指定编译产物执行完顶层后的入口函数（对应工程 {@code entry("脚本#函数")}）：
     * {@link #run()} 先执行顶层绑定（定义函数等），再调用该函数并返回其结果。
     * 不指定函数（或传 null）恢复为仅执行顶层脚本；参数按值传入。
     */
    public ZLang entryFunction(String functionName, Object... args) {
        if (functionName == null || functionName.trim().isEmpty()) {
            this.entryFunction = null;
            this.entryArgs = java.util.Collections.emptyList();
            return this;
        }
        this.entryFunction = functionName.trim();
        List<Object> list = new ArrayList<>();
        if (args != null) {
            list.addAll(Arrays.asList(args));
        }
        this.entryArgs = list;
        return this;
    }

    /** 当前配置的入口函数名；未指定返回 null */
    public String entryFunctionName() {
        return entryFunction;
    }

    /** 执行已编译脚本：返回顶层最后一个表达式/return 值；配置了入口函数时再调用入口函数并返回其结果 */
    public Object run() {
        requireCompiled();
        Object value = vm.run(program);
        if (entryFunction != null) {
            return call(entryFunction, entryArgs.toArray());
        }
        return value;
    }

    /** 一站式：编译并执行脚本 */
    public Object eval(String source) {
        return compile(source).run();
    }

    /** 求值单个表达式 */
    public Object evalExpression(String expression) {
        return eval(expression);
    }

    /** 调用脚本中定义的函数（须先 compile/eval 过） */
    public Object call(String functionName, Object... args) {
        requireCompiled();
        if (!vm.globalScope().has(functionName)) {
            throw new ZLangException("未定义函数: " + functionName);
        }
        Object fn = vm.globalScope().get(functionName, -1);
        if (!(fn instanceof ZClosure)) {
            throw new ZLangException("不可调用的值: " + functionName);
        }
        List<Object> argList = new ArrayList<>(Arrays.asList(args));
        vm.applyProgramCaps(program);
        return vm.callClosure((ZClosure) fn, argList, -1);
    }

    /** 已编译产物的字节码片段（调试/测试/反汇编用）；未编译返回 null */
    public ZChunk chunk() {
        return program;
    }

    /**
     * 面向 AI Agent 的机器可读程序清单（确定性 JSON）：intent、caps、函数契约、指令规模。
     * 未编译返回 null。Agent 可据此回读意图/能力/契约，无需解析源码文本。
     */
    public String manifest() {
        if (program == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\"language\":\"zscript\",\"version\":1");
        sb.append(",\"intent\":").append(quote(program.intent));
        sb.append(",\"caps\":");
        if (program.capabilities == null) {
            sb.append("null");
        } else {
            sb.append('[');
            boolean first = true;
            for (String cap : program.capabilities) {
                if (!first) {
                    sb.append(',');
                }
                sb.append(quote(cap));
                first = false;
            }
            sb.append(']');
        }
        sb.append(",\"unrestricted\":").append(program.capabilities == null);
        sb.append(",\"instructions\":").append(program.code.size());
        sb.append(",\"functions\":[");
        java.util.List<com.zifang.util.zlang.bytecode.ZFunctionProto> protos = new ArrayList<>();
        for (Object c : program.constants) {
            collectProtos(c, protos);
        }
        boolean firstFn = true;
        for (com.zifang.util.zlang.bytecode.ZFunctionProto p : protos) {
            if (!firstFn) {
                sb.append(',');
            }
            sb.append("{\"name\":").append(quote(p.name));
            sb.append(",\"params\":[");
            for (int i = 0; i < p.params.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(quote(p.params.get(i)));
            }
            sb.append("],\"arity\":").append(p.params.size());
            sb.append(",\"line\":").append(p.line);
            sb.append(",\"requires\":");
            appendStringArray(sb, p.requires);
            sb.append(",\"ensures\":");
            appendStringArray(sb, p.ensures);
            sb.append(",\"instructions\":").append(p.body.code.size());
            sb.append('}');
            firstFn = false;
        }
        sb.append("]}");
        return sb.toString();
    }

    private static void collectProtos(Object c, List<com.zifang.util.zlang.bytecode.ZFunctionProto> out) {
        if (!(c instanceof com.zifang.util.zlang.bytecode.ZFunctionProto)) {
            return;
        }
        com.zifang.util.zlang.bytecode.ZFunctionProto p =
                (com.zifang.util.zlang.bytecode.ZFunctionProto) c;
        out.add(p);
        for (Object inner : p.body.constants) {
            collectProtos(inner, out);
        }
    }

    private static void appendStringArray(StringBuilder sb, List<String> items) {
        sb.append('[');
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(quote(items.get(i)));
        }
        sb.append(']');
    }

    private static String quote(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    // ---------------------------------------------------------------- 调试面

    /** 在任意函数/主程序的指定行注册断点 */
    public ZLang breakpoint(int line) {
        ensureVm().addBreakpoint(line);
        return this;
    }

    /** 在指定函数名的指定行注册断点 */
    public ZLang breakpoint(String functionName, int line) {
        ensureVm().addBreakpoint(functionName, line);
        return this;
    }

    public ZLang clearBreakpoints() {
        ensureVm().clearBreakpoints();
        return this;
    }

    /** 断点命中回调（可读 frame.variables()/line()/function()/stackTrace()） */
    public ZLang onBreak(ZVm.DebugHook hook) {
        ensureVm().onBreak(hook);
        return this;
    }

    /** 单步回调：每条指令执行前触发 */
    public ZLang onStep(ZVm.StepHook hook) {
        ensureVm().onStep(hook);
        return this;
    }

    /** 最近一次断点命中时的帧快照（未命中过为 null） */
    public ZDebugFrame lastBreakFrame() {
        return vm == null ? null : vm.lastBreakFrame();
    }

    /** 基于当前已编译脚本创建普通执行会话（可拿到 vm()/logs()/状态/结果/导出） */
    public ZSession session() {
        requireCompiled();
        ZSession session = new ZSession(this);
        lastSession = session;
        return session;
    }

    /** 编译脚本并创建普通执行会话；调用 {@code session.run()} 或 {@code start()} 执行 */
    public ZSession session(String source) {
        compile(source);
        return session();
    }

    /**
     * 基于当前已编译脚本创建交互式调试会话（后台线程执行，断点/单步暂停后等待外部恢复）。
     * 会话断点沿用当前 VM 上已注册断点，也可通过
     * {@link ZDebugSession#addBreakpoint(com.zifang.util.zlang.vm.ZBreakpoint)} 传入带属性的断点对象。
     */
    public ZDebugSession debugSession() {
        requireCompiled();
        ZDebugSession session = new ZDebugSession(this);
        lastSession = session;
        return session;
    }

    /** 编译脚本并创建交互式调试会话（需调用 {@link ZDebugSession#start()} 启动） */
    public ZDebugSession debugSession(String source) {
        compile(source);
        return debugSession();
    }

    /** 最近一次通过 session()/debugSession() 创建的会话（未创建过为 null） */
    public ZSession lastSession() {
        return lastSession;
    }

    public ZVm vm() {
        return ensureVm();
    }

    private ZVm ensureVm() {
        if (vm == null) {
            vm = new ZVm(bindings, modules, moduleSourceNames);
            vm.setMaxSteps(maxSteps).setMaxDepth(maxDepth).setTimeoutMillis(timeoutMillis);
        }
        return vm;
    }

    private void requireCompiled() {
        if (program == null) {
            throw new ZLangException("脚本尚未编译，先调用 compile/eval");
        }
    }
}
