package com.zifang.util.db.mapping;

/**
 * 静态 SQL 来源（不含动态标签；${} 在获取 BoundSql 时按参数求值）。
 */
public class RawSqlSource implements SqlSource {

    private final String sql;

    public RawSqlSource(String sql) {
        this.sql = sql;
    }

    public String getSql() {
        return sql;
    }

    @Override
    public BoundSql getBoundSql(Object parameterObject) {
        return SqlSourceBuilder.parse(sql, parameterObject, new java.util.HashMap<>());
    }
}
