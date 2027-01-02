package com.zifang.util.db.mapping;

import com.zifang.util.db.type.TypeHandler;

/**
 * 结果列到 Java 属性的映射。
 */
public class ResultMapping {

    private String property;
    private String column;
    private Class<?> javaType;
    private TypeHandler<?> typeHandler;
    private boolean id;
    private String nestedSelect;
    private boolean many;
    /** 嵌套 join 映射引用的 ResultMap id（非空表示用同一行结果做嵌套对象映射）。 */
    private String nestedResultMap;

    public ResultMapping() {
    }

    public ResultMapping(String property, String column, Class<?> javaType, TypeHandler<?> typeHandler, boolean id) {
        this.property = property;
        this.column = column;
        this.javaType = javaType;
        this.typeHandler = typeHandler;
        this.id = id;
    }

    public String getProperty() { return property; }
    public void setProperty(String property) { this.property = property; }
    public String getColumn() { return column; }
    public void setColumn(String column) { this.column = column; }
    public Class<?> getJavaType() { return javaType; }
    public void setJavaType(Class<?> javaType) { this.javaType = javaType; }
    public TypeHandler<?> getTypeHandler() { return typeHandler; }
    public void setTypeHandler(TypeHandler<?> typeHandler) { this.typeHandler = typeHandler; }
    public boolean isId() { return id; }
    public void setId(boolean id) { this.id = id; }
    public String getNestedSelect() { return nestedSelect; }
    public void setNestedSelect(String nestedSelect) { this.nestedSelect = nestedSelect; }
    public boolean isMany() { return many; }
    public void setMany(boolean many) { this.many = many; }
    public String getNestedResultMap() { return nestedResultMap; }
    public void setNestedResultMap(String nestedResultMap) { this.nestedResultMap = nestedResultMap; }
}
