package com.zifang.util.db.sharding.sql;

import com.zifang.util.db.sharding.ShardingException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 分片路由用 SQL 解析器：支持 SELECT / INSERT / UPDATE / DELETE 的
 * 表名、列名、WHERE 条件树（AND/OR/括号）、GROUP BY / ORDER BY / LIMIT / 聚合函数，
 * 占位符（{@code ?} / {@code :name}）经 {@link ParameterBinder} 解析为具体取值。
 */
public final class SqlStatementParser {

    private static final Set<String> FROM_STOP = new HashSet<String>(
            Arrays.asList("WHERE", "GROUP", "ORDER", "LIMIT", "OFFSET", "HAVING", "UNION"));
    private static final Set<String> WHERE_STOP = new HashSet<String>(
            Arrays.asList("GROUP", "ORDER", "LIMIT", "OFFSET", "HAVING", "UNION"));

    private SqlStatementParser() {
    }

    public static SqlStatement parse(String sql) {
        return parse(sql, ParameterBinder.EMPTY);
    }

    public static SqlStatement parse(String sql, ParameterBinder binder) {
        List<SqlToken> tokens = SqlLexer.tokenize(sql);
        while (!tokens.isEmpty() && tokens.get(tokens.size() - 1).isPunct(';')) {
            tokens.remove(tokens.size() - 1);
        }
        if (tokens.isEmpty()) {
            throw new ShardingException("SQL 为空");
        }
        int[] questionIndex = buildQuestionIndex(tokens);
        SqlToken first = tokens.get(0);
        if (!first.isWord()) {
            throw new ShardingException("无法识别的 SQL 开头: " + first.getText());
        }
        SqlStatement stmt;
        switch (first.upper()) {
            case "SELECT":
                stmt = new SqlStatement(sql, tokens, SqlStatement.Type.SELECT);
                parseSelect(stmt);
                break;
            case "INSERT":
            case "REPLACE":
                stmt = new SqlStatement(sql, tokens, SqlStatement.Type.INSERT);
                parseInsert(stmt, binder, questionIndex);
                break;
            case "UPDATE":
                stmt = new SqlStatement(sql, tokens, SqlStatement.Type.UPDATE);
                parseUpdate(stmt);
                break;
            case "DELETE":
                stmt = new SqlStatement(sql, tokens, SqlStatement.Type.DELETE);
                parseDelete(stmt);
                break;
            case "CREATE":
            case "ALTER":
            case "DROP":
            case "TRUNCATE":
            case "SHOW":
            case "SET":
            case "USE":
                stmt = new SqlStatement(sql, tokens, SqlStatement.Type.DDL);
                break;
            default:
                stmt = new SqlStatement(sql, tokens, SqlStatement.Type.OTHER);
                break;
        }
        stmt.setBinder(binder == null ? ParameterBinder.EMPTY : binder);
        if (stmt.getWhereStartToken() >= 0) {
            // SELECT/UPDATE/DELETE 的 WHERE 解析依赖 binder；统一在此处用共享 binder 解析
            parseWhere(stmt, stmt.getWhereStartToken(), stmt.getWhereEndToken() + 1,
                    binder == null ? ParameterBinder.EMPTY : binder, questionIndex);
        }
        return stmt;
    }

    private static int[] buildQuestionIndex(List<SqlToken> tokens) {
        int[] idx = new int[tokens.size()];
        int cursor = 0;
        for (int i = 0; i < tokens.size(); i++) {
            idx[i] = -1;
            SqlToken t = tokens.get(i);
            if (t.getType() == SqlToken.Type.PARAM && t.is("?")) {
                idx[i] = cursor++;
            }
        }
        return idx;
    }

    // ------------------------------------------------------------------ SELECT

