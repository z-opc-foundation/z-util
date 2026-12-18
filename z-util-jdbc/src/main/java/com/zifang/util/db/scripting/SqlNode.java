package com.zifang.util.db.scripting;

/** 动态 SQL 节点。 */
public interface SqlNode {
    boolean apply(DynamicContext context);
}
