package com.zifang.util.zlang;

import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.opt.ZOptimizer;
import com.zifang.util.zlang.vm.ZClosure;
import com.zifang.util.zlang.vm.ZDebugFrame;
import com.zifang.util.zlang.vm.ZVm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ZScript 门面：自研脚本语言（z-util-expr 家族成员，零第三方依赖）
 * <p>
 * 管线：G4 词法（ZlangLexer.g4 + DynamicLexer）→ G4 语法（ZlangParser.g4 + G4TreeParser）
 * → ZHandler 枚举逐语法点产 ZOpcode 执行码 → ZOptimizer 多趟优化 → ZVm 栈式执行。
 * 语言特性：动态类型；算术/比较/逻辑/三目；if/elif/else、while、for-in；
 * 具名与匿名函数（一等值，闭包捕获词法作用域）；list/map/range 字面量；
 * 花括号/美元花括号字符串插值；Elvis、安全导航、方法式内置调用；
 * 语法糖：{@code ??} 空合并、{@code **} 幂、{@code +=}-{@code %=} 复合赋值、
 * {@code and/or/not} 关键字、{@code ->} lambda、{@code in} 成员判定；
 * Java 对象绑定后的属性访问与方法调用；40+ 内置函数白名单。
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
    private ZChunk program;
    private ZVm vm;

    private ZLang(Map<String, Object> bindings) {
        this.bindings = bindings;
    }

    public static ZLang create() {
        return new ZLang(new HashMap<>());
    }

    public static ZLang of(Map<String, Object> bindings) {
        return new ZLang(bindings == null ? new HashMap<>() : bindings);
    }

    /** 绑定变量（Java 对象/集合/标量均可，脚本内以名字访问） */
    public ZLang bind(String name, Object value) {
        bindings.put(name, value);
        return this;
    }

    /** 编译脚本（语法错误在此抛出）；保留已注册的断点与调试回调 */
    public ZLang compile(String source) {
        this.program = ZCompiler.compile(source);
        ZOptimizer.optimize(program);
        ZVm next = new ZVm(bindings);
        if (vm != null) {
            vm.copyDebugStateTo(next);
        }
        this.vm = next;
        return this;
    }

    /** 执行已编译脚本，返回最后一个表达式语句的值（run 返回 return 值或 null） */
    public Object run() {
        requireCompiled();
        return vm.run(program);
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
        return vm.callClosure((ZClosure) fn, argList, -1);
    }

    /** 已编译产物的字节码片段（调试/测试/反汇编用）；未编译返回 null */
    public ZChunk chunk() {
        return program;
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

    public ZVm vm() {
        return ensureVm();
    }

    private ZVm ensureVm() {
        if (vm == null) {
            vm = new ZVm(bindings);
        }
        return vm;
    }

    private void requireCompiled() {
        if (program == null) {
            throw new ZLangException("脚本尚未编译，先调用 compile/eval");
        }
    }
}
