package com.zifang.util.zlang.sql.engine.ast;

/**
 * DML 语句 AST 标记接口：INSERT / UPDATE / DELETE。
 * <p>
 * SELECT 语句仍由 {@link SelectStmt} 表示，两类语句通过 {@code SqlAstBuilder}
 * 的不同入口解析。
 */
public interface DmlStatement {

    /**
     * 目标表名。
     */
    String getTableName();
}
