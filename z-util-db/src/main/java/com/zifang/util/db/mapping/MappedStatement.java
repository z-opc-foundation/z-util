package com.zifang.util.db.mapping;

/**
 * 一条映射语句（XML 的 select/insert/update/delete 或注解方法）。
 */
public class MappedStatement {

    private String id;
    private SqlCommandType commandType = SqlCommandType.UNKNOWN;
    private SqlSource sqlSource;
    private String resultMapId;
    private Class<?> resultType;
    private Class<?> parameterType;
    private boolean useGeneratedKeys;
    private String keyProperty;
    private String keyColumn;
    private int timeout = -1;
    private SelectKey selectKey;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public SqlCommandType getCommandType() { return commandType; }
    public void setCommandType(SqlCommandType commandType) { this.commandType = commandType; }
    public SqlSource getSqlSource() { return sqlSource; }
    public void setSqlSource(SqlSource sqlSource) { this.sqlSource = sqlSource; }
    public String getResultMapId() { return resultMapId; }
    public void setResultMapId(String resultMapId) { this.resultMapId = resultMapId; }
    public Class<?> getResultType() { return resultType; }
    public void setResultType(Class<?> resultType) { this.resultType = resultType; }
    public Class<?> getParameterType() { return parameterType; }
    public void setParameterType(Class<?> parameterType) { this.parameterType = parameterType; }
    public boolean isUseGeneratedKeys() { return useGeneratedKeys; }
    public void setUseGeneratedKeys(boolean useGeneratedKeys) { this.useGeneratedKeys = useGeneratedKeys; }
    public String getKeyProperty() { return keyProperty; }
    public void setKeyProperty(String keyProperty) { this.keyProperty = keyProperty; }
    public String getKeyColumn() { return keyColumn; }
    public void setKeyColumn(String keyColumn) { this.keyColumn = keyColumn; }
    public int getTimeout() { return timeout; }
    public void setTimeout(int timeout) { this.timeout = timeout; }
    public SelectKey getSelectKey() { return selectKey; }
    public void setSelectKey(SelectKey selectKey) { this.selectKey = selectKey; }
}