    private static void parseSelect(SqlStatement stmt) {
        List<SqlToken> tokens = stmt.getTokens();
        int n = tokens.size();
        int i = 1;
        if (i < n && tokens.get(i).is("DISTINCT")) {
            stmt.setDistinct(true);
            i++;
        }
        int fromIdx = findTopLevelWord(tokens, i, n, "FROM");
        if (fromIdx < 0) {
            return;
        }
        parseSelectItems(stmt, i, fromIdx);
        int fromEnd = findTopLevelStop(tokens, fromIdx + 1, n, FROM_STOP);
        if (fromEnd < 0) {
            fromEnd = n;
        }
        parseTableRefs(stmt, fromIdx + 1, fromEnd);
        stmt.setFromStartToken(fromIdx);
        stmt.setFromEndToken(fromEnd - 1);

        int whereIdx = findTopLevelWord(tokens, fromEnd, n, "WHERE");
        if (whereIdx >= 0) {
            int whereEnd = findTopLevelStop(tokens, whereIdx + 1, n, WHERE_STOP);
            if (whereEnd < 0) {
                whereEnd = n;
            }
            stmt.setWhereStartToken(whereIdx + 1);
            stmt.setWhereEndToken(whereEnd - 1);
        }
        int groupIdx = findTopLevelWord(tokens, 0, n, "GROUP");
        if (groupIdx >= 0 && groupIdx + 1 < n && tokens.get(groupIdx + 1).is("BY")) {
            int groupEnd = findTopLevelStop(tokens, groupIdx + 2, n, WHERE_STOP);
            if (groupEnd < 0) {
                groupEnd = n;
            }
            parseNameList(tokens, groupIdx + 2, groupEnd, stmt.getGroupBy());
        }
        int orderIdx = findTopLevelWord(tokens, 0, n, "ORDER");
        if (orderIdx >= 0 && orderIdx + 1 < n && tokens.get(orderIdx + 1).is("BY")) {
            int orderEnd = findTopLevelWord(tokens, orderIdx + 2, n, "LIMIT");
            int offIdx = findTopLevelWord(tokens, orderIdx + 2, n, "OFFSET");
            if (orderEnd < 0 || (offIdx >= 0 && offIdx < orderEnd)) {
                orderEnd = offIdx;
            }
            if (orderEnd < 0) {
                orderEnd = n;
            }
            parseOrderBy(stmt, orderIdx + 2, orderEnd);
            stmt.setOrderStartToken(orderIdx);
            stmt.setOrderEndToken(orderEnd - 1);
        }
        int limitIdx = findTopLevelWord(tokens, 0, n, "LIMIT");
        int offsetIdx = findTopLevelWord(tokens, 0, n, "OFFSET");
        if (limitIdx >= 0 && limitIdx + 1 < n && tokens.get(limitIdx + 1).getType() == SqlToken.Type.NUMBER) {
            stmt.setHasLimit(true);
            stmt.setLimit(Integer.parseInt(tokens.get(limitIdx + 1).getText()));
            int end = limitIdx + 1;
            if (limitIdx + 3 < n && tokens.get(limitIdx + 2).isPunct(',')
                    && tokens.get(limitIdx + 3).getType() == SqlToken.Type.NUMBER) {
                // LIMIT offset, count
                stmt.setOffset(Integer.parseInt(tokens.get(limitIdx + 1).getText()));
                stmt.setLimit(Integer.parseInt(tokens.get(limitIdx + 3).getText()));
                end = limitIdx + 3;
            } else if (offsetIdx >= 0 && offsetIdx + 1 < n
                    && tokens.get(offsetIdx + 1).getType() == SqlToken.Type.NUMBER) {
                stmt.setOffset(Integer.parseInt(tokens.get(offsetIdx + 1).getText()));
                end = offsetIdx + 1;
            }
            stmt.setLimitStartToken(limitIdx);
            stmt.setLimitEndToken(end);
        }
        scanSubquery(stmt);
    }

