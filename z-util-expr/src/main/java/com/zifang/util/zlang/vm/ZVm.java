package com.zifang.util.zlang.vm;

import com.zifang.util.zlang.ZBuiltins;
import com.zifang.util.zlang.ZCapabilities;
import com.zifang.util.zlang.ZCompiler;
import com.zifang.util.zlang.ZLangException;
import com.zifang.util.zlang.opt.ZOptimizer;
import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.bytecode.ZFunctionProto;
import com.zifang.util.zlang.bytecode.ZInsn;
import com.zifang.util.zlang.bytecode.ZOpcode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ZScript 栈式虚拟机：逐条执行 {@link ZOpcode} 指令。
 * <p>
 * 帧模型：每次脚本函数调用压一帧（chunk + ZScope 词法链 + 操作数栈 + lastValue）；
 * 隐式返回走 lastValue（表达式语句以 SET_LAST 更新），显式 return 走 RETURN。
 * 提供调试面：按 {@code (函数名, 行号)} 注册断点，指令边界命中时回调
 * {@link DebugHook}，可读当前帧变量/调用栈，并可注册单步回调。
 */
public final class ZVm {

    /** 断点命中回调：return true 继续执行，false 中止执行（抛 ZLangException） */
    @FunctionalInterface
    public interface DebugHook {
        boolean onBreak(ZDebugFrame frame);
    }

    /** 单步回调：每条指令执行前触发（step 模式） */
    @FunctionalInterface
    public interface StepHook {
        void onStep(ZDebugFrame frame);
    }

    /** 会话日志监听：接收脚本 print 输出与 trace 指令日志（含来源脚本） */
    @FunctionalInterface
    public interface LogListener {
        void onLog(String level, String message, int line);

        /** 带来源脚本的日志回调；默认退化为不带脚本的回调 */
        default void onLog(String level, String message, int line, String script) {
            onLog(level, message, line);
        }
    }

    private final Map<String, Object> globals;
    private final Deque<ZFrame> frames = new ArrayDeque<>();
    private ZScope lastGlobalScope;
    private ZClosure lastProgram;
    /** 当前程序声明的能力集合（null=未声明=不受限；Script 级 caps 生效） */
    private java.util.Set<String> activeCaps;
    /** 宿主注册的模块源码（模块名 → 源码），import 语句从这里解析 */
    private final Map<String, String> moduleSources;
    /** 模块来源脚本名（模块名 → 工程脚本路径；单脚本模块可缺省） */
    private final Map<String, String> moduleSourceNames;
    private final Map<String, Map<String, Object>> loadedModules = new LinkedHashMap<>();
    private final java.util.Set<String> loadingModules = new java.util.HashSet<>();

    // 资源预算（0 = 不限；默认调用深度 512 防止栈溢出，步数与时钟预算默认不限）
    private long maxSteps = 0;
    private int maxDepth = 512;
    private long timeoutMillis = 0;
    private long steps = 0;
    private long deadlineNanos = 0;

    // 表达式模式（表达式 chunk）：root 对象用于裸标识符属性解析，hostAccess 控制 bean 反射
    private Object expressionRoot;
    private boolean expressionHostAccess = true;

    // 断点：函数名（program 入口用 "<main>"）→ 行号集合；null 函数名表示任意函数
    private final Map<String, java.util.Set<Integer>> breakpoints = new LinkedHashMap<>();
    private DebugHook debugHook;
    private StepHook stepHook;
    private boolean trace;
    private ZDebugFrame lastBreakFrame;
    private volatile ZDebugSession debugSession;
    private volatile LogListener logListener;

    public ZVm(Map<String, Object> bindings) {
        this(bindings, null);
    }

    public ZVm(Map<String, Object> bindings, Map<String, String> modules) {
        this(bindings, modules, null);
    }

    public ZVm(Map<String, Object> bindings, Map<String, String> modules,
               Map<String, String> moduleSourceNames) {
        this.globals = bindings == null ? new LinkedHashMap<>() : bindings;
        this.moduleSources = modules == null ? new LinkedHashMap<>() : modules;
        this.moduleSourceNames = moduleSourceNames == null ? new LinkedHashMap<>() : moduleSourceNames;
    }

    // ---------------------------------------------------------------- 资源预算

    /** 最大执行指令数（0 = 不限）；超出抛 E_LIMIT，不可被脚本 catch 拦截 */
    public ZVm setMaxSteps(long maxSteps) {
        this.maxSteps = maxSteps < 0 ? 0 : maxSteps;
        return this;
    }

    /** 最大调用深度（0 = 不限；默认 512） */
    public ZVm setMaxDepth(int maxDepth) {
        this.maxDepth = maxDepth < 0 ? 0 : maxDepth;
        return this;
    }

