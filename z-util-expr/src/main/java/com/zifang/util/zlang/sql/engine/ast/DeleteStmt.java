package com.zifang.util.zlang.sql.engine.ast;

/**
 * DELETE 语句 AST：{@code DELETE FROM table [WHERE condition]}。
 */
public class DeleteStmt implements DmlStatement {

    private final String tableName;
    private final Expression whereClause;

    public DeleteStmt(String tableName, Expression whereClause) {
        this.tableName = tableName;
        this.whereClause = whereClause;
    }

    @Override
    public String getTableName() {
        return tableName;
    }

    public Expression getWhereClause() {
        return whereClause;
    }

    @Override
    public String toString() {
        return "DELETE FROM " + tableName + (whereClause != null ? " WHERE " + whereClause : "");
    }
}
