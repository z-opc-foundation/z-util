package com.zifang.util.zlang.sql.engine;

import com.zifang.util.dsl.g4.DynamicLexer;
import com.zifang.util.dsl.token.Token;
import com.zifang.util.zlang.sql.SqlException;
import com.zifang.util.zlang.sql.engine.ast.*;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * SQL AST 构建器。
 * <p>
 * 使用 DynamicLexer 对 SQL 文本进行词法分析，
 * 然后通过递归下降解析构建 AST。
 * <p>
 * 表达式优先级（由低到高）：
 * OR → AND → NOT → 比较/LIKE/BETWEEN/IN/IS → 算术加减 → 算术乘除 → 一元 → 原子
 */
public class SqlAstBuilder {

    private static final String G4_PATH = "/g4/SQLLexer.g4";

    /**
     * 每线程复用一个已加载 G4 的词法器：加载要读资源并重新解析、编译约 70 条正则，
     * 曾让每条 SQL 语句都付一次词法编译成本。DynamicLexer 的 G4 定义只读，
     * setInput+tokenize 会重置输入与位置状态，按线程隔离复用安全。
     * 注意：本 ThreadLocal 不做 remove（复用即目的）；容器按类加载器卸载本类的场景
     * 需在卸载前自行清理，否则已编译词法器会随线程滞留。
     */
    private static final ThreadLocal<DynamicLexer> LEXER = ThreadLocal.withInitial(() -> {
        DynamicLexer lexer = new DynamicLexer();
        lexer.loadG4(loadG4());
        return lexer;
    });

    private Token[] tokens;
    private int pos;

    /**
     * 解析 SQL 文本，返回 SELECT 语句 AST（UNION 分支挂在首分支的 unions 上）。
     */
    public SelectStmt parse(String sql) {
        this.tokens = tokenize(sql);
        this.pos = 0;
        SelectStmt stmt = parseSelect();
        expectEOF();
        return stmt;
    }

    /**
     * 解析 DML 语句（INSERT / UPDATE / DELETE），返回对应的 DML AST。
     *
     * @param sql SQL 文本
     * @return INSERT / UPDATE / DELETE AST
     * @throws SqlException 不是 DML 语句或语法错误
     */
    public DmlStatement parseDml(String sql) {
        this.tokens = tokenize(sql);
        this.pos = 0;
        Token first = peek();
        if (first == null) {
            throw new SqlException("SQL 语句为空");
        }
        DmlStatement stmt;
        switch (first.getTokenName()) {
            case "INSERT":
                stmt = parseInsertStmt();
                break;
            case "UPDATE":
                stmt = parseUpdateStmt();
                break;
            case "DELETE":
                stmt = parseDeleteStmt();
                break;
            default:
                throw new SqlException("仅支持 INSERT / UPDATE / DELETE DML 语句，实际开头: " + first.getText());
        }
        expectEOF();
        return stmt;
    }

    /**
     * 解析 INSERT 语句。
     */
    public InsertStmt parseInsert(String sql) {
        this.tokens = tokenize(sql);
        this.pos = 0;
        return parseInsertStmt();
    }

    /**
     * 解析 UPDATE 语句。
     */
    public UpdateStmt parseUpdate(String sql) {
        this.tokens = tokenize(sql);
        this.pos = 0;
        return parseUpdateStmt();
    }

    /**
     * 解析 DELETE 语句。
     */
    public DeleteStmt parseDelete(String sql) {
        this.tokens = tokenize(sql);
        this.pos = 0;
        return parseDeleteStmt();
    }

    // ==================== DML 语句解析 ====================

    private InsertStmt parseInsertStmt() {
        expect("INSERT");
        // INTO 不是保留 token，按 ID 文本识别（兼容省略 INTO 的简写）
        if (check("ID") && "INTO".equalsIgnoreCase(peek().getText())) {
            advance();
        }
        String tableName = expect("ID").getText();

        List<String> columns = new ArrayList<>();
        // INSERT INTO t (col1, col2) VALUES ...；表名后的 LPAREN 一定是列清单，
        // 因为 VALUES 关键字（ID）必须先出现
        if (match("LPAREN")) {
            columns.add(expect("ID").getText());
            while (match("COMMA")) {
                columns.add(expect("ID").getText());
            }
            expect("RPAREN");
        }

        Token valuesToken = expect("ID");
        if (!"VALUES".equalsIgnoreCase(valuesToken.getText())) {
            throw new SqlException("INSERT 语句缺少 VALUES，遇到: " + valuesToken.getText());
        }

        List<List<Expression>> valueRows = new ArrayList<>();
        do {
            expect("LPAREN");
            valueRows.add(new ArrayList<>(parseCommaSeparatedExprs()));
            expect("RPAREN");
        } while (match("COMMA"));
        consumeOptionalSemicolon();
        return new InsertStmt(tableName, columns, valueRows);
    }

