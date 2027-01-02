package com.zifang.util.db.mapping;

import java.util.ArrayList;
import java.util.List;

/**
 * 可执行 SQL：带 {@code ?} 占位符的 SQL 文本 + 按顺序排列的参数绑定描述。
 */
public class BoundSql {

    private String sql;
    private final List<ParameterMapping> parameterMappings = new ArrayList<>();
    /** 与 parameterMappings 一一对应的取值（由 ParameterBinder 解析后填充）。 */
    private final List<Object> parameterValues = new ArrayList<>();
    /** 动态上下文中的附加变量（foreach item/index、bind 等）。 */
    private Object parameterObject;
    private java.util.Map<String, Object> variables = new java.util.HashMap<>();

    public BoundSql(String sql) {
        this.sql = sql;
    }

    public String getSql() { return sql; }
    public void setSql(String sql) { this.sql = sql; }
    public List<ParameterMapping> getParameterMappings() { return parameterMappings; }
    public List<Object> getParameterValues() { return parameterValues; }
    public Object getParameterObject() { return parameterObject; }
    public void setParameterObject(Object parameterObject) { this.parameterObject = parameterObject; }
    public java.util.Map<String, Object> getVariables() { return variables; }
    public void setVariables(java.util.Map<String, Object> variables) {
        this.variables = variables == null ? new java.util.HashMap<>() : variables;
    }

    public Object resolveValue(ParameterMapping mapping) {
        return ParameterResolver.resolve(mapping.getProperty(), parameterObject, variables);
    }
}
