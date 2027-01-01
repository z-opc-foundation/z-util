package com.zifang.util.db.sharding.rewrite;

import com.zifang.util.db.sharding.ShardingException;
import com.zifang.util.db.sharding.merge.ResultMerger;
import com.zifang.util.db.sharding.sql.SqlLexer;
import com.zifang.util.db.sharding.sql.SqlStatement;
import com.zifang.util.db.sharding.sql.SqlToken;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * SQL 改写器：逻辑表名 → 实际表名、AVG 拆成 SUM+COUNT、INSERT 注入分布式主键。
 */
public final class SqlRewriter {

    private SqlRewriter() {
    }

    /** 把 SQL 中「表引用位置」的逻辑表名替换为实际表名（基于词法 token，不误伤字面量/别名）。 */
    public static String rewriteTableName(String sql, String logicTable, String actualTable) {
        if (sql == null || logicTable == null || actualTable == null || logicTable.equalsIgnoreCase(actualTable)) {
            return sql;
        }
        List<SqlToken> tokens = SqlLexer.tokenize(sql);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        for (int i = 0; i < tokens.size(); i++) {
            SqlToken token = tokens.get(i);
            if (token.getType() == SqlToken.Type.WORD
                    && identifierEquals(token.getText(), logicTable)
                    && isTablePosition(tokens, i)) {
                sb.append(sql, last, token.getStart()).append(actualTable);
                last = token.getEnd();
            }
        }
        sb.append(sql.substring(last));
        return sb.toString();
    }

    private static boolean identifierEquals(String tokenText, String name) {
        String a = stripQuotes(tokenText);
        String b = stripQuotes(name);
        return a.equalsIgnoreCase(b);
    }

