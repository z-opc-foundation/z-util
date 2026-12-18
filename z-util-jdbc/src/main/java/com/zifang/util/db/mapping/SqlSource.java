package com.zifang.util.db.mapping;

/**
 * SQL 来源：静态、模板或动态标签树，统一产出 {@link BoundSql}。
 */
public interface SqlSource {

    BoundSql getBoundSql(Object parameterObject);
}
