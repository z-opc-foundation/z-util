package com.zifang.util.db.mapping;

import com.zifang.util.db.type.TypeHandler;

/**
 * SQL 占位符 {@code #{property,jdbcType=...,typeHandler=...}} 的绑定描述。
 */
public class ParameterMapping {

    private final String property;
    private final Integer jdbcType;
    private final TypeHandler<?> typeHandler;

    public ParameterMapping(String property) {
        this(property, null, null);
    }

    public ParameterMapping(String property, Integer jdbcType, TypeHandler<?> typeHandler) {
        this.property = property;
        this.jdbcType = jdbcType;
        this.typeHandler = typeHandler;
    }

    public String getProperty() {
        return property;
    }

    public Integer getJdbcType() {
        return jdbcType;
    }

    public TypeHandler<?> getTypeHandler() {
        return typeHandler;
    }
}
