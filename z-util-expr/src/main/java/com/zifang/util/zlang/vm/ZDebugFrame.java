package com.zifang.util.zlang.vm;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 断点命中时暴露给调试回调的当前帧视图：行号、函数名、作用域变量快照、调用栈。
 * 变量与调用栈在构造时定格，回调返回后仍可安全回看断点当时的现场。
 */
public final class ZDebugFrame {

    private final ZVm vm;
    private final ZFrame frame;
    private final int line;
    private final int depth;
    private final String script;
    private final Map<String, Object> variables;
    private final String stackTrace;

    ZDebugFrame(ZVm vm, ZFrame frame, int line, int depth) {
        this.vm = vm;
        this.frame = frame;
        this.line = line;
        this.depth = depth;
        this.script = frame.scriptName();
        this.variables = frame.scope.snapshot();
        this.stackTrace = buildStackTrace(vm, line);
    }

    public int line() {
        return line;
    }

    /** 当前帧所属来源脚本（工程内脚本路径；单脚本为 null） */
    public String script() {
        return script;
    }

    public String function() {
        return frame.functionName;
    }

    public int depth() {
        return depth;
    }

    public int pc() {
        return frame.pc;
    }

    public boolean has(String name) {
        return variables.containsKey(name);
    }

    /** 读取断点当时该变量的值；未定义抛 ZLangException */
    public Object get(String name) {
        if (!variables.containsKey(name)) {
            throw new com.zifang.util.zlang.ZLangException("未定义变量: " + name, line);
        }
        return variables.get(name);
    }

    /** 当前可见变量快照（由外到内合并，内层覆盖外层） */
    public Map<String, Object> variables() {
        return new LinkedHashMap<>(variables);
    }

    public ZVm vm() {
        return vm;
    }

    /** 调用栈各帧「函数名:行号」自顶向下 */
    public String stackTrace() {
        return stackTrace;
    }

    private static String buildStackTrace(ZVm vm, int line) {
        StringBuilder sb = new StringBuilder();
        java.util.List<ZFrame> stack = vm.frameStack();
        for (int i = stack.size() - 1; i >= 0; i--) {
            ZFrame f = stack.get(i);
            if (sb.length() > 0) {
                sb.append("\n at ");
            }
            if (f.scriptName() != null) {
                sb.append(f.scriptName()).append(":");
            }
            sb.append(f.functionName).append(":").append(i == stack.size() - 1 ? line : f.lastLine);
        }
        return sb.toString();
    }
}