    /** 最大墙钟时长（毫秒，0 = 不限） */
    public ZVm setTimeoutMillis(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis < 0 ? 0 : timeoutMillis;
        return this;
    }

    public long maxSteps() {
        return maxSteps;
    }

    public int maxDepth() {
        return maxDepth;
    }

    public long timeoutMillis() {
        return timeoutMillis;
    }

    public long steps() {
        return steps;
    }

    /** 表达式模式求值上下文：root 对象（裸标识符找不到变量时取其属性）+ 是否允许宿主 bean 反射 */
    public ZVm setExpressionContext(Object root, boolean hostAccess) {
        this.expressionRoot = root;
        this.expressionHostAccess = hostAccess;
        return this;
    }

    // ---------------------------------------------------------------- 调试面

    /** 注册断点：在指定函数（null=任意函数）的源码行上命中 */
    public ZVm addBreakpoint(String functionName, int line) {
        String key = functionName == null ? "*" : functionName;
        synchronized (breakpoints) {
            breakpoints.computeIfAbsent(key, k -> new java.util.HashSet<>()).add(line);
        }
        return this;
    }

    public ZVm addBreakpoint(int line) {
        return addBreakpoint(null, line);
    }

    public ZVm clearBreakpoints() {
        synchronized (breakpoints) {
            breakpoints.clear();
        }
        return this;
    }

    public ZVm onBreak(DebugHook hook) {
        this.debugHook = hook;
        return this;
    }

    public ZVm onStep(StepHook hook) {
        this.stepHook = hook;
        return this;
    }

    public ZVm setTrace(boolean trace) {
        this.trace = trace;
        return this;
    }

    /** 绑定会话日志监听（脚本 print 与 trace 会写入会话日志而非直接 stdout） */
    public ZVm setLogListener(LogListener listener) {
        this.logListener = listener;
        return this;
    }

    public boolean hasBreakpoints() {
        synchronized (breakpoints) {
            return !breakpoints.isEmpty();
        }
    }

    /** 当前断点标签快照（如 {@code *:2}、{@code add:3}），供调试会话导出 */
    public List<String> breakpointList() {
        List<String> out = new ArrayList<>();
        synchronized (breakpoints) {
            for (Map.Entry<String, java.util.Set<Integer>> e : breakpoints.entrySet()) {
                List<Integer> lines = new ArrayList<>(e.getValue());
                Collections.sort(lines);
                for (Integer line : lines) {
                    out.add(e.getKey() + ":" + line);
                }
            }
        }
        return out;
    }

    /** 绑定交互式调试会话（由 ZDebugSession 构造时调用） */
    void setDebugSession(ZDebugSession session) {
        this.debugSession = session;
    }

    /** 动态注册模块来源脚本名（ZLang 在创建 VM 之后注册模块时同步） */
    public void registerModuleSourceName(String moduleName, String scriptName) {
        if (moduleName == null) {
            return;
        }
        if (scriptName == null) {
            moduleSourceNames.remove(moduleName);
        } else {
            moduleSourceNames.put(moduleName, scriptName);
        }
    }

    /** 断点命中时记录快照供 lastBreakFrame() 回看 */
    void recordBreakFrame(ZDebugFrame snapshot) {
        this.lastBreakFrame = snapshot;
    }

    /** 把已注册的断点/回调/跟踪开关复制到新 VM（ZLang.compile 重建 VM 时用） */
    public void copyDebugStateTo(ZVm target) {
        synchronized (breakpoints) {
            for (Map.Entry<String, java.util.Set<Integer>> e : breakpoints.entrySet()) {
                target.breakpoints.put(e.getKey(), new java.util.LinkedHashSet<>(e.getValue()));
            }
        }
        target.debugHook = this.debugHook;
        target.stepHook = this.stepHook;
        target.trace = this.trace;
        target.lastBreakFrame = this.lastBreakFrame;
        target.maxSteps = this.maxSteps;
        target.maxDepth = this.maxDepth;
        target.timeoutMillis = this.timeoutMillis;
    }

    // ---------------------------------------------------------------- 执行入口

    /** 执行顶层程序 chunk：返回 return 值或最后一个表达式语句的值 */
    public Object run(ZChunk program) {
        ZScope global = new ZScope(null);
        global.putAll(globals);
        lastGlobalScope = global;
        // 脚本级能力声明生效（caps 未声明时保持不受限）
        this.activeCaps = program.capabilities;
        resetBudget();
        ZFrame frame = new ZFrame("<main>", program, global);
        return runFrame(frame);
    }

    private Object runFrame(ZFrame frame) {
        frames.push(frame);
        try {
            execute(frame);
            return frame.lastValue;
        } catch (RuntimeException e) {
            throw enrichIfZLang(e);
        } finally {
            frames.pop();
        }
    }

