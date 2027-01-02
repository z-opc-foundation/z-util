package com.zifang.util.zlang;

import java.util.HashMap;
import java.util.Map;

/**
 * ZLang 表达式求值门面：带变量表的便捷求值器（单表达式编译走 {@link ZExpression} 缓存）。
 * <p>
 * 与脚本 {@link ZLang#eval(String)} 共用同一套 ZLang 语言管线；表达式模式语义见 {@link ZExpression}。
 * 支持 {@code #name} 变量引用、裸标识符（先变量后 root 属性）、
 * 算术/比较/逻辑/三目、属性与方法调用、Map/List/字符串索引与常用方法。
 */
public class ZEvaluator {

    private final ZExpression.Context context;
    private final Map<String, Object> variableMap;
    private final boolean hostAccess;

    public ZEvaluator() {
        this(true);
    }

    public ZEvaluator(boolean hostAccess) {
        this.hostAccess = hostAccess;
        this.context = new ZExpression.Context();
        this.context.setHostAccess(hostAccess);
        this.variableMap = new HashMap<>();
    }

    /** 求值表达式（使用本求值器累积的变量表） */
    public Object eval(String expression) {
        try {
            return ZExpression.compile(expression).evaluate(context);
        } catch (Exception e) {
            throw wrap(expression, e);
        }
    }

    /** 求值表达式，指定 root 对象（裸标识符/未命中变量时访问其属性） */
    public Object eval(String expression, Object rootObject) {
        ZExpression.Context ctx = new ZExpression.Context(variableMap);
        ctx.setHostAccess(hostAccess);
        ctx.setRoot(rootObject);
        try {
            return ZExpression.compile(expression).evaluate(ctx);
        } catch (Exception e) {
            throw wrap(expression, e);
        }
    }

    /** 求值表达式，注入指定变量（不修改本求值器的变量表） */
    public Object eval(String expression, Map<String, Object> variables) {
        ZExpression.Context ctx = new ZExpression.Context();
        ctx.setHostAccess(hostAccess);
        ctx.putAll(variables);
        try {
            return ZExpression.compile(expression).evaluate(ctx);
        } catch (Exception e) {
            throw wrap(expression, e);
        }
    }

    private static ZLangException wrap(String expression, Exception e) {
        if (e instanceof ZLangException
                && e.getMessage() != null
                && e.getMessage().startsWith("Failed to evaluate expression: ")) {
            return (ZLangException) e;
        }
        return new ZLangException("Failed to evaluate expression: " + expression, e);
    }

    public void setVariable(String name, Object value) {
        variableMap.put(name, value);
        context.set(name, value);
    }

    public Object getVariable(String name) {
        return variableMap.get(name);
    }

    public void clearVariables() {
        variableMap.clear();
        context.clear();
    }

    public Map<String, Object> getVariables() {
        return new HashMap<>(variableMap);
    }

    public void setVariables(Map<String, Object> variables) {
        if (variables != null) {
            for (Map.Entry<String, Object> entry : variables.entrySet()) {
                setVariable(entry.getKey(), entry.getValue());
            }
        }
    }
}
