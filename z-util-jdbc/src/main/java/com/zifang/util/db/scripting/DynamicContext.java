package com.zifang.util.db.scripting;

import java.util.HashMap;
import java.util.Map;

/**
 * 动态 SQL 求值上下文：累积 SQL 文本与局部变量（foreach item/bind）。
 */
public class DynamicContext {

    private final StringBuilder sql = new StringBuilder();
    private final Object parameterObject;
    private final Map<String, Object> variables = new HashMap<>();

    public DynamicContext(Object parameterObject) {
        this.parameterObject = parameterObject;
    }

    public Object getParameterObject() {
        return parameterObject;
    }

    public Map<String, Object> getVariables() {
        return variables;
    }

    public DynamicContext bind(String name, Object value) {
        variables.put(name, value);
        return this;
    }

    public void appendSql(String text) {
        if (text != null) sql.append(text);
    }

    public String getSql() {
        return sql.toString();
    }

    public boolean evalBoolean(String expression) {
        return ExpressionEvaluator.evalBoolean(expression, parameterObject, variables);
    }

    public Object evalObject(String expression) {
        return ExpressionEvaluator.evalObject(expression, parameterObject, variables);
    }
}
