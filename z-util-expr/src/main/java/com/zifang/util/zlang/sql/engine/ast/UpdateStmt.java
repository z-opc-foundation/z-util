package com.zifang.util.zlang.sql.engine.ast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * UPDATE 语句 AST：{@code UPDATE table SET col = expr, ... [WHERE condition]}。
 */
public class UpdateStmt implements DmlStatement {

    private final String tableName;
    private final List<Assignment> assignments;
    private final Expression whereClause;

    public UpdateStmt(String tableName, List<Assignment> assignments, Expression whereClause) {
        this.tableName = tableName;
        this.assignments = assignments != null
                ? Collections.unmodifiableList(new ArrayList<>(assignments)) : Collections.emptyList();
        this.whereClause = whereClause;
    }

    @Override
    public String getTableName() {
        return tableName;
    }

    public List<Assignment> getAssignments() {
        return assignments;
    }

    public Expression getWhereClause() {
        return whereClause;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("UPDATE ").append(tableName).append(" SET ");
        for (int i = 0; i < assignments.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(assignments.get(i));
        }
        if (whereClause != null) {
            sb.append(" WHERE ").append(whereClause);
        }
        return sb.toString();
    }

    /**
     * 单列赋值：{@code column = valueExpression}。
     */
    public static final class Assignment {
        private final String column;
        private final Expression value;

        public Assignment(String column, Expression value) {
            this.column = column;
            this.value = value;
        }

        public String getColumn() {
            return column;
        }

        public Expression getValue() {
            return value;
        }

        @Override
        public String toString() {
            return column + " = " + value;
        }
    }
}