    private void resetBudget() {
        steps = 0;
        deadlineNanos = timeoutMillis > 0 ? System.nanoTime() + timeoutMillis * 1_000_000L : 0;
    }

    /** 取最近一次 run 后的全局作用域（脚本函数值可从这里取出） */
    public ZScope globalScope() {
        if (lastGlobalScope == null) {
            lastGlobalScope = new ZScope(null);
            lastGlobalScope.putAll(globals);
        }
        return lastGlobalScope;
    }

    /** 宿主侧调用脚本函数闭包 */
    public Object callClosure(ZClosure closure, List<Object> args, int line) {
        if (frames.isEmpty()) {
            resetBudget();
        }
        return invokeClosure(closure, args, line);
    }

    public List<ZFrame> frameStack() {
        return new ArrayList<>(frames);
    }

    // ---------------------------------------------------------------- 调用实现

    private Object invokeClosure(ZClosure closure, List<Object> args, int line) {
        ZFunctionProto proto = closure.proto;
        if (maxDepth > 0 && frames.size() >= maxDepth) {
            throw ZLangException.of("E_LIMIT", "调用深度超限: 超过 " + maxDepth + " 层（检查无限递归，或调高 maxDepth 预算）", line);
        }
        if (args.size() != proto.params.size()) {
            throw new ZLangException("函数 " + proto.name + " 期望 " + proto.params.size()
                    + " 个参数，实际 " + args.size() + " 个", line);
        }
        ZScope scope = new ZScope(closure.closure);
        for (int i = 0; i < proto.params.size(); i++) {
            scope.define(proto.params.get(i), args.get(i));
        }
        ZFrame frame = new ZFrame(proto.name, proto.body, scope);
        frames.push(frame);
        try {
            execute(frame);
            return frame.lastValue;
        } catch (RuntimeException e) {
            throw enrichIfZLang(e);
        } finally {
            frames.pop();
        }
    }

    /** 抛出边界补全 ZLangException 的 function、来源脚本与 ZScript 调用栈（只补一次） */
    private RuntimeException enrichIfZLang(RuntimeException e) {
        if (e instanceof ZLangException) {
            ZLangException zle = (ZLangException) e;
            String fn = frames.isEmpty() ? null : frames.peek().functionName;
            String script = frames.isEmpty() ? null : frames.peek().scriptName();
            zle.enrich(fn, stackTraceText(), script);
        }
        return e;
    }

    /** 当前调用栈文本：各帧「函数名:行号」，多脚本工程前置「脚本:」（<main> 在前、被调帧在后） */
    private String stackTraceText() {
        List<ZFrame> stack = new ArrayList<>(frames);
        StringBuilder sb = new StringBuilder();
        for (int i = stack.size() - 1; i >= 0; i--) {
            ZFrame f = stack.get(i);
            if (sb.length() > 0) {
                sb.append("\n at ");
            }
            if (f.scriptName() != null) {
                sb.append(f.scriptName()).append(":");
            }
            sb.append(f.functionName).append(":").append(f.lastLine);
        }
        return sb.toString();
    }

    /** 当前执行帧的来源脚本名；无帧为 null */
    private String currentScriptName() {
        ZFrame top = frames.peek();
        return top == null ? null : top.scriptName();
    }

    private Object callFnValue(Object callee, List<Object> args, int line) {
        if (callee instanceof ZClosure) {
            return invokeClosure((ZClosure) callee, args, line);
        }
        throw new ZLangException("不可调用的值: " + ZRuntime.typeName(callee), line);
    }

    // ---------------------------------------------------------------- 主循环

    private void execute(ZFrame frame) {
        List<ZInsn> code = frame.chunk.code;
        ZChunk chunk = frame.chunk;
        int depth = frames.size();
        int prevLine = -1;
        while (frame.pc < code.size()) {
            ZInsn insn = code.get(frame.pc);
            frame.lastLine = insn.line;
            checkBudget(insn.line);
            if (trace) {
                String traceMessage = "[zvm] " + frame.functionName + ":" + insn.line
                        + " pc=" + frame.pc + " " + insn;
                LogListener listener = logListener;
                if (listener != null) {
                    listener.onLog("trace", traceMessage, insn.line, frame.scriptName());
                } else {
                    System.out.println(traceMessage);
                }
            }
            // 行边界命中断点：同一行内只在进入该行时触发一次；跳转（含循环回边）落地后视为重新进入
            boolean lineEntry = insn.line >= 0 && insn.line != prevLine;
            if (debugSession != null) {
                debugSession.onInstruction(frame, depth, insn.line, lineEntry);
            } else {
                if (lineEntry && matchedBreakpoint(frame, insn.line)) {
                    hookBreak(frame, depth);
                }
                if (stepHook != null) {
                    stepHook.onStep(new ZDebugFrame(this, frame, insn.line, depth));
                }
            }
            prevLine = insn.line;
            int execPc = frame.pc;
            boolean jumped;
            try {
                jumped = step(frame, insn);
            } catch (RuntimeException ex) {
                if (handleRaised(frame, execPc, insn.line, ex)) {
                    prevLine = -1;
                    continue;
                }
                throw ex;
            }
            if (jumped) {
                prevLine = -1;
            } else {
                frame.pc++;
            }
        }
    }