    private UpdateStmt parseUpdateStmt() {
        expect("UPDATE");
        String tableName = expect("ID").getText();
        // 可选表别名（SQL 允许 UPDATE t AS a SET ...），虚拟表执行时忽略别名
        if (match("AS")) {
            expect("ID");
        } else if (check("ID") && !"SET".equalsIgnoreCase(peek().getText())) {
            advance();
        }
        Token setToken = expect("ID");
        if (!"SET".equalsIgnoreCase(setToken.getText())) {
            throw new SqlException("UPDATE 语句缺少 SET，遇到: " + setToken.getText());
        }

        List<UpdateStmt.Assignment> assignments = new ArrayList<>();
        do {
            String column = expect("ID").getText();
            // 支持 t.col 形式
            if (match("DOT")) {
                column = expect("ID").getText();
            }
            if (!match("EQ")) {
                Token found = peek();
                String actual = found == null ? "<EOF>" : found.getText() + " (" + found.getTokenName() + ")";
                throw new SqlException("UPDATE 赋值期望 =，但遇到 " + actual);
            }
            Expression value = parseExpression();
            assignments.add(new UpdateStmt.Assignment(column, value));
        } while (match("COMMA"));

        Expression where = null;
        if (match("WHERE")) {
            where = parseExpression();
        }
        consumeOptionalSemicolon();
        return new UpdateStmt(tableName, assignments, where);
    }

    private DeleteStmt parseDeleteStmt() {
        expect("DELETE");
        if (!match("FROM")) {
            Token found = peek();
            String actual = found == null ? "<EOF>" : found.getText() + " (" + found.getTokenName() + ")";
            throw new SqlException("DELETE 语句缺少 FROM，遇到 " + actual);
        }
        String tableName = expect("ID").getText();
        Expression where = null;
        if (match("WHERE")) {
            where = parseExpression();
        }
        consumeOptionalSemicolon();
        return new DeleteStmt(tableName, where);
    }

    private void consumeOptionalSemicolon() {
        match("SEMI");
    }

    // ==================== 词法分析 ====================

    private Token[] tokenize(String sql) {
        if (sql == null || sql.trim().isEmpty()) {
            throw new SqlException("SQL 语句为空");
        }
        try {
            DynamicLexer lexer = LEXER.get();
            lexer.setInput(sql);
            List<Token> rawTokens = lexer.tokenize();
            return rawTokens.toArray(new Token[0]);
        } catch (Exception e) {
            throw new SqlException("SQL 词法分析失败: " + e.getMessage(), e);
        }
    }

