package com.zifang.util.zlang.sql.engine.ast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * INSERT 语句 AST：{@code INSERT INTO table [(col, ...)] VALUES (expr, ...), (...)}。
 */
public class InsertStmt implements DmlStatement {

    private final String tableName;
    /** 显式列名列表；为空表示按目标表列顺序绑定。 */
    private final List<String> columns;
    /** 每行一组值表达式。 */
    private final List<List<Expression>> valueRows;

    public InsertStmt(String tableName, List<String> columns, List<List<Expression>> valueRows) {
        this.tableName = tableName;
        this.columns = columns != null ? Collections.unmodifiableList(new ArrayList<>(columns)) : Collections.emptyList();
        List<List<Expression>> rows = new ArrayList<>();
        if (valueRows != null) {
            for (List<Expression> row : valueRows) {
                rows.add(Collections.unmodifiableList(new ArrayList<>(row)));
            }
        }
        this.valueRows = Collections.unmodifiableList(rows);
    }

    @Override
    public String getTableName() {
        return tableName;
    }

    public List<String> getColumns() {
        return columns;
    }

    public List<List<Expression>> getValueRows() {
        return valueRows;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("INSERT INTO ").append(tableName);
        if (!columns.isEmpty()) {
            sb.append(" (").append(String.join(", ", columns)).append(')');
        }
        sb.append(" VALUES ");
        for (int i = 0; i < valueRows.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append('(');
            List<Expression> row = valueRows.get(i);
            for (int j = 0; j < row.size(); j++) {
                if (j > 0) sb.append(", ");
                sb.append(row.get(j));
            }
            sb.append(')');
        }
        return sb.toString();
    }
}
