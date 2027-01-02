package com.zifang.util.db.mapping;

import com.zifang.util.db.scripting.DynamicContext;
import com.zifang.util.db.scripting.SqlNode;

/**
 * 动态 SQL 来源：先过标签树求值得到文本，再解析占位符。
 */
public class DynamicSqlSource implements SqlSource {

    private final SqlNode rootSqlNode;

    public DynamicSqlSource(SqlNode rootSqlNode) {
        this.rootSqlNode = rootSqlNode;
    }

    @Override
    public BoundSql getBoundSql(Object parameterObject) {
        DynamicContext context = new DynamicContext(parameterObject);
        rootSqlNode.apply(context);
        BoundSql boundSql = SqlSourceBuilder.parse(context.getSql(), parameterObject, context.getVariables());
        boundSql.setVariables(context.getVariables());
        return boundSql;
    }
}