    private static String stripQuotes(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim();
        if (t.length() >= 2 && ((t.startsWith("`") && t.endsWith("`"))
                || (t.startsWith("\"") && t.endsWith("\"")))) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    private static boolean isTablePosition(List<SqlToken> tokens, int index) {
        if (index == 0) {
            return false;
        }
        SqlToken prev = tokens.get(index - 1);
        if (prev.isWord()) {
            String u = prev.upper();
            return "FROM".equals(u) || "JOIN".equals(u) || "UPDATE".equals(u) || "INTO".equals(u)
                    || "TABLE".equals(u) || "DELETE".equals(u) && index + 1 == tokens.size();
        }
        // DELETE FROM t / FROM a, t
        if (prev.isPunct(',')) {
            return afterFromClause(tokens, index);
        }
        // schema.table / catalog.schema.table 形式：取点号后的表名。
        // 向前跳过 `标识符 .` 链，链起点前若为表引入关键字（或 FROM 列表中的逗号）则仍是表位置，
        // 而列限定（如 t.col）链起点前不是表引入关键字，不会被改写。
        if (prev.isPunct('.')) {
            int i = index - 1;
            while (i >= 1 && tokens.get(i).isPunct('.') && tokens.get(i - 1).isWord()) {
                i -= 2;
            }
            if (i < 0) {
                return false;
            }
            SqlToken before = tokens.get(i);
            if (before.isWord()) {
                String u = before.upper();
                return "FROM".equals(u) || "JOIN".equals(u) || "UPDATE".equals(u)
                        || "INTO".equals(u) || "TABLE".equals(u);
            }
            if (before.isPunct(',')) {
                return afterFromClause(tokens, i);
            }
            return false;
        }
        return false;
    }

    private static boolean afterFromClause(List<SqlToken> tokens, int index) {
        for (int i = index - 1; i >= 0; i--) {
            SqlToken t = tokens.get(i);
            if (t.isWord()) {
                String u = t.upper();
                if ("FROM".equals(u) || "JOIN".equals(u)) {
                    return true;
                }
                if ("SELECT".equals(u) || "WHERE".equals(u) || "SET".equals(u) || "VALUES".equals(u)) {
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * AVG 改写：把 {@code AVG(col) [AS alias]} 换成 {@code SUM(col) AS <output>__sum, COUNT(col) AS <output>__count}，
     * 使分片结果可按「总 SUM / 总 COUNT」精确归并。DISTINCT 或无参数 AVG 不改写。
     */
    public static String rewriteAvg(SqlStatement stmt) {
        if (stmt == null || !stmt.isSelect() || !stmt.hasAggregation()) {
            return stmt == null ? null : stmt.getRawSql();
        }
        List<SqlStatement.SelectItem> avgItems = new ArrayList<SqlStatement.SelectItem>();
        List<Integer> avgIndexes = new ArrayList<Integer>();
        List<SqlStatement.SelectItem> allItems = stmt.getSelectItems();
        for (int i = 0; i < allItems.size(); i++) {
            SqlStatement.SelectItem item = allItems.get(i);
            if ("AVG".equals(item.getAggregate()) && !item.isAggregateDistinct()
                    && item.getAggregateArg() != null && !item.getAggregateArg().trim().isEmpty()
                    && item.getStartToken() >= 0 && item.getEndToken() >= 0) {
                avgItems.add(item);
                avgIndexes.add(i);
            }
        }
        if (avgItems.isEmpty()) {
            return stmt.getRawSql();
        }
        String sql = stmt.getRawSql();
        List<SqlToken> tokens = stmt.getTokens();
        List<int[]> spans = new ArrayList<int[]>();
        for (int k = 0; k < avgItems.size(); k++) {
            SqlStatement.SelectItem item = avgItems.get(k);
            int startPos = tokens.get(item.getStartToken()).getStart();
            int endIdx = item.getEndToken();
            if (endIdx + 2 < tokens.size() && tokens.get(endIdx + 1).is("AS")
                    && tokens.get(endIdx + 2).isWord()) {
                endIdx = endIdx + 2;
            } else if (endIdx + 1 < tokens.size() && tokens.get(endIdx + 1).isWord()
                    && !tokens.get(endIdx + 1).is("FROM")) {
                endIdx = endIdx + 1;
            }
            int endPos = tokens.get(endIdx).getEnd();
            spans.add(new int[]{startPos, endPos, k});
        }
        Collections.sort(spans, new Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Integer.compare(b[0], a[0]);
            }
        });
        StringBuilder sb = new StringBuilder(sql);
        for (int[] span : spans) {
            int k = span[2];
            SqlStatement.SelectItem item = avgItems.get(k);
            int itemIndex = avgIndexes.get(k);
            String arg = item.getAggregateArg();
            String replacement = "SUM(" + arg + ") AS " + ResultMerger.avgSumAlias(itemIndex)
                    + ", COUNT(" + arg + ") AS " + ResultMerger.avgCountAlias(itemIndex);
            sb.replace(span[0], span[1], replacement);
        }
        return sb.toString();
    }

    /**
     * 为 INSERT 注入分布式主键：在列清单末尾加主键列，在每个 VALUES 行末尾加字面量值。
     * 仅支持带显式列清单的 INSERT；无列清单请使用带表元数据的重载。
     */
    public static String injectGeneratedKey(SqlStatement stmt, String column, Object key) {
        return injectGeneratedKey(stmt, column, key, null);
    }

    /**
     * 为 INSERT 注入分布式主键，并在 INSERT 缺少显式列清单时结合表元数据推断列顺序。
     * <p>
     * 支持三种常见情形：
     * <ul>
     *   <li>带显式列清单：原有行为，直接在列清单和 VALUES 行末尾追加；</li>
     *   <li>无列清单且 VALUES 值数量 = 元数据列数 - 1：按元数据顺序补全非主键列清单并追加主键字面量；</li>
     *   <li>无列清单且 VALUES 值数量 = 元数据列数：补全元数据列清单；主键位置为 NULL/DEFAULT/字面量时替换为生成值，
     *       为占位符时保留原值（避免改变 ? 位置导致绑定错位）。</li>
     * </ul>
     *
     * @param tableColumns 逻辑表对应的实际表列名（按表定义顺序）；无列清单时必填
     */
    public static String injectGeneratedKey(SqlStatement stmt, String column, Object key, List<String> tableColumns) {
        if (stmt == null || !stmt.isInsert()) {
            throw new ShardingException("仅支持 INSERT 注入主键");
        }
        if (column == null || column.trim().isEmpty()) {
            throw new ShardingException("主键列不能为空");
        }
        String sql = stmt.getRawSql();
        if (stmt.getInsertValueSpans().isEmpty()) {
            throw new ShardingException("INSERT 缺少 VALUES，无法注入分布式主键: " + sql);
        }
        List<SqlToken> tokens = stmt.getTokens();
        String literal = sqlLiteral(key);
        List<int[]> insertions = new ArrayList<int[]>();
        List<String[]> replacements = new ArrayList<String[]>();

        if (stmt.getInsertColumns().isEmpty() || stmt.getInsertColumnsOpenToken() < 0) {
            // 无显式列清单：借助表元数据推断列顺序
            if (tableColumns == null || tableColumns.isEmpty()) {
                throw new ShardingException("INSERT 缺少显式列清单且无法获取表元数据，无法注入分布式主键 "
                        + column + "（表=" + stmt.getPrimaryTable() + "）: " + sql);
            }
            List<String> metaCols = new ArrayList<String>();
            for (String c : tableColumns) {
                if (c != null && !c.trim().isEmpty()) {
                    metaCols.add(stripQuotes(c.trim()));
                }
            }
            int keyPos = -1;
            for (int i = 0; i < metaCols.size(); i++) {
                if (metaCols.get(i).equalsIgnoreCase(stripQuotes(column.trim()))) {
                    keyPos = i;
                    break;
                }
            }
            if (keyPos < 0) {
                throw new ShardingException("表 " + stmt.getPrimaryTable() + " 的元数据中未找到主键列 "
                        + column + "，实际列=" + metaCols + "，SQL: " + sql);
            }
            List<int[]> firstRowCells = cellTokenSpans(tokens, stmt.getInsertValueSpans().get(0));
            int valueCount = firstRowCells.size();
            int colCount = metaCols.size();
            int valuesTokenIndex = findValuesKeywordIndex(tokens, stmt.getValuesStartToken());
            if (valuesTokenIndex < 0) {
                throw new ShardingException("无法定位 INSERT 的 VALUES 关键字，无法补充列清单: " + sql);
            }
            int columnsPos = tokens.get(valuesTokenIndex).getStart();
            if (valueCount == colCount - 1) {
                List<String> insertCols = new ArrayList<String>();
                for (int i = 0; i < colCount; i++) {
                    if (i != keyPos) {
                        insertCols.add(metaCols.get(i));
                    }
                }
                insertCols.add(metaCols.get(keyPos));
                insertions.add(new int[]{columnsPos, columnsPos, 2});
                // 标记列清单内容在应用时通过占位数组附加
                replacements.add(new String[]{"COL_LIST", String.join(", ", insertCols)});
                for (int[] span : stmt.getInsertValueSpans()) {
                    int closeIdx = span[1];
                    if (closeIdx < 0 || closeIdx >= tokens.size()) {
                        throw new ShardingException("无法定位 VALUES 行右括号: " + sql);
                    }
                    int pos = tokens.get(closeIdx).getStart();
                    insertions.add(new int[]{pos, pos, 3});
                }
            } else if (valueCount == colCount) {
                insertions.add(new int[]{columnsPos, columnsPos, 2});
                replacements.add(new String[]{"COL_LIST", String.join(", ", metaCols)});
                for (int[] span : stmt.getInsertValueSpans()) {
                    List<int[]> cells = cellTokenSpans(tokens, span);
                    if (cells.size() != colCount) {
                        throw new ShardingException("INSERT VALUES 各行列数不一致（期望 " + colCount + "，实际 "
                                + cells.size() + "）: " + sql);
                    }
                    int[] keyCell = cells.get(keyPos);
                    int startPos = tokens.get(keyCell[0]).getStart();
                    int endPos = tokens.get(keyCell[1] - 1).getEnd();
                    String cellText = sql.substring(startPos, endPos).trim();
                    boolean placeholder = cellText.startsWith("?") || cellText.startsWith(":");
                    if (!placeholder) {
                        replacements.add(new String[]{String.valueOf(startPos), String.valueOf(endPos), literal});
                    }
                }
            } else {
                throw new ShardingException("INSERT 无显式列清单且 VALUES 列数(" + valueCount
                        + ")与表 " + stmt.getPrimaryTable() + " 元数据列数(" + colCount
                        + "，主键=" + column + ")不匹配，无法安全注入分布式主键: " + sql);
            }
        } else {
            // 显式列清单：原有行为
            SqlToken close = tokens.get(stmt.getInsertColumnsCloseToken());
            insertions.add(new int[]{close.getStart(), close.getStart(), 1});
            for (int[] span : stmt.getInsertValueSpans()) {
                int closeIdx = span[1];
                if (closeIdx < 0 || closeIdx >= tokens.size()) {
                    throw new ShardingException("无法定位 VALUES 行右括号: " + sql);
                }
                int pos = tokens.get(closeIdx).getStart();
                insertions.add(new int[]{pos, pos, 0});
            }
        }

        // 应用替换（位置从大到小）
        Collections.sort(replacements, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                if (a[0].equals("COL_LIST") || b[0].equals("COL_LIST")) {
                    return 0;
                }
                return Integer.compare(Integer.parseInt(b[0]), Integer.parseInt(a[0]));
            }
        });
        StringBuilder sb = new StringBuilder(sql);
        for (String[] rep : replacements) {
            if ("COL_LIST".equals(rep[0])) {
                continue;
            }
            sb.replace(Integer.parseInt(rep[0]), Integer.parseInt(rep[1]), rep[2]);
        }
        Collections.sort(insertions, new Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Integer.compare(b[0], a[0]);
            }
        });
        String colListText = null;
        for (String[] rep : replacements) {
            if ("COL_LIST".equals(rep[0])) {
                colListText = rep[1];
                break;
            }
        }
        for (int[] ins : insertions) {
            if (ins[2] == 1) {
                sb.insert(ins[0], ", " + column);
            } else if (ins[2] == 2) {
                sb.insert(ins[0], "(" + colListText + ") ");
            } else if (ins[2] == 3) {
                sb.insert(ins[0], ", " + literal);
            } else {
                sb.insert(ins[0], ", " + literal);
            }
        }
        return sb.toString();
    }

    private static int findValuesKeywordIndex(List<SqlToken> tokens, int valuesStartToken) {
        if (valuesStartToken > 0 && valuesStartToken - 1 < tokens.size()) {
            SqlToken candidate = tokens.get(valuesStartToken - 1);
            if (candidate.is("VALUES") || candidate.is("VALUE")) {
                return valuesStartToken - 1;
            }
        }
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).is("VALUES") || tokens.get(i).is("VALUE")) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 按顶层逗号拆分 VALUES 单行（span 为 [内容起始 token, 右括号 token]），返回每个 cell 的 [start, end) token 下标。
     */
    private static List<int[]> cellTokenSpans(List<SqlToken> tokens, int[] span) {
        List<int[]> cells = new ArrayList<int[]>();
        int start = span[0];
        int endExclusive = Math.min(span[1], tokens.size());
        int depth = 0;
        int cellStart = start;
        for (int i = start; i < endExclusive; i++) {
            SqlToken t = tokens.get(i);
            if (t.isPunct('(') || t.isPunct('[')) {
                depth++;
            } else if (t.isPunct(')') || t.isPunct(']')) {
                depth--;
            } else if (t.isPunct(',') && depth == 0) {
                if (i > cellStart) {
                    cells.add(new int[]{cellStart, i});
                }
                cellStart = i + 1;
            }
        }
        if (cellStart < endExclusive) {
            cells.add(new int[]{cellStart, endExclusive});
        }
        return cells;
    }

    public static String sqlLiteral(Object value) {
        if (value == null) {
            return "NULL";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        String s = value.toString().replace("'", "''");
        return "'" + s + "'";
    }
}
