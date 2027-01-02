package com.zifang.util.zlang;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ZScript 统一异常：词法、语法、运行时错误共用，携带行号与结构化诊断字段。
 * <p>
 * 面向 AI Agent：{@link #code()} 稳定的错误码、{@link #function()} 出错函数、
 * {@link #stack()} ZScript 调用栈、{@link #hint()} 修复建议，
 * {@link #toDiagnostic()} 产出机器可读诊断（code/message/line/function/stack/hint）。
 * 人类可读的 {@code getMessage()} 保持「第 N 行: 消息」格式不变。
 */
public class ZLangException extends RuntimeException {

    private final int line;
    private final String rawMessage;
    private String code;
    private String function;
    private String script;
    private String stack;

    public ZLangException(String message) {
        this(message, -1);
    }

    public ZLangException(String message, int line) {
        super(line >= 0 ? "第 " + line + " 行: " + message : message);
        this.line = line;
        this.rawMessage = message;
        this.code = inferCode(message);
    }

    public ZLangException(String message, Throwable cause) {
        super(message, cause);
        this.line = -1;
        this.rawMessage = message;
        this.code = inferCode(message);
    }

    public ZLangException(String message, int line, Throwable cause) {
        super(line >= 0 ? "第 " + line + " 行: " + message : message, cause);
        this.line = line;
        this.rawMessage = message;
        this.code = inferCode(message);
    }

    /** 携带显式错误码构造（新特性/契约/能力检查用） */
    public static ZLangException of(String code, String message, int line) {
        ZLangException e = new ZLangException(message, line);
        if (code != null) {
            e.code = code;
        }
        return e;
    }

    public int line() {
        return line;
    }

    public String rawMessage() {
        return rawMessage;
    }

    /** 稳定的机器可读错误码（未显式指定时按消息归类） */
    public String code() {
        return code;
    }

    /** 出错时所在 ZScript 函数名（VM 捕获补全）；未补全返回 null */
    public String function() {
        return function;
    }

    /** 出错时所在来源脚本（工程内脚本路径；单脚本为 null） */
    public String script() {
        return script;
    }

    /** 出错时 ZScript 调用栈（各帧「函数名:行号」自顶向下）；未补全返回 null */
    public String stack() {
        return stack;
    }

    /** 修复建议（按错误码给出） */
    public String hint() {
        switch (code) {
            case "E_SYNTAX":
                return "检查括号、引号与块是否配对；语句用换行或分号分隔";
            case "E_UNDEFINED_VAR":
                return "变量在使用前用 = 赋值；检查拼写与作用域";
            case "E_UNDEFINED_FN":
                return "函数先声明再调用；内置函数见 ZBuiltins 白名单";
            case "E_ARG_COUNT":
                return "核对函数定义与调用处的参数个数";
            case "E_NOT_CALLABLE":
                return "调用目标必须是函数值（fn / -> lambda）";
            case "E_INDEX":
                return "检查索引范围（支持负索引，长度用 len(x) 查询）";
            case "E_DIV_ZERO":
            case "E_MOD_ZERO":
                return "除数/模数不能为 0，先做条件判断";
            case "E_CONTRACT":
                return "前置/后置条件不满足：检查输入或函数不变量";
            case "E_ASSERT":
                return "check 断言不满足：检查运行状态与条件表达式";
            case "E_CAP":
                return "在脚本顶部用 caps [...] 声明所需能力，或改用纯计算";
            case "E_CAPS":
                return "caps 只能声明一次，能力名仅支持 io / clock / host";
            case "E_INTENT":
                return "intent 只能在程序顶层声明一次，且使用非插值字符串";
            case "E_TYPE":
                return "核对操作数类型（type(x) 可查询）";
            case "E_THROW":
                return "throw 抛出脚本异常；用 try/catch 捕获，异常对象含 code/message/line/function/stack/hint";
            case "E_LIMIT":
                return "执行预算耗尽（maxSteps/timeoutMillis/maxDepth）；检查死循环或无限递归，或通过 ZLang 调高预算";
            case "E_IMPORT":
                return "用 ZLang.module(name, source) 或 ZProject.script(path, source) 预注册模块源码；检查模块名拼写与循环导入";
            case "E_PROJECT":
                return "检查工程脚本路径、入口 entry 与跨脚本 import 的模块名（脚本文件名去扩展名）";
            case "E_DEBUG_ABORT":
                return "调试器 hook 返回 false 主动中止执行";
            default:
                return "查看 line 与 stack 定位出错点";
        }
    }

    /** 机器可读诊断：code / message / line / script / function / stack / hint */
    public Map<String, Object> toDiagnostic() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", code);
        out.put("message", rawMessage);
        out.put("line", line);
        out.put("script", script);
        out.put("function", function);
        out.put("stack", stack);
        out.put("hint", hint());
        return out;
    }

    /** VM 在抛出边界补全出错函数与调用栈（只补一次，返回自身便于 throw） */
    public ZLangException enrich(String functionName, String stackTrace) {
        return enrich(functionName, stackTrace, null);
    }

    /** 补全出错函数、调用栈与来源脚本（工程多脚本场景） */
    public ZLangException enrich(String functionName, String stackTrace, String scriptName) {
        if (this.function == null && functionName != null) {
            this.function = functionName;
            this.stack = stackTrace;
            this.script = scriptName;
        } else if (this.script == null && scriptName != null) {
            this.script = scriptName;
        }
        return this;
    }

    /** 未显式指定错误码时按消息归类（保持既有抛出点零改动即得结构化错误码） */
    private static String inferCode(String message) {
        if (message == null) {
            return "E_RUNTIME";
        }
        if (message.startsWith("未定义变量")) {
            return "E_UNDEFINED_VAR";
        }
        if (message.startsWith("未定义函数")) {
            return "E_UNDEFINED_FN";
        }
        if (message.startsWith("语法错误") || message.startsWith("块未闭合")
                || message.startsWith("ZScript 词法错误") || message.startsWith("插值表达式未闭合")
                || message.startsWith("转义符悬空") || message.startsWith("块注释未闭合")
                || message.startsWith("G4 ") || message.startsWith("读取 ")) {
            return "E_SYNTAX";
        }
        if (message.startsWith("函数 ") && message.contains("期望") && message.contains("个参数")) {
            return "E_ARG_COUNT";
        }
        if (message.startsWith("期望函数值") || message.startsWith("不可调用的值")) {
            return "E_NOT_CALLABLE";
        }
        if (message.startsWith("整数除零")) {
            return "E_DIV_ZERO";
        }
        if (message.startsWith("整数取模零")) {
            return "E_MOD_ZERO";
        }
        if (message.startsWith("索引越界")) {
            return "E_INDEX";
        }
        if (message.startsWith("调试器中止执行")) {
            return "E_DEBUG_ABORT";
        }
        if (message.startsWith("赋值左侧") || message.startsWith("break") || message.startsWith("continue")
                || message.startsWith("switch ") || message.startsWith("try 至少") || message.startsWith("import ")
                || message.startsWith("throw 只能")) {
            return "E_SYNTAX";
        }
        if (message.startsWith("执行步数超限") || message.startsWith("执行超时")
                || message.startsWith("调用深度超限")) {
            return "E_LIMIT";
        }
        if (message.startsWith("未知模块") || message.startsWith("循环导入模块")) {
            return "E_IMPORT";
        }
        if (message.startsWith("聚合只接受数值列")) {
            return "E_TYPE";
        }
        if (message.startsWith("运算符") || message.startsWith("比较只支持")
                || message.startsWith("类型 ") || message.startsWith("期望 string")
                || message.startsWith("目标必须是") || message.startsWith("只有 ")
                || message.startsWith("len()") || message.startsWith("push()")
                || message.startsWith("pop()") || message.startsWith("contains()")
                || message.startsWith("index_of()") || message.startsWith("reverse()")
                || message.startsWith("sort()") || message.startsWith("map()")
                || message.startsWith("filter()") || message.startsWith("reduce()")
                || message.startsWith("range_of()") || message.startsWith("join()")
                || message.startsWith("缺少第") || message.startsWith("取负只支持")
                || message.startsWith("对 null") || message.startsWith("对象 ")
                || message.startsWith("只有 Map")) {
            return "E_TYPE";
        }
        return "E_RUNTIME";
    }
}
