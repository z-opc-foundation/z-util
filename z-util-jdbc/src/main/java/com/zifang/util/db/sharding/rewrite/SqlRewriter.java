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
        // schema.table 形式：取点号后的表名
        if (prev.isPunct('.')) {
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
     * 仅支持带显式列清单的 INSERT。
     */
    public static String injectGeneratedKey(SqlStatement stmt, String column, Object key) {
        if (stmt == null || !stmt.isInsert()) {
            throw new ShardingException("仅支持 INSERT 注入主键");
        }
        if (column == null || column.trim().isEmpty()) {
            throw new ShardingException("主键列不能为空");
        }
        if (stmt.getInsertColumns().isEmpty() || stmt.getInsertColumnsOpenToken() < 0) {
            throw new ShardingException("INSERT 缺少显式列清单，无法注入分布式主键: " + stmt.getRawSql());
        }
        if (stmt.getInsertValueSpans().isEmpty()) {
            throw new ShardingException("INSERT 缺少 VALUES，无法注入分布式主键: " + stmt.getRawSql());
        }
        String sql = stmt.getRawSql();
        List<SqlToken> tokens = stmt.getTokens();
        String literal = sqlLiteral(key);
        List<int[]> insertions = new ArrayList<int[]>();
        // 列清单：紧跟右括号前插入 ", column"
        SqlToken close = tokens.get(stmt.getInsertColumnsCloseToken());
        String colInsert = ", " + column;
        // VALUES 行：每个右括号前插入 ", literal"
        for (int[] span : stmt.getInsertValueSpans()) {
            int closeIdx = span[1];
            if (closeIdx < 0 || closeIdx >= tokens.size()) {
                throw new ShardingException("无法定位 VALUES 行右括号: " + sql);
            }
            int pos = tokens.get(closeIdx).getStart();
            insertions.add(new int[]{pos, pos, 0});
        }
        insertions.add(new int[]{close.getStart(), close.getStart(), 1});
        Collections.sort(insertions, new Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Integer.compare(b[0], a[0]);
            }
        });
        StringBuilder sb = new StringBuilder(sql);
        for (int[] ins : insertions) {
            if (ins[2] == 1) {
                sb.insert(ins[0], colInsert);
            } else {
                sb.insert(ins[0], ", " + literal);
            }
        }
        return sb.toString();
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
