package com.zifang.util.db.mapping;

import java.util.Map;

/**
 * 主键生成语句（对标 MyBatis &lt;selectKey&gt;）。
 */
public class SelectKey {

    private SqlSource sqlSource;
    private String keyProperty;
    private String keyColumn;
    private boolean before;
    private Class<?> resultType;

    public SelectKey() {
    }

    public SelectKey(SqlSource sqlSource, String keyProperty, String keyColumn, boolean before, Class<?> resultType) {
        this.sqlSource = sqlSource;
        this.keyProperty = keyProperty;
        this.keyColumn = keyColumn;
        this.before = before;
        this.resultType = resultType;
    }

    public SelectKey(String sql, String keyProperty, String keyColumn, boolean before, Class<?> resultType) {
        this.sqlSource = sqlSourceOf(sql);
        this.keyProperty = keyProperty;
        this.keyColumn = keyColumn;
        this.before = before;
        this.resultType = resultType;
    }

    public static SqlSource sqlSourceOf(String sql) {
        return sql.contains("#{") || sql.contains("${") || sql.contains("<")
                ? new RawSqlSource(sql) : new RawSqlSource(sql);
    }

    public SqlSource getSqlSource() { return sqlSource; }
    public void setSqlSource(SqlSource sqlSource) { this.sqlSource = sqlSource; }
    public String getKeyProperty() { return keyProperty; }
    public void setKeyProperty(String keyProperty) { this.keyProperty = keyProperty; }
    public String getKeyColumn() { return keyColumn; }
    public void setKeyColumn(String keyColumn) { this.keyColumn = keyColumn; }
    public boolean isBefore() { return before; }
    public void setBefore(boolean before) { this.before = before; }
    public Class<?> getResultType() { return resultType; }
    public void setResultType(Class<?> resultType) { this.resultType = resultType; }
}