    private static void scanSubquery(SqlStatement stmt) {
        List<SqlToken> tokens = stmt.getTokens();
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).isPunct('(') && i + 1 < tokens.size() && tokens.get(i + 1).is("SELECT")) {
                if (stmt.getWhereStartToken() >= 0 && i >= stmt.getWhereStartToken()
                        && i <= stmt.getWhereEndToken()) {
                    stmt.setHasSubqueryInWhere(true);
                }
                if (stmt.getFromStartToken() >= 0 && i >= stmt.getFromStartToken() && i <= stmt.getFromEndToken()) {
                    // FROM 子查询：表引用已由 parseTableRefs 记录为 subquery，无逻辑表可路由
                    stmt.setHasSubqueryInWhere(true);
                }
                return;
            }
        }
    }

    private static void parseSelectItems(SqlStatement stmt, int start, int end) {
        List<SqlToken> tokens = stmt.getTokens();
        for (int[] span : splitTopLevel(tokens, start, end, ',')) {
            int s = span[0];
            int e = span[1];
            if (s >= e) {
                continue;
            }
            boolean wildcard = (e - s == 1 && tokens.get(s).isOperator("*"))
                    || (e - s >= 3 && tokens.get(e - 1).isOperator("*") && tokens.get(e - 2).isPunct('.'));
            int exprEnd = e;
            String alias = null;
            int asIdx = findTopLevelWord(tokens, s, e, "AS");
            if (asIdx >= 0 && asIdx + 1 < e) {
                alias = unquote(tokens.get(asIdx + 1).getText());
                exprEnd = asIdx;
            } else if (e - s >= 2) {
                SqlToken last = tokens.get(e - 1);
                SqlToken prev = tokens.get(e - 2);
                if (last.isWord() && !isKeyword(last) && (prev.isPunct(')') || prev.isWord() || prev.isPunct('.'))
                        && !tokens.get(e - 1).is("NULL")) {
                    // 裸别名：SELECT COUNT(*) cnt / SELECT a b
                    if (!(prev.isPunct('.') || prev.is("AS"))) {
                        alias = unquote(last.getText());
                        exprEnd = e - 1;
                    }
                }
            }
            String exprText = rawSpan(tokens, s, exprEnd);
            String aggregate = null;
            String aggregateArg = null;
            boolean aggDistinct = false;
            if (exprEnd - s >= 3 && tokens.get(s).isWord() && isAggregateName(tokens.get(s))
                    && tokens.get(s + 1).isPunct('(')) {
                int close = closingParen(tokens, s + 1);
                if (close == exprEnd - 1) {
                    aggregate = tokens.get(s).upper();
                    int argS = s + 2;
                    if (argS < close && tokens.get(argS).is("DISTINCT")) {
                        aggDistinct = true;
                        argS++;
                    }
                    aggregateArg = rawSpan(tokens, argS, close).trim();
                    stmt.getAggregateFunctions().add(aggregate);
                }
            }
            String outputName;
            if (alias != null) {
                outputName = alias;
            } else if (aggregate != null) {
                outputName = exprText;
            } else {
                outputName = defaultOutputName(exprText);
            }
            stmt.getSelectItems().add(new SqlStatement.SelectItem(exprText, outputName, aggregate,
                    aggregateArg == null ? null : unquote(aggregateArg), aggDistinct, wildcard, s, exprEnd - 1));
            if (!wildcard && aggregate == null) {
                if (exprEnd - s == 1 && tokens.get(s).isWord()) {
                    stmt.getSelectColumns().add(unquote(tokens.get(s).getText()));
                } else if (exprEnd - s == 3 && tokens.get(s).isWord() && tokens.get(s + 1).isPunct('.')
                        && tokens.get(s + 2).isWord()) {
                    stmt.getSelectColumns().add(unquote(tokens.get(s + 2).getText()));
                }
            }
        }
    }

    private static String defaultOutputName(String exprText) {
        String t = exprText.trim();
        if (t.contains(".")) {
            t = t.substring(t.lastIndexOf('.') + 1);
        }
        return t;
    }

    static boolean isAggregateName(SqlToken token) {
        if (token.getType() != SqlToken.Type.WORD) {
            return false;
        }
        String u = token.upper();
        return "COUNT".equals(u) || "SUM".equals(u) || "AVG".equals(u) || "MAX".equals(u) || "MIN".equals(u)
                || "GROUP_CONCAT".equals(u);
    }

    // ------------------------------------------------------------------ INSERT / UPDATE / DELETE

    private static void parseInsert(SqlStatement stmt, ParameterBinder binder, int[] questionIndex) {
        List<SqlToken> tokens = stmt.getTokens();
        int n = tokens.size();
        int i = 1;
        if (i < n && tokens.get(i).is("INTO")) {
            i++;
        }
        if (i >= n) {
            throw new ShardingException("无效的 INSERT 语句");
        }
        parseSingleTableRef(stmt, i);
        i++;
        if (i < n && tokens.get(i).isPunct('(')) {
            int close = closingParen(tokens, i);
            stmt.setInsertColumnsOpenToken(i);
            stmt.setInsertColumnsCloseToken(close);
            for (int[] c : splitTopLevel(tokens, i + 1, close, ',')) {
                if (c[0] < c[1]) {
                    String name = tokens.get(c[1] - 1).isPunct('.') ? null : unquote(tokens.get(c[1] - 1).getText());
                    if (c[1] - c[0] == 3 && tokens.get(c[0] + 1).isPunct('.')) {
                        name = unquote(tokens.get(c[0] + 2).getText());
                    }
                    if (name != null) {
                        stmt.getInsertColumns().add(name);
                    }
                }
            }
            i = close + 1;
        }
        if (i < n && (tokens.get(i).is("VALUES") || tokens.get(i).is("VALUE"))) {
            int valuesStart = i + 1;
            stmt.setValuesStartToken(valuesStart);
            stmt.setValuesEndToken(n - 1);
            int k = valuesStart;
            while (k < n) {
                if (tokens.get(k).isPunct('(')) {
                    int close = closingParen(tokens, k);
                    if (close < 0) {
                        throw new ShardingException("INSERT VALUES 括号未闭合");
                    }
                    stmt.getInsertValueSpans().add(new int[]{k + 1, close});
                    k = close + 1;
                    if (k >= n) {
                        break;
                    }
                    if (tokens.get(k).isPunct(',')) {
                        k++;
                    } else {
                        // 遇到 ON DUPLICATE KEY UPDATE / RETURNING 等尾随子句：停止扫描，
                        // 避免将其中的函数括号（如 VALUES(amount)）误判为额外的 VALUES 行
                        break;
                    }
                } else if (stmt.getInsertValueSpans().isEmpty()) {
                    k++;
                } else {
                    break;
                }
            }
            stmt.setBatchInsert(stmt.getInsertValueSpans().size() > 1);
            ParameterBinder b = binder == null ? ParameterBinder.EMPTY : binder;
            for (int[] span : stmt.getInsertValueSpans()) {
                List<Object> row = new ArrayList<Object>();
                for (int[] cell : splitTopLevel(tokens, span[0], span[1], ',')) {
                    row.add(resolveInsertCell(tokens, cell[0], cell[1], b, questionIndex));
                }
                stmt.getInsertValues().add(row);
            }
        }
    }

    private static Object resolveInsertCell(List<SqlToken> tokens, int s, int e, ParameterBinder binder,
                                            int[] questionIndex) {
        if (s >= e) {
            return null;
        }
        SqlToken t = tokens.get(s);
        if (e - s == 1) {
            if (t.getType() == SqlToken.Type.NUMBER) {
                return number(t.getText());
            }
            if (t.getType() == SqlToken.Type.STRING) {
                return unquoteString(t.getText());
            }
            if (t.is("NULL")) {
                return null;
            }
            if (t.is("TRUE")) {
                return Boolean.TRUE;
            }
            if (t.is("FALSE")) {
                return Boolean.FALSE;
            }
            if (t.getType() == SqlToken.Type.PARAM) {
                if (t.is("?")) {
                    int idx = questionIndex[s];
                    return binder.hasValueAt(idx) ? binder.valueAt(idx) : SqlStatement.UNRESOLVED;
                }
                String name = t.getText().substring(1);
                return binder.hasValueOf(name) ? binder.valueOf(name) : SqlStatement.UNRESOLVED;
            }
        }
        if (e - s == 2 && (t.isOperator("-") || t.isOperator("+"))
                && tokens.get(s + 1).getType() == SqlToken.Type.NUMBER) {
            Object nv = number(tokens.get(s + 1).getText());
            if (nv instanceof BigDecimal) {
                return t.isOperator("-") ? ((BigDecimal) nv).negate() : nv;
            }
            return t.isOperator("-") ? -((Number) nv).longValue() : nv;
        }
        return SqlStatement.UNRESOLVED;
    }

    private static void parseUpdate(SqlStatement stmt) {
        List<SqlToken> tokens = stmt.getTokens();
        int n = tokens.size();
        int i = 1;
        if (i >= n) {
            throw new ShardingException("无效的 UPDATE 语句");
        }
        parseSingleTableRef(stmt, i);
        i++;
        int setIdx = findTopLevelWord(tokens, i, n, "SET");
        if (setIdx >= 0) {
            int setEnd = findTopLevelWord(tokens, setIdx + 1, n, "WHERE");
            if (setEnd < 0) {
                setEnd = n;
            }
            stmt.setSetStartToken(setIdx);
            stmt.setSetEndToken(setEnd - 1);
            for (int[] span : splitTopLevel(tokens, setIdx + 1, setEnd, ',')) {
                int eq = -1;
                for (int k = span[0]; k < span[1]; k++) {
                    if (tokens.get(k).isOperator("=")) {
                        eq = k;
                        break;
                    }
                }
                if (eq > span[0]) {
                    stmt.getUpdateColumns().add(unquote(tokens.get(eq - 1).getText()));
                }
            }
        }
        int whereIdx = findTopLevelWord(tokens, i, n, "WHERE");
        if (whereIdx >= 0) {
            stmt.setWhereStartToken(whereIdx + 1);
            stmt.setWhereEndToken(n - 1);
        }
    }

    private static void parseDelete(SqlStatement stmt) {
        List<SqlToken> tokens = stmt.getTokens();
        int n = tokens.size();
        int i = 1;
        if (i < n && tokens.get(i).is("FROM")) {
            i++;
        }
        if (i >= n) {
            throw new ShardingException("无效的 DELETE 语句");
        }
        parseSingleTableRef(stmt, i);
        int whereIdx = findTopLevelWord(tokens, i, n, "WHERE");
        if (whereIdx >= 0) {
            stmt.setWhereStartToken(whereIdx + 1);
            stmt.setWhereEndToken(n - 1);
        }
    }

    // ------------------------------------------------------------------ FROM 表引用

    private static void parseTableRefs(SqlStatement stmt, int start, int end) {
        List<SqlToken> tokens = stmt.getTokens();
        int i = start;
        while (i < end) {
            SqlToken t = tokens.get(i);
            if (t.isPunct('(')) {
                int close = closingParen(tokens, i);
                boolean sub = i + 1 < close && tokens.get(i + 1).is("SELECT");
                String alias = null;
                int k = close + 1;
                if (k < end && tokens.get(k).is("AS")) {
                    k++;
                }
                if (k < end && tokens.get(k).isWord() && !isTableKeyword(tokens.get(k))) {
                    alias = unquote(tokens.get(k).getText());
                    k++;
                }
                if (sub) {
                    stmt.getTableRefs().add(new SqlStatement.TableRef(null, alias, true, t));
                }
                i = k;
                continue;
            }
            if (t.isWord() && !isTableKeyword(t) && !t.isPunct(',')) {
                if (i > start && tokens.get(i - 1).isPunct(',')) {
                    // 前一个表已记录，继续解析
                }
                String tableName = unquote(t.getText());
                SqlToken tableToken = t;
                int k = i + 1;
                if (k + 1 < end && tokens.get(k).isPunct('.') && tokens.get(k + 1).isWord()) {
                    tableName = unquote(tokens.get(k + 1).getText());
                    tableToken = tokens.get(k + 1);
                    k += 2;
                }
                String alias = null;
                if (k < end && tokens.get(k).is("AS")) {
                    k++;
                }
                if (k < end && tokens.get(k).isWord() && !isTableKeyword(tokens.get(k))) {
                    alias = unquote(tokens.get(k).getText());
                    k++;
                }
                stmt.getTableRefs().add(new SqlStatement.TableRef(tableName, alias, false, tableToken));
                i = k;
                continue;
            }
            i++;
        }
    }

    private static void parseSingleTableRef(SqlStatement stmt, int start) {
        List<SqlToken> tokens = stmt.getTokens();
        int i = start;
        String tableName = unquote(tokens.get(i).getText());
        SqlToken tableToken = tokens.get(i);
        i++;
        if (i + 1 < tokens.size() && tokens.get(i).isPunct('.') && tokens.get(i + 1).isWord()) {
            tableName = unquote(tokens.get(i + 1).getText());
            tableToken = tokens.get(i + 1);
            i += 2;
        }
        String alias = null;
        if (i < tokens.size() && tokens.get(i).is("AS")) {
            i++;
        }
        if (i < tokens.size() && tokens.get(i).isWord() && !isTableKeyword(tokens.get(i))
                && !tokens.get(i).is("SET") && !tokens.get(i).is("VALUES") && !tokens.get(i).is("VALUE")
                && !tokens.get(i).is("WHERE")) {
            alias = unquote(tokens.get(i).getText());
        }
        stmt.getTableRefs().add(new SqlStatement.TableRef(tableName, alias, false, tableToken));
    }

    private static boolean isTableKeyword(SqlToken t) {
        String u = t.upper();
        return "JOIN".equals(u) || "INNER".equals(u) || "LEFT".equals(u) || "RIGHT".equals(u)
                || "FULL".equals(u) || "CROSS".equals(u) || "ON".equals(u) || "AS".equals(u)
                || "USING".equals(u) || "OUTER".equals(u);
    }

    // ------------------------------------------------------------------ WHERE 条件树

    private static void parseWhere(SqlStatement stmt, int start, int end, ParameterBinder binder,
                                   int[] questionIndex) {
        ConditionParser parser = new ConditionParser(stmt.getTokens(), start, end, binder, questionIndex);
        stmt.setWhere(parser.parse());
    }

    private static final class ConditionParser {
        private final List<SqlToken> tokens;
        private final int start;
        private final int end;
        private final ParameterBinder binder;
        private final int[] questionIndex;
        private int pos;

        ConditionParser(List<SqlToken> tokens, int start, int end, ParameterBinder binder, int[] questionIndex) {
            this.tokens = tokens;
            this.start = start;
            this.end = end;
            this.binder = binder;
            this.questionIndex = questionIndex;
            this.pos = start;
        }

        SqlStatement.Condition parse() {
            if (pos >= end) {
                return null;
            }
            SqlStatement.Condition c = parseOr();
            if (c != null && pos < end) {
                List<SqlStatement.Condition> parts = new ArrayList<SqlStatement.Condition>();
                parts.add(c);
                parts.add(SqlStatement.Condition.other());
                return SqlStatement.Condition.logical("AND", parts);
            }
            return c;
        }

        private SqlStatement.Condition parseOr() {
            List<SqlStatement.Condition> parts = new ArrayList<SqlStatement.Condition>();
            SqlStatement.Condition left = parseAnd();
            if (left != null) {
                parts.add(left);
            }
            while (pos < end && tokens.get(pos).is("OR")) {
                pos++;
                SqlStatement.Condition right = parseAnd();
                if (right != null) {
                    parts.add(right);
                }
            }
            if (parts.isEmpty()) {
                return null;
            }
            return parts.size() == 1 ? parts.get(0) : SqlStatement.Condition.logical("OR", parts);
        }

        private SqlStatement.Condition parseAnd() {
            List<SqlStatement.Condition> parts = new ArrayList<SqlStatement.Condition>();
            SqlStatement.Condition left = parsePredicate();
            if (left != null) {
                parts.add(left);
            }
            while (pos < end && tokens.get(pos).is("AND")) {
                pos++;
                SqlStatement.Condition right = parsePredicate();
                if (right != null) {
                    parts.add(right);
                }
            }
            if (parts.isEmpty()) {
                return null;
            }
            return parts.size() == 1 ? parts.get(0) : SqlStatement.Condition.logical("AND", parts);
        }

        private SqlStatement.Condition parsePredicate() {
            if (pos >= end) {
                return null;
            }
            SqlToken t = tokens.get(pos);
            if (t.is("NOT")) {
                pos++;
                parsePredicate();
                return SqlStatement.Condition.other();
            }
            if (t.is("EXISTS")) {
                pos++;
                if (pos < end && tokens.get(pos).isPunct('(')) {
                    int close = closingParen(tokens, pos);
                    pos = close < 0 || close >= end ? end : close + 1;
                }
                consumeTail();
                return SqlStatement.Condition.other();
            }
            if (t.isPunct('(')) {
                int close = closingParen(tokens, pos);
                if (close < 0 || close > end) {
                    pos = end;
                    return SqlStatement.Condition.other();
                }
                if (pos + 1 < close && tokens.get(pos + 1).is("SELECT")) {
                    pos = close + 1;
                    consumeTail();
                    return SqlStatement.Condition.other();
                }
                ConditionParser inner = new ConditionParser(tokens, pos + 1, close, binder, questionIndex);
                SqlStatement.Condition innerCond = inner.parse();
                pos = close + 1;
                consumeTail();
                return innerCond == null ? SqlStatement.Condition.other() : innerCond;
            }
            if (t.isPunct('!')) {
                pos++;
                consumeTail();
                return SqlStatement.Condition.other();
            }
            // 列引用：col / t.col
            String column = null;
            int q;
            if (t.isWord()) {
                column = unquote(t.getText());
                q = pos + 1;
                if (q + 1 < end && tokens.get(q).isPunct('.') && tokens.get(q + 1).isWord()) {
                    column = unquote(tokens.get(q + 1).getText());
                    q += 2;
                }
            } else if (t.isPunct('.') && pos + 1 < end && tokens.get(pos + 1).isWord()) {
                column = unquote(tokens.get(pos + 1).getText());
                q = pos + 2;
            } else {
                skipPredicate();
                return SqlStatement.Condition.other();
            }
            if (q >= end) {
                pos = end;
                return SqlStatement.Condition.other();
            }
            SqlToken op = tokens.get(q);
            if (op.getType() != SqlToken.Type.OPERATOR && !op.isWord()) {
                skipPredicate();
                return SqlStatement.Condition.other();
            }
            String opText = op.upper();
            pos = q + 1;
            if ("IS".equals(opText)) {
                if (pos < end && tokens.get(pos).is("NOT")) {
                    pos++;
                }
                if (pos < end && tokens.get(pos).is("NULL")) {
                    pos++;
                }
                consumeTail();
                return SqlStatement.Condition.other();
            }
            boolean negated = false;
            if (pos < end && tokens.get(pos).is("NOT")) {
                negated = true;
                pos++;
                if (pos >= end) {
                    consumeTail();
                    return SqlStatement.Condition.other();
                }
                opText = tokens.get(pos).upper();
                pos++;
            }
            if ("LIKE".equals(opText) || "REGEXP".equals(opText) || "RLIKE".equals(opText)
                    || "BETWEEN".equals(opText) && negated) {
                skipOneOperand();
                consumeTail();
                return SqlStatement.Condition.other();
            }
            if ("IN".equals(opText)) {
                List<Object> values = parseInValues();
                consumeTail();
                if (negated || values == null || values.contains(SqlStatement.UNRESOLVED)) {
                    return SqlStatement.Condition.other();
                }
                return SqlStatement.Condition.in(column, values, false);
            }
            if ("BETWEEN".equals(opText)) {
                Operand low = parseOperand();
                if (pos < end && tokens.get(pos).is("AND")) {
                    pos++;
                }
                Operand high = parseOperand();
                consumeTail();
                if (negated || low == null || high == null || low.value == SqlStatement.UNRESOLVED
                        || high.value == SqlStatement.UNRESOLVED) {
                    return SqlStatement.Condition.other();
                }
                return SqlStatement.Condition.range(column, ">=", low.value, "<=", high.value);
            }
            if ("=".equals(opText) || "==".equals(opText)) {
                Operand value = parseOperand();
                consumeTail();
                if (negated || value == null || !value.literal || value.value == SqlStatement.UNRESOLVED
                        || value.value == null) {
                    return SqlStatement.Condition.other();
                }
                return SqlStatement.Condition.value(column, "=", value.value);
            }
            if (">=".equals(opText) || ">".equals(opText)) {
                Operand value = parseOperand();
                consumeTail();
                if (negated || value == null || !value.literal || value.value == SqlStatement.UNRESOLVED
                        || value.value == null) {
                    return SqlStatement.Condition.other();
                }
                return SqlStatement.Condition.range(column, opText, value.value, "<", null);
            }
            if ("<=".equals(opText) || "<".equals(opText)) {
                Operand value = parseOperand();
                consumeTail();
                if (negated || value == null || !value.literal || value.value == SqlStatement.UNRESOLVED
                        || value.value == null) {
                    return SqlStatement.Condition.other();
                }
                return SqlStatement.Condition.range(column, ">", null, opText, value.value);
            }
            if ("!=".equals(opText) || "<>".equals(opText)) {
                skipOneOperand();
                consumeTail();
                return SqlStatement.Condition.other();
            }
            skipPredicate();
            return SqlStatement.Condition.other();
        }

        private void consumeTail() {
            if (pos < end) {
                SqlToken t = tokens.get(pos);
                if (t.is("AND") || t.is("OR") || t.isPunct(')')) {
                    return;
                }
                skipPredicate();
            }
        }

        private void skipOneOperand() {
            if (pos >= end) {
                return;
            }
            if (tokens.get(pos).isPunct('(')) {
                int close = closingParen(tokens, pos);
                pos = close < 0 || close >= end ? end : close + 1;
                return;
            }
            pos++;
            if (pos < end && tokens.get(pos).isPunct('.') && pos + 1 < end) {
                pos += 2;
            }
        }

        private void skipPredicate() {
            int depth = 0;
            while (pos < end) {
                SqlToken t = tokens.get(pos);
                if (t.isPunct('(')) {
                    depth++;
                } else if (t.isPunct(')')) {
                    if (depth == 0) {
                        return;
                    }
                    depth--;
                } else if (depth == 0 && (t.is("AND") || t.is("OR"))) {
                    return;
                }
                pos++;
            }
        }

        private List<Object> parseInValues() {
            if (pos >= end || !tokens.get(pos).isPunct('(')) {
                return null;
            }
            int close = closingParen(tokens, pos);
            if (close < 0 || close >= end) {
                pos = end;
                return null;
            }
            if (pos + 1 < close && tokens.get(pos + 1).is("SELECT")) {
                pos = close + 1;
                return null;
            }
            List<Object> values = new ArrayList<Object>();
            for (int[] span : splitTopLevel(tokens, pos + 1, close, ',')) {
                Operand op = operandAt(span[0], span[1]);
                values.add(op == null ? SqlStatement.UNRESOLVED : op.value);
            }
            pos = close + 1;
            return values;
        }

        private Operand parseOperand() {
            if (pos >= end) {
                return null;
            }
            int startPos = pos;
            SqlToken t = tokens.get(pos);
            if (t.isOperator("-") || t.isOperator("+")) {
                if (pos + 1 < end && tokens.get(pos + 1).getType() == SqlToken.Type.NUMBER) {
                    pos++;
                    Operand inner = parseOperand();
                    if (inner == null || inner.value == SqlStatement.UNRESOLVED || inner.value == null) {
                        return inner;
                    }
                    if (t.isOperator("-") && inner.value instanceof Number) {
                        return new Operand(negate(inner.value), true);
                    }
                    return inner;
                }
            }
            if (t.isPunct('(')) {
                int close = closingParen(tokens, pos);
                if (close < 0 || close >= end) {
                    pos = end;
                    return new Operand(SqlStatement.UNRESOLVED, false);
                }
                Operand op = operandAt(pos + 1, close);
                pos = close + 1;
                if (pos < end && isArithmetic(tokens.get(pos))) {
                    pos = startPos;
                    skipExpression();
                    return new Operand(SqlStatement.UNRESOLVED, false);
                }
                if (op == null) {
                    return new Operand(SqlStatement.UNRESOLVED, false);
                }
                return op;
            }
            Operand op = operandAt(pos, pos + 1);
            if (op != null) {
                pos++;
                if (pos < end && isArithmetic(tokens.get(pos))) {
                    pos = startPos;
                    skipExpression();
                    return new Operand(SqlStatement.UNRESOLVED, false);
                }
                return op;
            }
            skipExpression();
            return new Operand(SqlStatement.UNRESOLVED, false);
        }

        private void skipExpression() {
            int depth = 0;
            while (pos < end) {
                SqlToken t = tokens.get(pos);
                if (t.isPunct('(')) {
                    depth++;
                } else if (t.isPunct(')')) {
                    if (depth == 0) {
                        return;
                    }
                    depth--;
                } else if (depth == 0 && (t.is("AND") || t.is("OR"))) {
                    return;
                }
                pos++;
            }
        }

        private Operand operandAt(int s, int e) {
            if (s >= e) {
                return null;
            }
            SqlToken t = tokens.get(s);
            if (e - s == 2 && (t.isOperator("-") || t.isOperator("+"))
                    && tokens.get(s + 1).getType() == SqlToken.Type.NUMBER) {
                Object num = number(tokens.get(s + 1).getText());
                return new Operand(t.isOperator("-") ? negate(num) : num, true);
            }
            if (e - s == 2 && (t.isOperator("-") || t.isOperator("+"))
                    && tokens.get(s + 1).getType() == SqlToken.Type.PARAM) {
                Operand inner = operandAt(s + 1, e);
                if (inner != null && inner.value instanceof Number && t.isOperator("-")) {
                    return new Operand(negate(inner.value), true);
                }
                return inner;
            }
            if (e - s != 1) {
                return null;
            }
            if (t.getType() == SqlToken.Type.NUMBER) {
                return new Operand(number(t.getText()), true);
            }
            if (t.getType() == SqlToken.Type.STRING) {
                return new Operand(unquoteString(t.getText()), true);
            }
            if (t.getType() == SqlToken.Type.PARAM) {
                if (t.is("?")) {
                    int idx = questionIndex[s];
                    if (idx < 0 || !binder.hasValueAt(idx)) {
                        return new Operand(SqlStatement.UNRESOLVED, true);
                    }
                    return new Operand(binder.valueAt(idx), true);
                }
                String name = t.getText().substring(1);
                if (!binder.hasValueOf(name)) {
                    return new Operand(SqlStatement.UNRESOLVED, true);
                }
                return new Operand(binder.valueOf(name), true);
            }
            if (t.is("NULL")) {
                return new Operand(null, true);
            }
            if (t.is("TRUE")) {
                return new Operand(Boolean.TRUE, true);
            }
            if (t.is("FALSE")) {
                return new Operand(Boolean.FALSE, true);
            }
            if (t.isWord() && !isKeyword(t)) {
                return new Operand(t.getText(), false);
            }
            return null;
        }

        private boolean isArithmetic(SqlToken t) {
            return t.getType() == SqlToken.Type.OPERATOR
                    && ("+".equals(t.getText()) || "-".equals(t.getText()) || "*".equals(t.getText())
                    || "/".equals(t.getText()) || "%".equals(t.getText()));
        }
    }

    private static Object negate(Object value) {
        if (value instanceof BigDecimal) {
            return ((BigDecimal) value).negate();
        }
        if (value instanceof Number) {
            return -((Number) value).longValue();
        }
        return value;
    }

    private static final class Operand {
        final Object value;
        final boolean literal;

        Operand(Object value, boolean literal) {
            this.value = value;
            this.literal = literal;
        }
    }

    // ------------------------------------------------------------------ 公用 token 工具

    private static boolean isKeyword(SqlToken t) {
        String u = t.upper();
        return "AND".equals(u) || "OR".equals(u) || "NOT".equals(u) || "IN".equals(u)
                || "BETWEEN".equals(u) || "LIKE".equals(u) || "IS".equals(u) || "NULL".equals(u)
                || "TRUE".equals(u) || "FALSE".equals(u) || "SELECT".equals(u) || "FROM".equals(u)
                || "EXISTS".equals(u) || "CASE".equals(u) || "WHEN".equals(u) || "THEN".equals(u)
                || "ELSE".equals(u) || "END".equals(u) || "AS".equals(u) || "DISTINCT".equals(u);
    }

    private static int findTopLevelWord(List<SqlToken> tokens, int start, int end, String word) {
        int depth = 0;
        for (int i = start; i < end; i++) {
            SqlToken t = tokens.get(i);
            if (t.isPunct('(')) {
                depth++;
            } else if (t.isPunct(')')) {
                depth--;
            } else if (depth == 0 && t.is(word)) {
                if (("GROUP".equals(word) || "ORDER".equals(word))
                        && !(i + 1 < end && tokens.get(i + 1).is("BY"))) {
                    continue;
                }
                return i;
            }
        }
        return -1;
    }

    private static int findTopLevelStop(List<SqlToken> tokens, int start, int end, Set<String> stopWords) {
        int depth = 0;
        for (int i = start; i < end; i++) {
            SqlToken t = tokens.get(i);
            if (t.isPunct('(')) {
                depth++;
            } else if (t.isPunct(')')) {
                if (depth == 0) {
                    return i;
                }
                depth--;
            } else if (depth == 0 && t.isWord()) {
                String u = t.upper();
                if (stopWords.contains(u)) {
                    if (("GROUP".equals(u) || "ORDER".equals(u))
                            && !(i + 1 < end && tokens.get(i + 1).is("BY"))) {
                        continue;
                    }
                    return i;
                }
            }
        }
        return -1;
    }

    private static int closingParen(List<SqlToken> tokens, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < tokens.size(); i++) {
            SqlToken t = tokens.get(i);
            if (t.isPunct('(')) {
                depth++;
            } else if (t.isPunct(')')) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** 按顶层分隔符切分，返回 [start,end) token 下标区间。 */
    private static List<int[]> splitTopLevel(List<SqlToken> tokens, int start, int end, char sep) {
        List<int[]> spans = new ArrayList<int[]>();
        int depth = 0;
        int s = start;
        for (int i = start; i < end; i++) {
            SqlToken t = tokens.get(i);
            if (t.isPunct('(')) {
                depth++;
            } else if (t.isPunct(')')) {
                depth--;
            } else if (depth == 0 && t.isPunct(sep)) {
                spans.add(new int[]{s, i});
                s = i + 1;
            }
        }
        spans.add(new int[]{s, end});
        return spans;
    }

    private static void parseNameList(List<SqlToken> tokens, int start, int end, List<String> out) {
        for (int[] span : splitTopLevel(tokens, start, end, ',')) {
            if (span[0] >= span[1]) {
                continue;
            }
            int last = span[1] - 1;
            String name = unquote(tokens.get(last).getText());
            out.add(name);
        }
    }

    private static void parseOrderBy(SqlStatement stmt, int start, int end) {
        List<SqlToken> tokens = stmt.getTokens();
        for (int[] span : splitTopLevel(tokens, start, end, ',')) {
            if (span[0] >= span[1]) {
                continue;
            }
            int e = span[1];
            boolean desc = false;
            if (e - 1 > span[0] && tokens.get(e - 1).is("DESC")) {
                desc = true;
                e--;
            } else if (e - 1 > span[0] && tokens.get(e - 1).is("ASC")) {
                e--;
            }
            String column = rawSpan(tokens, span[0], e).trim();
            if (column.contains(".")) {
                column = column.substring(column.lastIndexOf('.') + 1);
            }
            stmt.getOrderBy().add(new SqlStatement.OrderItem(unquote(column), desc));
        }
    }

    static String rawSpan(List<SqlToken> tokens, int start, int end) {
        if (start >= end) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end; i++) {
            if (i > start) {
                sb.append(' ');
            }
            sb.append(tokens.get(i).getText());
        }
        return sb.toString();
    }

    private static Object number(String text) {
        if (text.contains(".") || text.indexOf('e') >= 0 || text.indexOf('E') >= 0) {
            return new BigDecimal(text);
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return new BigDecimal(text);
        }
    }

    private static String unquote(String text) {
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

    private static String unquoteString(String text) {
        if (text == null || text.length() < 2) {
            return text;
        }
        String body = text.substring(1, text.length() - 1);
        return body.replace("''", "'").replace("\\'", "'").replace("\\\\", "\\");
    }
}
