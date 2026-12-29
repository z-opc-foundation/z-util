package com.zifang.util.zlang;

import com.zifang.util.zlang.ast.ZStmt;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ZScript 门面：自研脚本语言（z-util-expr 家族成员，零第三方依赖）
 * <p>
 * 语言特性：动态类型；算术/比较/逻辑/三目运算；if/elif/else、while、for-in；
 * 具名与匿名函数（一等值，闭包捕获词法环境）；list/map/range 字面量；
 * 花括号字符串插值 "sum={a+b}"；Java 对象绑定后的属性访问与方法调用；
 * 40+ 内置函数白名单（map/filter/reduce/sort 等高阶操作）。
 * <p>
 * 用法：
 * <pre>
 * ZLang lang = ZLang.create().bind("name", "zifang");
 * Object v = lang.eval("greeting = \"hi {name}\"; len(greeting)");
 * lang.call("main");
 * </pre>
 * 安全边界：脚本只能访问绑定变量与内置白名单，无 IO/反射类加载面；
 * 方法调用仅限被绑定对象的公开访问器。
 */
public class ZLang {

    private final Map<String, Object> bindings;
    private List<ZStmt> program;
    private ZInterpreter interpreter;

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

    /** 编译脚本（语法错误在此抛出） */
    public ZLang compile(String source) {
        this.program = new ZParser(source).parseProgram();
        this.interpreter = new ZInterpreter(bindings);
        return this;
    }

    /** 执行已编译脚本，返回最后一个表达式语句的值（run 返回 return 值或 null） */
    public Object run() {
        requireCompiled();
        return interpreter.run(program);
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
        Object fn = interpreter.globalEnv().get(functionName, -1);
        if (!(fn instanceof ZInterpreter.ZFunction)) {
            throw new ZLangException("未定义函数: " + functionName);
        }
        List<Object> argList = new java.util.ArrayList<>(java.util.Arrays.asList(args));
        return ((ZInterpreter.ZFunction) fn).call(interpreter, argList, -1);
    }

    private void requireCompiled() {
        if (program == null) {
            throw new ZLangException("脚本尚未编译，先调用 compile/eval");
        }
    }
}