    private void checkBudget(int line) {
        steps++;
        if (maxSteps > 0 && steps > maxSteps) {
            throw ZLangException.of("E_LIMIT",
                    "执行步数超限: 超过 " + maxSteps + " 条指令（检查死循环，或调高 maxSteps 预算）", line);
        }
        if (timeoutMillis > 0 && (steps & 1023L) == 0 && System.nanoTime() > deadlineNanos) {
            throw ZLangException.of("E_LIMIT",
                    "执行超时: 超过 " + timeoutMillis + " ms 预算（检查死循环，或调高 timeoutMillis 预算）", line);
        }
    }

    /** 异常表分发：找到覆盖当前 PC 的处理器则清栈→压异常对象→跳转；预算类/调试中止异常不可被 catch 拦截 */
    private boolean handleRaised(ZFrame frame, int pc, int line, RuntimeException ex) {
        if (ex instanceof ZLangException) {
            String code = ((ZLangException) ex).code();
            if ("E_LIMIT".equals(code) || "E_DEBUG_ABORT".equals(code)) {
                return false;
            }
        }
        ZChunk.TryHandler matched = null;
        for (ZChunk.TryHandler handler : frame.chunk.handlers) {
            if (pc >= handler.start && pc < handler.end) {
                matched = handler;
                break;
            }
        }
        if (matched == null) {
            return false;
        }
        Map<String, Object> payload = exceptionPayload(frame, line, ex);
        while (frame.stack.size() > matched.stackDepth) {
            frame.stack.remove(frame.stack.size() - 1);
        }
        frame.stack.add(payload);
        frame.pc = matched.target;
        return true;
    }

    /** 异常 → 脚本可读对象：code / message / line / function / stack / hint */
    private Map<String, Object> exceptionPayload(ZFrame frame, int line, RuntimeException ex) {
        ZLangException zle = ex instanceof ZLangException
                ? (ZLangException) ex
                : new ZLangException(ex.getMessage() == null ? ex.toString() : ex.getMessage(), line, ex);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", zle.code());
        payload.put("message", zle.rawMessage());
        payload.put("line", zle.line() >= 0 ? zle.line() : line);
        payload.put("function", zle.function() == null ? frame.functionName : zle.function());
        payload.put("stack", zle.stack() == null ? stackTraceText() : zle.stack());
        payload.put("hint", zle.hint());
        return payload;
    }