    private static String loadG4() {
        try (InputStream is = SqlAstBuilder.class.getResourceAsStream(G4_PATH)) {
            if (is == null) throw new SqlException("G4 文件未找到: " + G4_PATH);
            return new String(is.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (SqlException e) {
            throw e;
        } catch (Exception e) {
            throw new SqlException("加载 G4 文件失败: " + e.getMessage(), e);
        }
    }

    // ==================== Token 辅助方法 ====================

    private Token peek() {
        if (pos >= tokens.length) return null;
        return tokens[pos];
    }

    private Token advance() {
        if (pos >= tokens.length) return null;
        return tokens[pos++];
    }

    private boolean check(String tokenName) {
        Token t = peek();
        return t != null && t.getTokenName().equals(tokenName);
    }

    private boolean match(String tokenName) {
        if (check(tokenName)) {
            pos++;
            return true;
        }
        return false;
    }

    private Token expect(String tokenName) {
        Token t = advance();
        if (t == null || !t.getTokenName().equals(tokenName)) {
            String found = t == null ? "<EOF>" : t.getText() + " (" + t.getTokenName() + ")";
            throw new SqlException("期望 " + tokenName + "，但遇到 " + found);
        }
        return t;
    }

    private boolean isEOF() {
        return pos >= tokens.length;
    }

    /**
     * 语句末尾校验：解析器只认已知语法，多余 token 不能静默丢弃
     * （例如 {@code SELECT ...; SELECT ...}、{@code ... LIMIT 1 extra}）。
     */
    private void expectEOF() {
        if (!isEOF()) {
            Token t = peek();
            int remaining = tokens.length - pos;
            throw new SqlException("SQL 尾部存在多余内容: \"" + t.getText() + "\"（" + t.getTokenName()
                    + "，" + remaining + " 个未消费 token）。若是 UNION 请写作 UNION [ALL] SELECT ...");
        }
    }

    /** LIMIT/OFFSET 数值解析：超出 int 范围报 SqlException，不让 NumberFormatException 裸逃 */
    private int parseClauseNumber(String clause) {
        String text = expect("NUM").getText();
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new SqlException(clause + " 数值超出 int 范围: " + text);
        }
    }

    // ==================== SELECT 语句解析 ====================

    /** 单个 SELECT 分支：SELECT ... [FROM ...] [JOIN] [WHERE] [GROUP BY] [HAVING] */
    private SelectStmt parseSelectBranch() {
        SelectStmt stmt = new SelectStmt();

        // SELECT
        expect("SELECT");

        // [DISTINCT]
        if (match("DISTINCT")) {
            stmt.setDistinct(true);
        }

        // selectItems
        stmt.setSelectItems(parseSelectItems());

        // FROM tableName [alias] 或 FROM (SELECT ...) AS alias
        expect("FROM");
        if (check("LPAREN") && isSubqueryAhead()) {
            advance(); // consume LPAREN
            SelectStmt sub = parseSelect();
            expect("RPAREN");
            stmt.setFromSubquery(sub);
            String alias = parseTableAlias();
            if (alias == null) {
                throw new SqlException("FROM 子查询必须指定别名：FROM (SELECT ...) AS t");
            }
            stmt.setTableAlias(alias);
        } else {
            stmt.setTableName(expect("ID").getText());
            String alias = parseTableAlias();
            if (alias != null) {
                stmt.setTableAlias(alias);
            }
        }

        // [JOIN ...]
        while (check("JOIN") || check("INNER") || check("LEFT") || check("RIGHT")
                || check("FULL") || check("CROSS")) {
            stmt.addJoin(parseJoin());
        }

        // [WHERE expr]
        if (match("WHERE")) {
            stmt.setWhereClause(parseOrExpr());
        }

        // [GROUP BY expr, ...]
        if (match("GROUP")) {
            expect("BY");
            stmt.setGroupBy(parseCommaSeparatedExprs());
        }

        // [HAVING expr]
        if (match("HAVING")) {
            stmt.setHavingClause(parseOrExpr());
        }

        return stmt;
    }

    /**
     * 顶层 SELECT 解析：单分支或 UNION [ALL] 链；末尾的 ORDER BY / LIMIT / OFFSET
     * 作用于整个复合结果（各分支在 UNION 后没有自己的 ORDER BY / LIMIT）。
     */
    private SelectStmt parseSelect() {
        SelectStmt stmt = parseSelectBranch();
        while (check("ID") && "UNION".equalsIgnoreCase(peek().getText())) {
            advance();
            boolean all = false;
            if (check("ID") && "ALL".equalsIgnoreCase(peek().getText())) {
                advance();
                all = true;
            } else {
                match("DISTINCT"); // UNION DISTINCT 等价于 UNION
            }
            stmt.addUnion(new UnionBranch(parseSelectBranch(), all));
        }

        // [ORDER BY sortKey, ...]
        if (match("ORDER")) {
            expect("BY");
            stmt.setOrderBy(parseOrderByKeys());
        }

        // [LIMIT n [OFFSET m]]
        if (match("LIMIT")) {
            stmt.setLimit(parseClauseNumber("LIMIT"));
            if (match("OFFSET")) {
                stmt.setOffset(parseClauseNumber("OFFSET"));
            }
        } else if (match("OFFSET")) {
            stmt.setOffset(parseClauseNumber("OFFSET"));
        }

        consumeOptionalSemicolon();
        return stmt;
    }

    /**
     * 解析表别名：AS alias 或裸 ID（非子句关键字）。
     */
    private String parseTableAlias() {
        if (check("AS")) {
            advance(); // consume AS
            return expect("ID").getText();
        }
        // UNION 在词法上就是 ID，不能当表别名吞掉（否则 UNION 分支会静默进别名）
        if (check("ID") && !isClauseKeyword(peek().getTokenName())
                && !"UNION".equalsIgnoreCase(peek().getText())) {
            return advance().getText();
        }
        return null;
    }

    /**
     * 当前 LPAREN 之后是否直接跟 SELECT（即派生表子查询）。
     */
    private boolean isSubqueryAhead() {
        return pos + 1 < tokens.length && "SELECT".equals(tokens[pos + 1].getTokenName());
    }

    /**
     * 判断 token 名是否是子句关键字（非表别名）。
     */
    private boolean isClauseKeyword(String tokenName) {
        return "WHERE".equals(tokenName) || "GROUP".equals(tokenName) || "ORDER".equals(tokenName)
                || "LIMIT".equals(tokenName) || "OFFSET".equals(tokenName) || "HAVING".equals(tokenName)
                || "JOIN".equals(tokenName) || "INNER".equals(tokenName) || "LEFT".equals(tokenName)
                || "RIGHT".equals(tokenName) || "FULL".equals(tokenName) || "CROSS".equals(tokenName)
                || "ON".equals(tokenName) || "UNION".equals(tokenName);
    }

    // ==================== SELECT 列表 ====================

    private List<Expression> parseSelectItems() {
        List<Expression> items = new ArrayList<>();
        items.add(parseSelectItem());
        while (match("COMMA")) {
            items.add(parseSelectItem());
        }
        return items;
    }

    private Expression parseSelectItem() {
        // SELECT * 或 SELECT t.*
        if (check("STAR")) {
            advance();
            return new ColumnRef("*");
        }
        // SELECT table.*
        if (check("ID") && pos + 1 < tokens.length && "DOT".equals(tokens[pos + 1].getTokenName())
                && pos + 2 < tokens.length && "STAR".equals(tokens[pos + 2].getTokenName())) {
            String table = advance().getText();
            advance(); // DOT
            advance(); // STAR
            return new ColumnRef(table, "*");
        }

        Expression expr = parseExpression();
        // [AS alias]
        if (match("AS")) {
            String alias = advance().getText();
            return new AliasedExpr(expr, alias);
        }
        // 隐式别名：SELECT name username / SELECT price * 2 doubled
        if (check("ID") && !isClauseKeyword(peek().getTokenName())) {
            return new AliasedExpr(expr, advance().getText());
        }
        return expr;
    }

    // ==================== JOIN ====================

    private JoinClause parseJoin() {
        JoinClause.JoinType joinType = JoinClause.JoinType.INNER;
        if (match("INNER")) {
            joinType = JoinClause.JoinType.INNER;
        } else if (match("LEFT")) {
            joinType = JoinClause.JoinType.LEFT;
        } else if (match("RIGHT")) {
            joinType = JoinClause.JoinType.RIGHT;
        } else if (match("FULL")) {
            joinType = JoinClause.JoinType.FULL;
        } else if (match("CROSS")) {
            joinType = JoinClause.JoinType.CROSS;
        }
        expect("JOIN");

        // JOIN 目标：表名 或 (SELECT ...) 派生表
        String tableName = null;
        SelectStmt subquery = null;
        if (check("LPAREN") && isSubqueryAhead()) {
            advance(); // consume LPAREN
            subquery = parseSelect();
            expect("RPAREN");
        } else {
            tableName = expect("ID").getText();
        }

        String alias = parseTableAlias();
        if (subquery != null && alias == null) {
            throw new SqlException("JOIN 子查询必须指定别名：JOIN (SELECT ...) AS t");
        }

        Expression onCondition = null;
        if (match("ON")) {
            onCondition = parseOrExpr();
        }

        if (subquery != null) {
            return new JoinClause(joinType, subquery, alias, onCondition);
        }
        return new JoinClause(joinType, tableName, alias, onCondition);
    }

    // ==================== ORDER BY ====================

    private List<SortKey> parseOrderByKeys() {
        List<SortKey> keys = new ArrayList<>();
        keys.add(parseSortKey());
        while (match("COMMA")) {
            keys.add(parseSortKey());
        }
        return keys;
    }

    private SortKey parseSortKey() {
        Expression expr = parseExpression();
        boolean descending = match("DESC");
        if (!descending) {
            match("ASC"); // 可选，忽略
        }
        return new SortKey(expr, descending);
    }

    // ==================== 逗号分隔表达式列表 ====================

    private List<Expression> parseCommaSeparatedExprs() {
        List<Expression> exprs = new ArrayList<>();
        exprs.add(parseExpression());
        while (match("COMMA")) {
            exprs.add(parseExpression());
        }
        return exprs;
    }

    // ==================== 表达式解析（Pratt / 递归下降） ====================

    /**
     * 表达式入口。
     */
    private Expression parseExpression() {
        return parseOrExpr();
    }

    // --- OR (优先级 1) ---

    private Expression parseOrExpr() {
        Expression left = parseAndExpr();
        while (match("OR")) {
            Expression right = parseAndExpr();
            left = new BinaryExpr(left, "OR", right);
        }
        return left;
    }

    // --- AND (优先级 2) ---

    private Expression parseAndExpr() {
        Expression left = parseNotExpr();
        while (match("AND")) {
            Expression right = parseNotExpr();
            left = new BinaryExpr(left, "AND", right);
        }
        return left;
    }

    // --- NOT (优先级 3) ---

    private Expression parseNotExpr() {
        if (match("NOT")) {
            Expression operand = parseComparisonExpr();
            return new UnaryExpr("NOT", operand);
        }
        return parseComparisonExpr();
    }

    // --- 比较 / BETWEEN / IN / LIKE / IS (优先级 4) ---

    private Expression parseComparisonExpr() {
        Expression left = parseAddSubExpr();

        if (left == null) return null;

        // BETWEEN / NOT BETWEEN
        if (match("BETWEEN")) {
            Expression low = parseAddSubExpr();
            expect("AND");
            Expression high = parseAddSubExpr();
            return new BetweenExpr(left, low, high, false);
        }

        // IS [NOT] NULL
        if (check("IS")) {
            advance();
            boolean negated = match("NOT");
            expect("NULL_");
            return new IsNullExpr(left, negated);
        }

        // IN (...) / NOT IN (...) —— 左侧必须是原子表达式，IN 是后缀
        boolean inEligible = left instanceof ColumnRef || left instanceof AliasedExpr || left instanceof FunctionCall;
        boolean inNegated = false;
        boolean hasIn = false;
        if (inEligible && check("IN")) {
            hasIn = true;
            advance();
        } else if (inEligible && check("NOT") && pos + 1 < tokens.length
                && "IN".equals(tokens[pos + 1].getTokenName())) {
            hasIn = true;
            inNegated = true;
            advance();
            advance();
        }
        if (hasIn) {
            expect("LPAREN");
            if (check("SELECT")) {
                SelectStmt sub = parseSelect();
                expect("RPAREN");
                return new InExpr(left, sub, inNegated);
            }
            List<Expression> values = parseCommaSeparatedExprs();
            expect("RPAREN");
            return new InExpr(left, values, inNegated);
        }

        // 比较运算符
        String compOp = peekCompareOp();
        if (compOp != null) {
            advance();
            Expression right = parseAddSubExpr();
            return new BinaryExpr(left, compOp, right);
        }

        return left;
    }

    /**
     * 检查并返回当前 token 的比较运算符（消费 token）。
     */
    private String peekCompareOp() {
        Token t = peek();
        if (t == null) return null;
        String name = t.getTokenName();
        switch (name) {
            case "EQ": return "=";
            case "NEQ": return "<>";
            case "LT": return "<";
            case "GT": return ">";
            case "LE": return "<=";
            case "GE": return ">=";
            case "LIKE": return "LIKE";
            default: return null;
        }
    }

    // --- 算术加减 (优先级 5) ---

    private Expression parseAddSubExpr() {
        Expression left = parseMulDivExpr();
        while (true) {
            if (match("PLUS")) {
                Expression right = parseMulDivExpr();
                left = new BinaryExpr(left, "+", right);
            } else if (match("MINUS")) {
                Expression right = parseMulDivExpr();
                left = new BinaryExpr(left, "-", right);
            } else {
                break;
            }
        }
        return left;
    }

    // --- 算术乘除 (优先级 6) ---

    private Expression parseMulDivExpr() {
        Expression left = parseUnaryExpr();
        while (true) {
            if (match("STAR")) {
                Expression right = parseUnaryExpr();
                left = new BinaryExpr(left, "*", right);
            } else if (match("SLASH")) {
                Expression right = parseUnaryExpr();
                left = new BinaryExpr(left, "/", right);
            } else if (match("PERCENT")) {
                Expression right = parseUnaryExpr();
                left = new BinaryExpr(left, "%", right);
            } else {
                break;
            }
        }
        return left;
    }

    // --- 一元运算 (优先级 7) ---

    private Expression parseUnaryExpr() {
        if (match("MINUS")) {
            Expression operand = parseAtom();
            return new UnaryExpr("-", operand);
        }
        if (match("PLUS")) {
            return parseAtom();
        }
        return parseAtom();
    }

    // --- 原子表达式 (优先级 8) ---

    private Expression parseAtom() {
        if (isEOF()) {
            throw new SqlException("表达式意外结束");
        }

        Token t = peek();
        String name = t.getTokenName();

        // 数字
        if ("NUM".equals(name)) {
            advance();
            return Literal.ofNumber(t.getText());
        }

        // 字符串
        if ("STRING".equals(name)) {
            advance();
            // 去掉首尾引号
            String text = t.getText();
            return Literal.ofString(text.substring(1, text.length() - 1));
        }

        // NULL
        if ("NULL_".equals(name)) {
            advance();
            return Literal.ofNull();
        }

        // TRUE / FALSE
        if ("TRUE_".equals(name)) {
            advance();
            return Literal.ofBoolean(true);
        }
        if ("FALSE_".equals(name)) {
            advance();
            return Literal.ofBoolean(false);
        }

        // 括号
        if ("LPAREN".equals(name)) {
            advance();
            Expression expr = parseExpression();
            expect("RPAREN");
            return expr;
        }

        // CASE WHEN … THEN … [ELSE …] END（简单 CASE 与搜索 CASE 两种形态）
        if ("CASE".equals(name)) {
            advance();
            return parseCaseExpr();
        }

        // 标识符：可能是 列引用 / table.column / 函数调用 / CAST / COUNT(*) 等
        if ("ID".equals(name)) {
            return parseIdentifierOrFunction();
        }

        // 聚合函数关键字 token（COUNT, SUM, AVG, MAX, MIN）
        if ("COUNT".equals(name) || "SUM".equals(name) || "AVG".equals(name)
                || "MAX".equals(name) || "MIN".equals(name)) {
            advance();
            Expression call = parseFunctionCall(name);
            return maybeWindow(call);
        }

        // CAST 关键字 token
        if ("CAST".equals(name)) {
            advance();
            return parseCastExpr();
        }

        // STAR 作为原子：COUNT(*) 中的 *
        if ("STAR".equals(name)) {
            advance();
            return new ColumnRef("*");
        }

        throw new SqlException("意外的 token: " + t.getText() + " (" + name + ")");
    }

    /**
     * 解析标识符开头的表达式：列引用、带表前缀的列、函数调用、INTERVAL 字面。
     */
    private Expression parseIdentifierOrFunction() {
        String firstName = advance().getText();

        // INTERVAL n unit —— DATE_ADD/DATE_SUB 的 MySQL 间隔字面（INTERVAL 是普通 ID token）
        if ("INTERVAL".equalsIgnoreCase(firstName) && (check("NUM") || check("MINUS"))) {
            boolean negative = match("MINUS");
            String amount = expect("NUM").getText();
            String unit = expect("ID").getText().toUpperCase();
            List<Expression> ivArgs = new ArrayList<>();
            ivArgs.add(Literal.ofNumber(negative ? "-" + amount : amount));
            ivArgs.add(Literal.ofString(unit));
            return new FunctionCall("__INTERVAL", ivArgs);
        }

        // table.column
        if (match("DOT")) {
            String secondName = advance().getText();
            // table.*
            if (match("STAR")) {
                return new ColumnRef(firstName, "*");
            }
            // 检查是否是函数调用 table.func(...)
            if (check("LPAREN")) {
                return parseFunctionCall(firstName + "." + secondName);
            }
            return new ColumnRef(firstName, secondName);
        }

        // 检查是否是函数调用 func(...)，函数调用后可跟 OVER (…) 窗口规格
        if (check("LPAREN")) {
            Expression call = parseFunctionCall(firstName);
            return maybeWindow(call);
        }

        // CAST(expr AS TYPE)
        if ("CAST".equalsIgnoreCase(firstName)) {
            return parseCastExpr();
        }

        // 普通列引用
        return new ColumnRef(firstName);
    }

    /**
     * 函数调用之后如果跟着 OVER (…)，包装成窗口函数节点。
     */
    private Expression maybeWindow(Expression call) {
        if (!(call instanceof FunctionCall)) return call;
        if (check("ID") && "OVER".equalsIgnoreCase(peek().getText())) {
            advance();
            return parseWindowSpec((FunctionCall) call);
        }
        return call;
    }

    /**
     * OVER ([PARTITION BY expr, …] [ORDER BY sortKey, …])
     */
    private WindowFuncExpr parseWindowSpec(FunctionCall call) {
        expect("LPAREN");
        List<Expression> partitionBy = Collections.emptyList();
        List<SortKey> orderBy = Collections.emptyList();
        if (check("ID") && "PARTITION".equalsIgnoreCase(peek().getText())) {
            advance();
            expect("BY");
            partitionBy = parseCommaSeparatedExprs();
        }
        if (check("ORDER")) {
            advance();
            expect("BY");
            orderBy = parseOrderByKeys();
        }
        expect("RPAREN");
        return new WindowFuncExpr(call.getName(), call.getArguments(), partitionBy, orderBy);
    }

    /**
     * CASE [operand] WHEN c1 THEN r1 [WHEN … THEN …] [ELSE rN] END
     */
    private Expression parseCaseExpr() {
        Expression operand = null;
        if (!check("WHEN")) {
            operand = parseExpression();
        }
        List<Expression> conditions = new ArrayList<>();
        List<Expression> results = new ArrayList<>();
        while (match("WHEN")) {
            conditions.add(parseExpression());
            expect("THEN");
            results.add(parseExpression());
        }
        if (conditions.isEmpty()) {
            throw new SqlException("CASE 表达式缺少 WHEN 子句");
        }
        Expression elseResult = null;
        if (match("ELSE")) {
            elseResult = parseExpression();
        }
        expect("END");
        return new CaseExpr(operand, conditions, results, elseResult);
    }

    // ==================== 函数调用 ====================

    private Expression parseFunctionCall(String funcName) {
        expect("LPAREN");

        // COUNT(*)
        if ("COUNT".equalsIgnoreCase(funcName) && check("STAR")) {
            advance();
            expect("RPAREN");
            return new FunctionCall("COUNT", Collections.singletonList(new ColumnRef("*")));
        }

        // [DISTINCT] args
        boolean distinct = match("DISTINCT");
        List<Expression> args;
        if (check("RPAREN")) {
            args = Collections.emptyList();
        } else {
            args = new ArrayList<>(parseCommaSeparatedExprs());
            // GROUP_CONCAT(expr [SEPARATOR sep])
            if ("GROUP_CONCAT".equalsIgnoreCase(funcName)
                    && check("ID") && "SEPARATOR".equalsIgnoreCase(peek().getText())) {
                advance();
                args.add(new ColumnRef("SEPARATOR"));
                args.add(parseExpression());
            }
        }
        expect("RPAREN");

        // DATE_ADD(d, INTERVAL n unit) / DATE_SUB(d, INTERVAL n unit) 拆成三参标量形态
        if (("DATE_ADD".equalsIgnoreCase(funcName) || "DATE_SUB".equalsIgnoreCase(funcName))
                && args.size() == 2 && args.get(1) instanceof FunctionCall
                && "__INTERVAL".equals(((FunctionCall) args.get(1)).getName())) {
            FunctionCall iv = (FunctionCall) args.get(1);
            args = new ArrayList<>(Arrays.asList(args.get(0), iv.getArguments().get(0), iv.getArguments().get(1)));
        }
        return new FunctionCall(funcName.toUpperCase(), args, distinct);
    }

    // ==================== CAST ====================

    private Expression parseCastExpr() {
        expect("LPAREN");
        Expression expr = parseExpression();
        expect("AS");
        // 收集类型名（可能是多 token，如 DOUBLE PRECISION，但简单情况取一个 ID）
        StringBuilder typeName = new StringBuilder();
        typeName.append(advance().getText());
        // 处理可能的多词类型如 "DOUBLE PRECISION" —— 如果后面还有 ID 且不是 RPAREN
        while (check("ID") && pos + 1 < tokens.length && "RPAREN".equals(tokens[pos + 1].getTokenName())) {
            // 不太可能，跳过
            break;
        }
        expect("RPAREN");
        return new CastExpr(expr, typeName.toString());
    }
}