    private static ZLangException throwValue(Object value, int line) {
        if (value instanceof ZLangException) {
            return (ZLangException) value;
        }
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            Object message = map.get("message");
            Object code = map.get("code");
            Object exLine = map.get("line");
            int l = exLine instanceof Number ? ((Number) exLine).intValue() : line;
            String msg = message == null ? ZRuntime.str(value) : ZRuntime.str(message);
            String c = code instanceof String ? (String) code : "E_THROW";
            return ZLangException.of(c, msg, l);
        }
        return ZLangException.of("E_THROW", ZRuntime.str(value), line);
    }

    /** 加载模块（宿主用 ZLang.module / ZProject 注册的源码）：同 VM 内缓存，循环导入报错，按显式导出或隐式顶层绑定提供导出面 */
    private Map<String, Object> loadModule(String name, int line) {
        Map<String, Object> cached = loadedModules.get(name);
        if (cached != null) {
            return cached;
        }
        String source = moduleSources.get(name);
        if (source == null) {
            throw ZLangException.of("E_IMPORT", "未知模块: " + name + "（用 ZLang.module(name, source) 注册）", line);
        }
        if (!loadingModules.add(name)) {
            throw ZLangException.of("E_IMPORT", "循环导入模块: " + name, line);
        }
        try {
            ZChunk moduleChunk = ZCompiler.compile(source, moduleSourceNames.get(name));
            ZOptimizer.optimize(moduleChunk);
            ZScope base = new ZScope(null);
            base.putAll(globals);
            ZScope moduleScope = new ZScope(base);
            java.util.Set<String> prevCaps = activeCaps;
            if (moduleChunk.capabilities != null) {
                activeCaps = moduleChunk.capabilities;
            }
            Map<String, Object> exports;
            try {
                runFrame(new ZFrame("<module " + name + ">", moduleChunk, moduleScope));
                exports = resolveModuleExports(name, moduleChunk, moduleScope);
            } catch (ZLangException e) {
                if (e.script() == null) {
                    e.enrich(null, null, moduleSourceNames.get(name));
                }
                throw e;
            } finally {
                activeCaps = prevCaps;
            }
            loadedModules.put(name, exports);
            return exports;
        } finally {
            loadingModules.remove(name);
        }
    }

    /** 生成模块导出面：有显式 export 时只暴露显式导出（本地/重导出/星号/命名空间），否则兼容隐式导出全部顶层绑定 */
    private Map<String, Object> resolveModuleExports(String name, ZChunk chunk, ZScope moduleScope) {
        Map<String, Object> own = moduleScope.ownSnapshot();
        if (!chunk.explicitExports) {
            return new LinkedHashMap<>(own);
        }
        Map<String, Object> exports = new LinkedHashMap<>();
        List<ZChunk.ZExport> stars = new ArrayList<>();
        for (ZChunk.ZExport spec : chunk.exports) {
            switch (spec.kind) {
                case LOCAL:
                    if (!own.containsKey(spec.localName)) {
                        throw ZLangException.of("E_IMPORT",
                                "模块 " + name + " 导出的绑定未定义: " + spec.localName, spec.line);
                    }
                    exports.put(spec.exportName, own.get(spec.localName));
                    break;
                case REEXPORT: {
                    Map<String, Object> from = loadModule(spec.fromModule, spec.line);
                    if (!from.containsKey(spec.localName)) {
                        throw ZLangException.of("E_IMPORT",
                                "模块 " + spec.fromModule + " 未导出: " + spec.localName
                                        + "（被模块 " + name + " 重导出）", spec.line);
                    }
                    exports.put(spec.exportName, from.get(spec.localName));
                    break;
                }
                case NAMESPACE: {
                    Map<String, Object> from = loadModule(spec.fromModule, spec.line);
                    exports.put(spec.exportName, from);
                    break;
                }
                case STAR:
                    stars.add(spec);
                    break;
                default:
                    break;
            }
        }
        Map<String, Object> starValues = new LinkedHashMap<>();
        Map<String, String> starSources = new LinkedHashMap<>();
        for (ZChunk.ZExport spec : stars) {
            Map<String, Object> from = loadModule(spec.fromModule, spec.line);
            for (Map.Entry<String, Object> e : from.entrySet()) {
                String key = e.getKey();
                if (exports.containsKey(key)) {
                    continue;
                }
                if (starSources.containsKey(key)) {
                    if (!java.util.Objects.equals(starValues.get(key), e.getValue())) {
                        throw ZLangException.of("E_IMPORT",
                                "重导出名称冲突: " + key + "（模块 " + starSources.get(key) + " 与 "
                                        + spec.fromModule + "）", spec.line);
                    }
                    continue;
                }
                starSources.put(key, spec.fromModule);
                starValues.put(key, e.getValue());
            }
        }
        for (Map.Entry<String, Object> e : starValues.entrySet()) {
            exports.putIfAbsent(e.getKey(), e.getValue());
        }
        return exports;
    }

    private boolean matchedBreakpoint(ZFrame frame, int line) {
        synchronized (breakpoints) {
            if (breakpoints.isEmpty()) {
                return false;
            }
            java.util.Set<Integer> any = breakpoints.get("*");
            if (any != null && any.contains(line)) {
                return true;
            }
            java.util.Set<Integer> byFn = breakpoints.get(frame.functionName);
            return byFn != null && byFn.contains(line);
        }
    }

    private void hookBreak(ZFrame frame, int depth) {
        ZDebugFrame snapshot = new ZDebugFrame(this, frame, frame.lastLine, depth);
        lastBreakFrame = snapshot;
        if (debugHook != null && !debugHook.onBreak(snapshot)) {
            throw new ZLangException("调试器中止执行", frame.lastLine);
        }
    }

    /** 最近一次断点命中时的帧快照（未命中过为 null） */
    public ZDebugFrame lastBreakFrame() {
        return lastBreakFrame;
    }

    /** 执行单条指令；返回 true 表示已自行改动 frame.pc（跳转） */
    private boolean step(ZFrame frame, ZInsn insn) {
        List<Object> st = frame.stack;
        int line = insn.line;
        boolean exprMode = frame.chunk.expressionMode;
        switch (insn.op) {
            case CONST:
                st.add(frame.chunk.constants.get(insn.a));
                return false;
            case NULL:
                st.add(null);
                return false;
            case TRUE:
                st.add(Boolean.TRUE);
                return false;
            case FALSE:
                st.add(Boolean.FALSE);
                return false;
            case POP:
                pop(st);
                return false;
            case DUP:
                st.add(st.get(st.size() - 1));
                return false;
            case DUP2: {
                Object b = st.get(st.size() - 1);
                Object a = st.get(st.size() - 2);
                st.add(a);
                st.add(b);
                return false;
            }
            case LOAD: {
                String name = frame.chunk.names.get(insn.a);
                if (exprMode) {
                    if (frame.scope.has(name)) {
                        st.add(frame.scope.get(name, line));
                    } else if (expressionRoot != null) {
                        st.add(ZRuntime.exprMemberValue(expressionRoot, name, expressionHostAccess, line));
                    } else {
                        st.add(null);
                    }
                    return false;
                }
                st.add(frame.scope.get(name, line));
                return false;
            }
            case STORE: {
                String name = frame.chunk.names.get(insn.a);
                Object value = pop(st);
                frame.scope.assign(name, value);
                return false;
            }
            case DEFINE: {
                String name = frame.chunk.names.get(insn.a);
                Object value = pop(st);
                frame.scope.define(name, value);
                return false;
            }
            case INDEX_GET: {
                Object key = pop(st);
                Object container = pop(st);
                st.add(exprMode ? ZRuntime.exprIndexGet(container, key, line)
                        : ZRuntime.indexGet(container, key, line));
                return false;
            }
            case INDEX_SET: {
                Object value = pop(st);
                Object key = pop(st);
                Object container = pop(st);
                ZRuntime.indexAssign(container, key, value, line);
                return false;
            }
            case MEMBER_GET: {
                Object target = pop(st);
                String member = frame.chunk.names.get(insn.a);
                if (exprMode) {
                    st.add(ZRuntime.exprMemberValue(target, member, expressionHostAccess, line));
                    return false;
                }
                requireHostIfJava(target, member, line);
                st.add(ZRuntime.memberValue(target, member, line));
                return false;
            }
            case MEMBER_GET_SAFE: {
                Object target = pop(st);
                String member = frame.chunk.names.get(insn.a);
                if (exprMode) {
                    st.add(target == null ? null
                            : ZRuntime.exprMemberValue(target, member, expressionHostAccess, line));
                    return false;
                }
                if (target != null) {
                    requireHostIfJava(target, member, line);
                }
                st.add(target == null ? null : ZRuntime.memberValue(target, member, line));
                return false;
            }
            case MEMBER_SET: {
                Object value = pop(st);
                Object target = pop(st);
                String name = frame.chunk.names.get(insn.a);
                if (target instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<Object, Object> map = (Map<Object, Object>) target;
                    map.put(name, value);
                    return false;
                }
                throw new ZLangException("只有 Map 支持成员赋值: ." + name, line);
            }
            case CALL: {
                List<Object> args = popArgs(st, insn.b);
                Object callee = pop(st);
                st.add(callFnValue(callee, args, line));
                return false;
            }
            case CALL_NAMED: {
                // 变量优先（与旧解释器一致）：作用域有值则按值调用，否则回退内置白名单
                String name = frame.chunk.names.get(insn.a);
                List<Object> args = popArgs(st, insn.b);
                if (frame.scope.has(name)) {
                    Object callee = frame.scope.get(name, line);
                    if (!(callee instanceof ZClosure)) {
                        throw new ZLangException("不可调用的值: " + ZRuntime.typeName(callee), line);
                    }
                    st.add(callFnValue(callee, args, line));
                    return false;
                }
                ZBuiltins.Builtin builtin = ZBuiltins.lookup(name);
                if (builtin != null) {
                    ZCapabilities.requireAllowed(activeCaps, ZCapabilities.builtinCapability(name), "内置函数 " + name, line);
                    st.add(ZBuiltins.apply(builtin, callClosureCallback, args, line));
                    return false;
                }
                if (exprMode && expressionRoot != null) {
                    st.add(ZRuntime.exprInvokeMethod(expressionRoot, name, args, expressionHostAccess, line));
                    return false;
                }
                throw new ZLangException("未定义函数: " + name, line);
            }
            case CALL_MEMBER: {
                String name = frame.chunk.names.get(insn.a);
                List<Object> args = popArgs(st, insn.b);
                Object receiver = pop(st);
                if (exprMode) {
                    st.add(ZRuntime.exprInvokeMethod(receiver, name, args, expressionHostAccess, line));
                    return false;
                }
                if (receiver instanceof Map) {
                    Object member = ((Map<?, ?>) receiver).get(name);
                    if (member instanceof ZClosure) {
                        st.add(callFnValue(member, args, line));
                        return false;
                    }
                }
                ZBuiltins.Builtin builtin = ZBuiltins.lookup(name);
                boolean builtinReceiver = receiver instanceof String || receiver instanceof List
                        || receiver instanceof Map || receiver instanceof ZRange;
                if (builtin != null && builtinReceiver) {
                    ZCapabilities.requireAllowed(activeCaps, ZCapabilities.builtinCapability(name), "内置函数 " + name, line);
                    List<Object> full = new ArrayList<>(args.size() + 1);
                    full.add(receiver);
                    full.addAll(args);
                    st.add(ZBuiltins.apply(builtin, callClosureCallback, full, line));
                    return false;
                }
                ZCapabilities.requireAllowed(activeCaps, ZCapabilities.HOST, "Java 方法 ." + name + "()", line);
                st.add(ZRuntime.invokeJavaMethod(receiver, name, args, line));
                return false;
            }
            case ADD: {
                Object b = pop(st);
                Object a = pop(st);
                st.add(exprMode ? ZRuntime.exprAdd(a, b, line) : ZRuntime.add(a, b, line));
                return false;
            }
            case SUB:
            case MUL:
            case DIV:
            case MOD: {
                Object b = pop(st);
                Object a = pop(st);
                if (exprMode) {
                    switch (insn.op) {
                        case SUB:
                            st.add(ZRuntime.exprArith(a, b, line, '-'));
                            break;
                        case MUL:
                            st.add(ZRuntime.exprArith(a, b, line, '*'));
                            break;
                        case DIV:
                            st.add(ZRuntime.exprDivide(a, b, line));
                            break;
                        default:
                            st.add(ZRuntime.exprMod(a, b, line));
                            break;
                    }
                    return false;
                }
                char op = insn.op == ZOpcode.SUB ? '-' : insn.op == ZOpcode.MUL ? '*' : insn.op == ZOpcode.DIV ? '/' : '%';
                st.add(ZRuntime.arith(a, b, line, op));
                return false;
            }
            case POW: {
                Object b = pop(st);
                Object a = pop(st);
                st.add(ZRuntime.pow(a, b, line));
                return false;
            }
            case NEG: {
                Object v = pop(st);
                if (v instanceof Integer) {
                    st.add(-((Integer) v));
                    return false;
                }
                if (v instanceof Long) {
                    st.add(-((Long) v));
                    return false;
                }
                if (v instanceof Double) {
                    st.add(-((Double) v));
                    return false;
                }
                throw new ZLangException("取负只支持数字，实际 " + ZRuntime.typeName(v), line);
            }
            case NOT: {
                Object v = pop(st);
                st.add(!(exprMode ? ZRuntime.exprTruthy(v) : ZRuntime.truthy(v)));
                return false;
            }
            case EQ: {
                Object b = pop(st);
                Object a = pop(st);
                st.add(ZRuntime.valuesEqual(a, b));
                return false;
            }
            case NEQ: {
                Object b = pop(st);
                Object a = pop(st);
                st.add(!ZRuntime.valuesEqual(a, b));
                return false;
            }
            case LT:
            case GT:
            case LE:
            case GE: {
                Object b = pop(st);
                Object a = pop(st);
                char op = insn.op == ZOpcode.LT ? '<' : insn.op == ZOpcode.GT ? '>' : insn.op == ZOpcode.LE ? 'l' : 'g';
                st.add(exprMode ? ZRuntime.exprCompare(a, b, op, line) : ZRuntime.compare(a, b, op, line));
                return false;
            }
            case IN: {
                Object container = pop(st);
                Object value = pop(st);
                st.add(ZRuntime.in(value, container, line));
                return false;
            }
            case MAKE_LIST: {
                List<Object> items = popArgs(st, insn.a);
                st.add(new ArrayList<>(items));
                return false;
            }
            case MAKE_MAP: {
                List<Object> pairs = popArgs(st, insn.a * 2);
                st.add(ZRuntime.makeMap(pairs));
                return false;
            }
            case MAKE_RANGE: {
                Object to = pop(st);
                Object from = pop(st);
                st.add(new ZRange(ZRuntime.longOf(from, "区间端点"), ZRuntime.longOf(to, "区间端点")));
                return false;
            }
            case ITER_NEW: {
                Object iterable = pop(st);
                st.add(ZRuntime.iterate(iterable, line).iterator());
                return false;
            }
            case ITER_NEXT: {
                @SuppressWarnings("unchecked")
                java.util.Iterator<Object> it = (java.util.Iterator<Object>) st.get(st.size() - 1);
                if (it.hasNext()) {
                    st.add(it.next());
                    return false;
                }
                st.remove(st.size() - 1);
                frame.pc = insn.a;
                return true;
            }
            case JUMP:
                frame.pc = insn.a;
                return true;
            case JUMP_IF_FALSE: {
                Object v = pop(st);
                boolean truth = exprMode ? ZRuntime.exprTruthy(v) : ZRuntime.truthy(v);
                if (!truth) {
                    frame.pc = insn.a;
                    return true;
                }
                return false;
            }
            case JUMP_IF_TRUE: {
                Object v = pop(st);
                boolean truth = exprMode ? ZRuntime.exprTruthy(v) : ZRuntime.truthy(v);
                if (truth) {
                    frame.pc = insn.a;
                    return true;
                }
                return false;
            }
            case ASSERT: {
                Object msg = pop(st);
                Object cond = pop(st);
                if (!ZRuntime.truthy(cond)) {
                    String kind = insn.a == 1 ? "前置条件不满足" : insn.a == 2 ? "后置条件不满足" : "断言失败";
                    String code = insn.a == 1 || insn.a == 2 ? "E_CONTRACT" : "E_ASSERT";
                    String detail = msg == null || "".equals(ZRuntime.str(msg)) ? kind : kind + ": " + ZRuntime.str(msg);
                    throw ZLangException.of(code, detail, line);
                }
                return false;
            }
            case JUMP_IF_NULL: {
                if (pop(st) == null) {
                    frame.pc = insn.a;
                    return true;
                }
                return false;
            }
            case JUMP_IF_NOT_NULL: {
                if (pop(st) != null) {
                    frame.pc = insn.a;
                    return true;
                }
                return false;
            }
            case THROW: {
                Object value = pop(st);
                throw throwValue(value, line);
            }
            case IMPORT: {
                String moduleName = (String) frame.chunk.constants.get(insn.a);
                String alias = frame.chunk.names.get(insn.b);
                frame.scope.define(alias, loadModule(moduleName, line));
                return false;
            }
            case IMPORT_NAMED: {
                String moduleName = (String) frame.chunk.constants.get(insn.a);
                @SuppressWarnings("unchecked")
                List<List<String>> specs = (List<List<String>>) frame.chunk.constants.get(insn.b);
                Map<String, Object> module = loadModule(moduleName, line);
                for (List<String> spec : specs) {
                    String imported = spec.get(0);
                    String local = spec.get(1);
                    if (!module.containsKey(imported)) {
                        throw ZLangException.of("E_IMPORT",
                                "模块 " + moduleName + " 未导出: " + imported, line);
                    }
                    frame.scope.define(local, module.get(imported));
                }
                return false;
            }
            case MAKE_CLOSURE: {
                ZFunctionProto proto = (ZFunctionProto) frame.chunk.constants.get(insn.a);
                st.add(new ZClosure(proto, frame.scope));
                return false;
            }
            case RETURN: {
                Object value = pop(st);
                frame.lastValue = value;
                frame.pc = codeSize(frame);
                return true;
            }
            case SET_LAST: {
                frame.lastValue = pop(st);
                return false;
            }
            case RETURN_LAST:
                frame.pc = codeSize(frame);
                return true;
            default:
                throw new IllegalStateException("未实现的指令: " + insn.op);
        }
    }

    private static int codeSize(ZFrame frame) {
        return frame.chunk.code.size();
    }

    /** 宿主 Java 对象互操作需 host 能力（脚本自有值模型不算宿主访问） */
    private void requireHostIfJava(Object target, String member, int line) {
        if (target == null || target instanceof Map || target instanceof ZRange || target instanceof ZEntry
                || target instanceof String || target instanceof List
                || target instanceof Number || target instanceof Boolean || target instanceof ZClosure) {
            return;
        }
        ZCapabilities.requireAllowed(activeCaps, ZCapabilities.HOST, "Java 成员 ." + member, line);
    }

    /** 供 ZLang.call 复用：宿主直接调脚本函数时也沿用程序的 caps 约束 */
    public void applyProgramCaps(ZChunk program) {
        this.activeCaps = program == null ? null : program.capabilities;
    }

    private static Object pop(List<Object> st) {
        return st.remove(st.size() - 1);
    }

    private static List<Object> popArgs(List<Object> st, int count) {
        List<Object> args = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            args.add(null);
        }
        for (int i = count - 1; i >= 0; i--) {
            args.set(i, pop(st));
        }
        return args;
    }

    private final ZCaller callClosureCallback = new ZCaller() {
        @Override
        public Object call(Object fnValue, List<Object> args, int line) {
            return callFnValue(fnValue, args, line);
        }

        @Override
        public Object variable(String name, int line) {
            ZScope scope = frames.isEmpty() ? globalScope() : frames.peek().scope;
            if (scope.has(name)) {
                return scope.get(name, line);
            }
            String lower = name.toLowerCase(java.util.Locale.ROOT);
            if (!lower.equals(name) && scope.has(lower)) {
                return scope.get(lower, line);
            }
            String upper = name.toUpperCase(java.util.Locale.ROOT);
            if (!upper.equals(name) && scope.has(upper)) {
                return scope.get(upper, line);
            }
            throw new ZLangException("未定义变量: " + name, line);
        }

        @Override
        public boolean hostAllowed() {
            return activeCaps == null || activeCaps.contains(ZCapabilities.HOST);
        }

        @Override
        public void output(String text, int line) {
            LogListener listener = logListener;
            if (listener != null) {
                listener.onLog("output", text, line, currentScriptName());
            } else {
                System.out.println(text);
            }
        }
    };
}
