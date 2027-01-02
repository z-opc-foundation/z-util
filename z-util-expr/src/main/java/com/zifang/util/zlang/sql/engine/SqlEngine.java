package com.zifang.util.zlang.sql.engine;

import com.zifang.util.zlang.sql.SqlException;
import com.zifang.util.zlang.sql.SqlFunctionDef;
import com.zifang.util.zlang.sql.SqlFunctionRegistry;
import com.zifang.util.zlang.sql.engine.ast.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 内存 SQL 执行引擎。
 * <p>
 * 执行流程：JOIN → WHERE → GROUP BY → SELECT → HAVING → ORDER BY → DISTINCT → LIMIT/OFFSET
 * <p>
 * 支持索引加速：WHERE 等值条件利用列索引，JOIN ON 等值条件利用哈希连接。
 */
public class SqlEngine {

    /**
     * 聚合函数名（与 evaluateAggregateFunction 支持面一致）。
     * GROUP BY / 隐式聚合场景下，只有命中这个名字面的函数才走聚合求值，
     * 其余一律按标量表达式对组代表行求值（MySQL 宽松语义）。
     */
    private static final Set<String> AGGREGATE_FUNCTIONS = new HashSet<>(
            Arrays.asList("COUNT", "SUM", "AVG", "MAX", "MIN", "GROUP_CONCAT"));

    /** SELECT 投影阶段嵌套窗口求值上下文（行号 + 已预计算的窗口列），线程私有。 */
    private final ThreadLocal<WindowEvalContext> windowEvalContext = new ThreadLocal<>();

    private static final class WindowEvalContext {
        final int rowIndex;
        final Map<WindowFuncExpr, List<Object>> values;

        WindowEvalContext(int rowIndex, Map<WindowFuncExpr, List<Object>> values) {
            this.rowIndex = rowIndex;
            this.values = values;
        }
    }

    private final TableRegistry registry;
    private final AtomicLong derivedTableCounter = new AtomicLong();

    public SqlEngine(TableRegistry registry) {
        this.registry = registry;
    }

    /**
     * 执行 SELECT 语句。
     *
     * @param stmt SELECT AST
     * @return 结果行列表
     */
    public List<Map<String, Object>> execute(SelectStmt stmt) {
        List<String> derivedTables = new ArrayList<>();
        try {
            stmt = materializeSubqueries(stmt, derivedTables);
            stmt = materializeInSubqueries(stmt);
            if (!stmt.getUnions().isEmpty()) {
                return executeUnion(stmt);
            }
            return executePlan(stmt);
        } finally {
            for (String name : derivedTables) {
                registry.unregister(name);
            }
        }
    }

    /**
     * UNION [ALL] 执行：各分支按列位置对齐合并，非 ALL 去重；外层 ORDER BY / LIMIT / OFFSET
     * 作用于合并后的结果行（列名取首分支的输出列名）。
     */
    private List<Map<String, Object>> executeUnion(SelectStmt stmt) {
        List<Map<String, Object>> combined = new ArrayList<>();
        List<String> columnNames = null;
        boolean distinct = false;

        List<SelectStmt> branches = new ArrayList<>(stmt.getUnions().size() + 1);
        branches.add(stmt);
        for (UnionBranch branch : stmt.getUnions()) {
            branches.add(branch.getSelect());
        }
        for (int b = 0; b < branches.size(); b++) {
            SelectStmt branch = branches.get(b);
            boolean first = b == 0;
            boolean branchAll = first || stmt.getUnions().get(b - 1).isAll();
            SelectStmt single = branch.copy();
            single.getUnions().clear();
            if (first) {
                // 外层子句只作用于整个复合结果，首分支自身不带 ORDER BY / LIMIT
                single.setOrderBy(new ArrayList<>());
                single.setLimit(null);
                single.setOffset(null);
            }
            List<Map<String, Object>> branchRows = execute(single);
            if (first) {
                columnNames = new ArrayList<>();
                List<Expression> items = branch.getSelectItems();
                if (isStarSelect(items)) {
                    if (!branchRows.isEmpty()) {
                        columnNames.addAll(branchRows.get(0).keySet());
                    } else {
                        // SELECT * 且首分支空行集时列名无从取，回退到注册表的表列定义，
                        // 否则合法 SQL 会被误报成「列数不一致」
                        columnNames.addAll(starColumnsFromRegistry(branch));
                    }
                } else {
                    for (Expression item : items) {
                        columnNames.add(getExprOutputName(item));
                    }
                }
            }
            if (!branchAll) {
                distinct = true;
            }
            int expected = columnNames.size();
            for (Map<String, Object> row : branchRows) {
                List<Object> values = new ArrayList<>(row.values());
                if (values.size() != expected) {
                    throw new SqlException("UNION 两侧列数不一致: 首分支 " + expected + " 列，后续分支 "
                            + values.size() + " 列");
                }
                Map<String, Object> aligned = new LinkedHashMap<>();
                for (int i = 0; i < expected; i++) {
                    aligned.put(columnNames.get(i), values.get(i));
                }
                combined.add(aligned);
            }
        }

        if (distinct) {
            LinkedHashMap<String, Map<String, Object>> unique = new LinkedHashMap<>();
            for (Map<String, Object> row : combined) {
                unique.putIfAbsent(unionRowKey(row), row);
            }
            combined = new ArrayList<>(unique.values());
        }
        if (!stmt.getOrderBy().isEmpty()) {
            combined = applyOrderBy(combined, stmt.getOrderBy());
        }
        if (stmt.getOffset() != null || stmt.getLimit() != null) {
            combined = applyLimitOffset(combined, stmt.getOffset(), stmt.getLimit());
        }
        return combined;
    }

    /** UNION 首分支 SELECT * 且空行集时，从注册表取列名兜底（派生表/未知表返回空） */
    private List<String> starColumnsFromRegistry(SelectStmt branch) {
        String tableName = branch.getTableName();
        if (tableName != null && registry.contains(tableName)) {
            return registry.getTable(tableName).getColumnNames();
        }
        return Collections.emptyList();
    }

    /** UNION 去重键：数值按数值归一（Integer 1 与 Long 1 同值），其余按字符串类型前缀区分。
     * 与 {@link #joinKey}（hash join 桶键）、{@link VirtualTable#lookupIndexInternal}（索引查找回退）同属
     * 「数值跨类型相等」的三处实现，改口径时三处要一起看。 */
    private String unionRowKey(Map<String, Object> row) {
        StringBuilder sb = new StringBuilder();
        for (Object v : row.values()) {
            sb.append('\0');
            if (v == null) {
                sb.append("null");
            } else if (v instanceof Number) {
                double d = ((Number) v).doubleValue();
                if (d == Math.rint(d) && !Double.isInfinite(d)) {
                    sb.append('n').append((long) d);
                } else {
                    sb.append('n').append(d);
                }
            } else if (v instanceof String) {
                sb.append('s').append(v);
            } else {
                sb.append(v.getClass().getSimpleName()).append(':').append(v);
            }
        }
        return sb.toString();
    }

    /**
     * 把 WHERE/HAVING/SELECT 里的 {@code IN (SELECT …)} 子查询各执行一次，
     * 物化成字面量列表（每查询一次，不做逐行重放）。
     */
    private SelectStmt materializeInSubqueries(SelectStmt stmt) {
        boolean changed = false;
        List<Expression> newSelectItems = stmt.getSelectItems();
        for (int i = 0; i < newSelectItems.size(); i++) {
            Expression replaced = replaceInSubqueries(newSelectItems.get(i));
            if (replaced != newSelectItems.get(i)) {
                if (newSelectItems == stmt.getSelectItems()) {
                    newSelectItems = new ArrayList<>(newSelectItems);
                }
                newSelectItems.set(i, replaced);
                changed = true;
            }
        }
        Expression newWhere = replaceInSubqueries(stmt.getWhereClause());
        Expression newHaving = replaceInSubqueries(stmt.getHavingClause());
        changed |= newWhere != stmt.getWhereClause() || newHaving != stmt.getHavingClause();
        if (!changed) {
            return stmt;
        }
        SelectStmt copy = stmt.copy();
        copy.setSelectItems(newSelectItems);
        copy.setWhereClause(newWhere);
        copy.setHavingClause(newHaving);
        return copy;
    }

    private Expression replaceInSubqueries(Expression expr) {
        if (expr == null) {
            return null;
        }
        if (expr instanceof InExpr) {
            InExpr in = (InExpr) expr;
            if (in.getSubquery() == null) {
                return in;
            }
            List<Map<String, Object>> rows = execute(in.getSubquery());
            List<Expression> values = new ArrayList<>(rows.size());
            for (Map<String, Object> subRow : rows) {
                Object v = subRow.isEmpty() ? null : subRow.values().iterator().next();
                values.add(new Literal(v));
            }
            return new InExpr(in.getExpression(), values, in.isNegated());
        }
        if (expr instanceof AliasedExpr) {
            AliasedExpr a = (AliasedExpr) expr;
            Expression inner = replaceInSubqueries(a.getExpression());
            return inner == a.getExpression() ? a : new AliasedExpr(inner, a.getAlias());
        }
        if (expr instanceof BinaryExpr) {
            BinaryExpr b = (BinaryExpr) expr;
            Expression l = replaceInSubqueries(b.getLeft());
            Expression r = replaceInSubqueries(b.getRight());
            return (l == b.getLeft() && r == b.getRight()) ? b : new BinaryExpr(l, b.getOperator(), r);
        }
        if (expr instanceof UnaryExpr) {
            UnaryExpr u = (UnaryExpr) expr;
            Expression inner = replaceInSubqueries(u.getOperand());
            return inner == u.getOperand() ? u : new UnaryExpr(u.getOperator(), inner);
        }
        if (expr instanceof CastExpr) {
            CastExpr c = (CastExpr) expr;
            Expression inner = replaceInSubqueries(c.getExpression());
            return inner == c.getExpression() ? c : new CastExpr(inner, c.getTargetType());
        }
        if (expr instanceof IsNullExpr) {
            IsNullExpr c = (IsNullExpr) expr;
            Expression inner = replaceInSubqueries(c.getExpression());
            return inner == c.getExpression() ? c : new IsNullExpr(inner, c.isNegated());
        }
        if (expr instanceof BetweenExpr) {
            BetweenExpr b = (BetweenExpr) expr;
            Expression e1 = replaceInSubqueries(b.getExpression());
            Expression e2 = replaceInSubqueries(b.getLow());
            Expression e3 = replaceInSubqueries(b.getHigh());
            return (e1 == b.getExpression() && e2 == b.getLow() && e3 == b.getHigh())
                    ? b : new BetweenExpr(e1, e2, e3, b.isNegated());
        }
        if (expr instanceof CaseExpr) {
            CaseExpr c = (CaseExpr) expr;
            boolean same = true;
            Expression operand = replaceInSubqueries(c.getOperand());
            same &= operand == c.getOperand();
            List<Expression> conds = new ArrayList<>(c.getConditions().size());
            List<Expression> results = new ArrayList<>(c.getResults().size());
            for (Expression cond : c.getConditions()) {
                Expression r = replaceInSubqueries(cond);
                same &= r == cond;
                conds.add(r);
            }
            for (Expression res : c.getResults()) {
                Expression r = replaceInSubqueries(res);
                same &= r == res;
                results.add(r);
            }
            Expression elseR = replaceInSubqueries(c.getElseResult());
            same &= elseR == c.getElseResult();
            return same ? c : new CaseExpr(operand, conds, results, elseR);
        }
        if (expr instanceof FunctionCall) {
            FunctionCall f = (FunctionCall) expr;
            boolean same = true;
            List<Expression> args = new ArrayList<>(f.getArguments().size());
            for (Expression arg : f.getArguments()) {
                Expression r = replaceInSubqueries(arg);
                same &= r == arg;
                args.add(r);
            }
            return same ? f : new FunctionCall(f.getName(), args, f.isDistinct());
        }
        return expr;
    }

    /**
     * 把 FROM / JOIN 里的派生表（子查询）递归执行后物化成临时虚拟表，
     * 并返回表名被改写为该临时表的语句副本。物化名在查询结束后统一注销。
     */
    private SelectStmt materializeSubqueries(SelectStmt stmt, List<String> derivedTables) {
        String mainName = stmt.getTableName();
        boolean changed = false;

        if (stmt.getFromSubquery() != null) {
            mainName = materialize(stmt.getFromSubquery(), derivedTables);
            changed = true;
        }

        List<JoinClause> joins = stmt.getJoins();
        List<JoinClause> newJoins = joins;
        for (int i = 0; i < joins.size(); i++) {
            JoinClause join = joins.get(i);
            if (join.getSubquery() != null) {
                if (newJoins == joins) {
                    newJoins = new ArrayList<>(joins);
                }
                String name = materialize(join.getSubquery(), derivedTables);
                newJoins.set(i, new JoinClause(join.getJoinType(), name, join.getAlias(), join.getOnCondition()));
                changed = true;
            }
        }

        if (!changed) {
            return stmt;
        }

        SelectStmt copy = stmt.copy();
        copy.setTableName(mainName);
        copy.setJoins(newJoins);
        return copy;
    }

    private String materialize(SelectStmt subquery, List<String> derivedTables) {
        List<Map<String, Object>> rows = execute(subquery);
        String name = "__derived_" + derivedTableCounter.incrementAndGet() + "__";
        registry.register(name, rows);
        derivedTables.add(name);
        return name;
    }

    private List<Map<String, Object>> executePlan(SelectStmt stmt) {
        // 1. 加载主表
        VirtualTable mainTable = registry.getTable(stmt.getTableName());
        List<Map<String, Object>> rows = new ArrayList<>(mainTable.getRows());

        // 2. 表别名映射：为每行添加 table context
        String mainContext = stmt.getTableContextName();
        rows = addContext(rows, mainContext, mainTable.getColumns());

        // 3. JOIN（利用索引优化）
        for (JoinClause join : stmt.getJoins()) {
            rows = executeJoin(rows, join, stmt.getTableName(), mainContext);
        }

        // 4. WHERE（利用索引优化）
        if (stmt.getWhereClause() != null) {
            rows = applyWhere(rows, stmt.getWhereClause(), mainTable, stmt.getJoins().isEmpty());
        }

        // 5. GROUP BY（HAVING 在分组结果行上过滤，聚合调用先物化进行内）
        boolean hasGroupBy = !stmt.getGroupBy().isEmpty();
        boolean aggregated = false;
        boolean orderedInGroup = false;
        if (hasGroupBy) {
            rows = applyGroupBy(rows, stmt.getGroupBy(), stmt.getSelectItems(),
                    stmt.getHavingClause(), stmt.getOrderBy());
            aggregated = true;
            orderedInGroup = !stmt.getOrderBy().isEmpty();
        } else if (hasAggregateFunction(stmt.getSelectItems()) || containsAggregate(stmt.getHavingClause())) {
            // 6. HAVING（隐式聚合：SELECT 与 HAVING 的聚合调用都对全集求值；
            //    HAVING 带聚合而无 GROUP BY 时整表一组，不再退化成行级过滤）
            List<Map<String, Object>> groupRows = rows;
            rows = applyImplicitAggregate(rows, stmt.getSelectItems());
            if (stmt.getHavingClause() != null && !evaluateImplicitHaving(stmt.getHavingClause(), groupRows, rows)) {
                rows = Collections.emptyList();
            }
            aggregated = true;
        } else if (stmt.getHavingClause() != null) {
            // 无聚合的 HAVING 退化为行级过滤（同 MySQL：HAVING a > 1 相当 WHERE）
            rows = applyWhere(rows, stmt.getHavingClause(), null);
        }

        // 7. SELECT (投影)，窗口函数列先整体预计算
        if (!aggregated) {
            Map<WindowFuncExpr, List<Object>> windowValues = computeWindowValues(rows, stmt.getSelectItems());
            // ORDER BY 在投影前按原行求值（允许引用非 SELECT 列），同时补上 SELECT 别名供排序引用
            if (!stmt.getOrderBy().isEmpty() && !orderedInGroup) {
                rows = sortRowsBeforeSelect(rows, stmt.getOrderBy(), stmt.getSelectItems(), windowValues);
            }
            rows = applySelect(rows, stmt.getSelectItems(), stmt.isDistinct(), windowValues);
            // SELECT * 无 JOIN 时剥掉内部 join 上下文键（t.id 这类前缀键不泄漏给调用方）；
            // 有 JOIN 时保留前缀键，给两表同名列消歧
            if (stmt.getJoins().isEmpty() && isStarSelect(stmt.getSelectItems())) {
                rows = stripPrefixedKeys(rows);
            }
        }

        // 9. DISTINCT
        if (stmt.isDistinct() && stmt.getGroupBy().isEmpty()) {
            rows = applyDistinct(rows);
        }

        // 10. LIMIT / OFFSET
        if (stmt.getOffset() != null || stmt.getLimit() != null) {
            rows = applyLimitOffset(rows, stmt.getOffset(), stmt.getLimit());
        }

        return rows;
    }

    // ==================== 上下文添加 ====================

    private List<Map<String, Object>> addContext(List<Map<String, Object>> rows, String context, Set<String> columns) {
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            LinkedHashMap<String, Object> ctxRow = new LinkedHashMap<>(row);
            for (String col : columns) {
                ctxRow.put(context + "." + col, row.get(col));
            }
            result.add(ctxRow);
        }
        return result;
    }

    // ==================== JOIN（索引优化） ====================

    private List<Map<String, Object>> executeJoin(List<Map<String, Object>> leftRows,
                                                  JoinClause join,
                                                  String mainTableName,
                                                  String mainContext) {
        VirtualTable rightTable = registry.getTable(join.getTableName());
        String rightContext = join.getTableKey();

        EquiJoinCondition equiJoin = extractEquiJoin(join.getOnCondition(), mainContext, rightContext);

        // RIGHT/FULL 要给未匹配的右行补左侧列；左行集为空时用主表列名做模板
        Set<String> leftKeyTemplate = leftRows.isEmpty()
                ? leftKeysFromMain(mainTableName, mainContext)
                : leftRows.get(0).keySet();

        if (equiJoin != null) {
            return executeHashJoin(leftRows, rightTable, rightContext, equiJoin, join.getJoinType(), leftKeyTemplate);
        } else {
            List<Map<String, Object>> rightRows = addContext(rightTable.getRows(), rightContext, rightTable.getColumns());
            return executeNestedLoopJoin(leftRows, rightRows, join, rightTable, leftKeyTemplate);
        }
    }

    /** RIGHT/FULL 外连接补行时的左列名模板：主表裸列 + context 前缀列 */
    private Set<String> leftKeysFromMain(String mainTableName, String mainContext) {
        Set<String> keys = new LinkedHashSet<>();
        if (mainTableName != null && registry.contains(mainTableName)) {
            for (String col : registry.getTable(mainTableName).getColumnNames()) {
                keys.add(col);
                keys.add(mainContext + "." + col);
            }
        }
        return keys;
    }

    /** JOIN 键归一：数值跨类型同值可命中（Integer 1 与 Long 1 / 1.0），与 VirtualTable 索引查找口径一致 */
    private static Object joinKey(Object v) {
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (d == Math.rint(d) && !Double.isInfinite(d)) {
                return (long) d;
            }
            return d;
        }
        return v;
    }

    private EquiJoinCondition extractEquiJoin(Expression onCondition, String leftContext, String rightContext) {
        if (onCondition == null) return null;
        if (!(onCondition instanceof BinaryExpr)) return null;

        BinaryExpr bin = (BinaryExpr) onCondition;
        if (!"=".equals(bin.getOperator()) && !"==".equals(bin.getOperator())) return null;

        Expression left = bin.getLeft();
        Expression right = bin.getRight();

        if (!(left instanceof ColumnRef) || !(right instanceof ColumnRef)) return null;

        ColumnRef leftCol = (ColumnRef) left;
        ColumnRef rightCol = (ColumnRef) right;

        String leftTable = leftCol.getTable() != null ? leftCol.getTable() : leftContext;
        String leftColName = leftCol.getColumn();
        String rightTable = rightCol.getTable() != null ? rightCol.getTable() : rightContext;
        String rightColName = rightCol.getColumn();

        if (leftTable.equals(leftContext) && rightTable.equals(rightContext)) {
            return new EquiJoinCondition(leftColName, rightColName);
        } else if (rightTable.equals(leftContext) && leftTable.equals(rightContext)) {
            return new EquiJoinCondition(rightColName, leftColName);
        }

        return null;
    }

    private static class EquiJoinCondition {
        final String leftColumn;
        final String rightColumn;

        EquiJoinCondition(String leftColumn, String rightColumn) {
            this.leftColumn = leftColumn;
            this.rightColumn = rightColumn;
        }
    }

    private List<Map<String, Object>> executeHashJoin(List<Map<String, Object>> leftRows,
                                                      VirtualTable rightTable,
                                                      String rightContext,
                                                      EquiJoinCondition condition,
                                                      JoinClause.JoinType joinType,
                                                      Set<String> leftKeyTemplate) {
        List<Map<String, Object>> result = new ArrayList<>();
        List<Map<String, Object>> rightRows = addContext(rightTable.getRows(), rightContext, rightTable.getColumns());
        boolean leftOuter = joinType == JoinClause.JoinType.LEFT || joinType == JoinClause.JoinType.FULL;
        boolean rightOuter = joinType == JoinClause.JoinType.RIGHT || joinType == JoinClause.JoinType.FULL;

        // 从 context-enhanced 行构建哈希索引，确保与左表查找使用相同的列名；
        // 键做数值归一后再入桶，Integer/Long/Double 同值不会静默 miss
        Map<Object, List<Integer>> rightIndex = new HashMap<>();
        for (int i = 0; i < rightRows.size(); i++) {
            Object rightVal = getColumnValue(rightRows.get(i), condition.rightColumn, rightContext);
            if (rightVal == null) continue;
            rightIndex.computeIfAbsent(joinKey(rightVal), k -> new ArrayList<>()).add(i);
        }
        boolean[] rightMatched = new boolean[rightRows.size()];

        for (Map<String, Object> leftRow : leftRows) {
            Object leftVal = getColumnValue(leftRow, condition.leftColumn, null);
            List<Integer> matched = leftVal != null ? rightIndex.get(joinKey(leftVal)) : null;
            if (matched != null && !matched.isEmpty()) {
                for (int idx : matched) {
                    rightMatched[idx] = true;
                    LinkedHashMap<String, Object> merged = new LinkedHashMap<>(leftRow);
                    merged.putAll(rightRows.get(idx));
                    result.add(merged);
                }
            } else if (leftOuter) {
                LinkedHashMap<String, Object> merged = new LinkedHashMap<>(leftRow);
                for (String col : rightTable.getColumnNames()) {
                    merged.putIfAbsent(rightContext + "." + col, null);
                    merged.putIfAbsent(col, null);
                }
                result.add(merged);
            }
        }
        if (rightOuter) {
            // RIGHT/FULL：未匹配的右行也保留，左侧列补 null（外连接不再静默当 INNER）
            for (int i = 0; i < rightRows.size(); i++) {
                if (rightMatched[i]) continue;
                LinkedHashMap<String, Object> merged = new LinkedHashMap<>(rightRows.get(i));
                for (String key : leftKeyTemplate) {
                    merged.putIfAbsent(key, null);
                }
                result.add(merged);
            }
        }
        return result;
    }

    /**
     * 从行中提取列值，优先使用 context-enhanced 列名（table.column），
     * 回退到原始列名。确保 JOIN 两侧使用一致的列名。
     */
    private Object getColumnValue(Map<String, Object> row, String columnName, String context) {
        if (context != null) {
            Object val = row.get(context + "." + columnName);
            if (val != null || row.containsKey(context + "." + columnName)) return val;
        }
        Object val = VirtualTable.getCellValue(row, columnName);
        return val;
    }

    private List<Map<String, Object>> executeNestedLoopJoin(List<Map<String, Object>> leftRows,
                                                            List<Map<String, Object>> rightRows,
                                                            JoinClause join,
                                                            VirtualTable rightTable,
                                                            Set<String> leftKeyTemplate) {
        String rightContext = join.getTableKey();
        boolean leftOuter = join.getJoinType() == JoinClause.JoinType.LEFT || join.getJoinType() == JoinClause.JoinType.FULL;
        boolean rightOuter = join.getJoinType() == JoinClause.JoinType.RIGHT || join.getJoinType() == JoinClause.JoinType.FULL;

        List<Map<String, Object>> result = new ArrayList<>();
        boolean[] rightMatched = new boolean[rightRows.size()];
        for (Map<String, Object> leftRow : leftRows) {
            boolean matched = false;
            for (int j = 0; j < rightRows.size(); j++) {
                LinkedHashMap<String, Object> merged = new LinkedHashMap<>(leftRow);
                merged.putAll(rightRows.get(j));

                if (join.getOnCondition() == null || evaluateBool(join.getOnCondition(), merged)) {
                    result.add(merged);
                    matched = true;
                    rightMatched[j] = true;
                }
            }
            if (!matched && leftOuter) {
                LinkedHashMap<String, Object> merged = new LinkedHashMap<>(leftRow);
                for (String col : rightTable.getColumnNames()) {
                    merged.putIfAbsent(rightContext + "." + col, null);
                    merged.putIfAbsent(col, null);
                }
                result.add(merged);
            }
        }
        if (rightOuter) {
            // RIGHT/FULL：未匹配的右行保留，左侧列补 null
            for (int j = 0; j < rightRows.size(); j++) {
                if (rightMatched[j]) continue;
                LinkedHashMap<String, Object> merged = new LinkedHashMap<>(rightRows.get(j));
                for (String key : leftKeyTemplate) {
                    merged.putIfAbsent(key, null);
                }
                result.add(merged);
            }
        }
        return result;
    }

    // ==================== WHERE / HAVING（索引优化） ====================

    private List<Map<String, Object>> applyWhere(List<Map<String, Object>> rows, Expression condition, VirtualTable table) {
        return applyWhere(rows, condition, table, true);
    }

    private List<Map<String, Object>> applyWhere(List<Map<String, Object>> rows, Expression condition,
                                                 VirtualTable table, boolean useIndex) {
        // 顶层「列 = 字面量」且该列已建索引、行序仍与表一致（未经过 JOIN 改写）时走索引查找；
        // 其余形态全表扫描（JOIN 的哈希连接自建索引，不依赖 createIndex）
        if (useIndex && table != null && rows.size() == table.getRowCount()) {
            EquiCondition equi = extractEquiCondition(condition);
            if (equi != null && table.hasIndex(equi.column)) {
                List<Integer> indices = table.lookupIndicesByIndex(equi.column, equi.value);
                if (indices != null) {
                    List<Map<String, Object>> matched = new ArrayList<>(indices.size());
                    for (int idx : indices) {
                        matched.add(rows.get(idx));
                    }
                    return matched;
                }
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (evaluateBool(condition, row)) {
                result.add(row);
            }
        }
        return result;
    }

    private EquiCondition extractEquiCondition(Expression condition) {
        if (!(condition instanceof BinaryExpr)) return null;
        BinaryExpr bin = (BinaryExpr) condition;
        if (!"=".equals(bin.getOperator()) && !"==".equals(bin.getOperator())) return null;

        Expression left = bin.getLeft();
        Expression right = bin.getRight();

        if (left instanceof ColumnRef && right instanceof Literal) {
            ColumnRef col = (ColumnRef) left;
            String colName = col.getTable() != null ? col.getQualifiedName() : col.getColumn();
            return new EquiCondition(colName, ((Literal) right).getValue());
        }
        if (left instanceof Literal && right instanceof ColumnRef) {
            ColumnRef col = (ColumnRef) right;
            String colName = col.getTable() != null ? col.getQualifiedName() : col.getColumn();
            return new EquiCondition(colName, ((Literal) left).getValue());
        }

        return null;
    }

    private static class EquiCondition {
        final String column;
        final Object value;

        EquiCondition(String column, Object value) {
            this.column = column;
            this.value = value;
        }
    }

    // ==================== SELECT 投影 ====================

    private List<Map<String, Object>> sortRowsBeforeSelect(List<Map<String, Object>> rows,
                                                           List<SortKey> sortKeys,
                                                           List<Expression> selectItems,
                                                           Map<WindowFuncExpr, List<Object>> windowValues) {
        List<Map<String, Object>> sortRows = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            LinkedHashMap<String, Object> augmented = new LinkedHashMap<>(row);
            windowEvalContext.set(new WindowEvalContext(i, windowValues));
            try {
                for (Expression item : selectItems) {
                    if (item instanceof AliasedExpr) {
                        AliasedExpr aliased = (AliasedExpr) item;
                        Expression expr = aliased.getExpression();
                        if (!(expr instanceof WindowFuncExpr) || windowValues.containsKey(expr)) {
                            Object val = expr instanceof WindowFuncExpr
                                    ? windowValues.get(expr).get(i)
                                    : evaluate(expr, row);
                            augmented.putIfAbsent(aliased.getAlias(), val);
                        }
                    }
                }
            } finally {
                windowEvalContext.remove();
            }
            sortRows.add(augmented);
        }
        List<Integer> order = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) order.add(i);
        order.sort((a, b) -> {
            Map<String, Object> ra = sortRows.get(a);
            Map<String, Object> rb = sortRows.get(b);
            for (SortKey key : sortKeys) {
                int cmp = compareValues(evaluate(key.getExpression(), ra), evaluate(key.getExpression(), rb));
                if (cmp != 0) return key.isDescending() ? -cmp : cmp;
            }
            return 0;
        });
        List<Map<String, Object>> sorted = new ArrayList<>(rows.size());
        for (int idx : order) sorted.add(rows.get(idx));
        // 窗口列按原行序预计算，外层 ORDER BY 打乱行序后必须同步重排，
        // 否则 applySelect 按新行下标取值会把窗口值串到别的行
        for (Map.Entry<WindowFuncExpr, List<Object>> entry : windowValues.entrySet()) {
            List<Object> old = entry.getValue();
            List<Object> reordered = new ArrayList<>(old.size());
            for (int idx : order) reordered.add(old.get(idx));
            entry.setValue(reordered);
        }
        return sorted;
    }

    private List<Map<String, Object>> applySelect(List<Map<String, Object>> rows,
                                                   List<Expression> selectItems,
                                                   boolean distinct,
                                                   Map<WindowFuncExpr, List<Object>> windowValues) {
        if (selectItems.size() == 1 && selectItems.get(0) instanceof ColumnRef
                && "*".equals(((ColumnRef) selectItems.get(0)).getColumn())) {
            return rows;
        }

        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            Map<String, Object> row = rows.get(rowIndex);
            LinkedHashMap<String, Object> projected = new LinkedHashMap<>();
            windowEvalContext.set(new WindowEvalContext(rowIndex, windowValues));
            try {
                for (Expression item : selectItems) {
                    String outputName;
                    Expression expr;
                    if (item instanceof AliasedExpr) {
                        AliasedExpr aliased = (AliasedExpr) item;
                        outputName = aliased.getAlias();
                        expr = aliased.getExpression();
                    } else if (item instanceof ColumnRef) {
                        ColumnRef col = (ColumnRef) item;
                        outputName = col.getColumn();
                        expr = col;
                    } else {
                        outputName = item.toString();
                        expr = item;
                    }
                    if (expr instanceof WindowFuncExpr) {
                        List<Object> vals = windowValues.get(expr);
                        projected.put(outputName, vals != null ? vals.get(rowIndex) : null);
                    } else {
                        projected.put(outputName, evaluate(expr, row));
                    }
                }
            } finally {
                windowEvalContext.remove();
            }
            result.add(projected);
        }
        return result;
    }

    // ==================== 窗口函数 ====================

    /**
     * 对 SELECT 列表里的窗口函数做整体预计算，返回每个窗口调用对应当前行序的取值列。
     * 窗口在 WHERE/GROUP 之后、投影之前的行集上求值；行序保持原样，
     * 窗口内部的 ORDER BY 只影响编号分配或累计顺序，不改变输出行序（同 SQL 语义）。
     * <p>
     * 递归收集 SELECT 表达式里嵌套的窗口调用（如 {@code SUM(x) OVER (...) * 100}）。
     */
    private Map<WindowFuncExpr, List<Object>> computeWindowValues(List<Map<String, Object>> rows,
                                                                  List<Expression> selectItems) {
        List<WindowFuncExpr> windows = new ArrayList<>();
        for (Expression item : selectItems) {
            collectWindowFunctions(item, windows);
        }
        if (windows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<WindowFuncExpr, List<Object>> out = new IdentityHashMap<>();
        for (WindowFuncExpr w : windows) {
            out.put(w, evaluateWindow(w, rows));
        }
        return out;
    }

    private void collectWindowFunctions(Expression expr, List<WindowFuncExpr> out) {
        if (expr == null) {
            return;
        }
        if (expr instanceof WindowFuncExpr) {
            out.add((WindowFuncExpr) expr);
            return;
        }
        if (expr instanceof AliasedExpr) {
            collectWindowFunctions(((AliasedExpr) expr).getExpression(), out);
        } else if (expr instanceof BinaryExpr) {
            collectWindowFunctions(((BinaryExpr) expr).getLeft(), out);
            collectWindowFunctions(((BinaryExpr) expr).getRight(), out);
        } else if (expr instanceof UnaryExpr) {
            collectWindowFunctions(((UnaryExpr) expr).getOperand(), out);
        } else if (expr instanceof CastExpr) {
            collectWindowFunctions(((CastExpr) expr).getExpression(), out);
        } else if (expr instanceof IsNullExpr) {
            collectWindowFunctions(((IsNullExpr) expr).getExpression(), out);
        } else if (expr instanceof BetweenExpr) {
            BetweenExpr b = (BetweenExpr) expr;
            collectWindowFunctions(b.getExpression(), out);
            collectWindowFunctions(b.getLow(), out);
            collectWindowFunctions(b.getHigh(), out);
        } else if (expr instanceof InExpr) {
            InExpr in = (InExpr) expr;
            collectWindowFunctions(in.getExpression(), out);
            for (Expression v : in.getValues()) {
                collectWindowFunctions(v, out);
            }
        } else if (expr instanceof CaseExpr) {
            CaseExpr c = (CaseExpr) expr;
            collectWindowFunctions(c.getOperand(), out);
            for (Expression cond : c.getConditions()) {
                collectWindowFunctions(cond, out);
            }
            for (Expression res : c.getResults()) {
                collectWindowFunctions(res, out);
            }
            collectWindowFunctions(c.getElseResult(), out);
        } else if (expr instanceof FunctionCall) {
            for (Expression arg : ((FunctionCall) expr).getArguments()) {
                collectWindowFunctions(arg, out);
            }
        }
    }

    private List<Object> evaluateWindow(WindowFuncExpr w, List<Map<String, Object>> rows) {
        int n = rows.size();
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        final List<Map<String, Object>> finalRows = rows;
        final List<Expression> partitionBy = w.getPartitionBy();
        final List<SortKey> orderByKeys = w.getOrderBy();
        Arrays.sort(order, (a, b) -> {
            for (Expression p : partitionBy) {
                int cmp = compareValues(evaluate(p, finalRows.get(a)), evaluate(p, finalRows.get(b)));
                if (cmp != 0) return cmp;
            }
            for (SortKey key : orderByKeys) {
                int cmp = compareValues(evaluate(key.getExpression(), finalRows.get(a)),
                        evaluate(key.getExpression(), finalRows.get(b)));
                if (cmp != 0) return key.isDescending() ? -cmp : cmp;
            }
            return a - b; // 稳定：同键保持原行序
        });

        String funcName = w.getName().toUpperCase();
        boolean rankingWindow = "ROW_NUMBER".equals(funcName) || "RANK".equals(funcName)
                || "DENSE_RANK".equals(funcName);
        boolean aggregateWindow = isWindowAggregate(funcName);
        if (!rankingWindow && !aggregateWindow) {
            throw new SqlException("不支持的窗口函数: " + w.getName()
                    + "（支持 ROW_NUMBER / RANK / DENSE_RANK，以及 SUM / COUNT / AVG / MAX / MIN 聚合窗口）");
        }
        if (aggregateWindow) {
            validateWindowAggregateArgs(w, funcName);
        }

        List<Object> values = new ArrayList<>(Collections.nCopies(n, null));
        int pos = 0;
        while (pos < n) {
            // 逐分区处理
            int start = pos;
            while (pos < n && !partitionChanged(partitionBy, finalRows.get(order[start]), finalRows.get(order[pos]))) {
                pos++;
            }
            int end = pos;
            if (rankingWindow) {
                long rank = 0;
                long denseRank = 0;
                for (int i = start; i < end; i++) {
                    int rowIdx = order[i];
                    if (i == start) {
                        rank = 1;
                        denseRank = 1;
                    } else {
                        int prev = order[i - 1];
                        boolean tied = orderKeysEqual(orderByKeys, finalRows.get(prev), finalRows.get(rowIdx));
                        if (!tied) {
                            rank = i - start + 1;
                            denseRank++;
                        }
                    }
                    switch (funcName) {
                        case "ROW_NUMBER":
                            values.set(rowIdx, (long) (i - start + 1));
                            break;
                        case "RANK":
                            values.set(rowIdx, rank);
                            break;
                        case "DENSE_RANK":
                            values.set(rowIdx, denseRank);
                            break;
                        default:
                            break;
                    }
                }
            } else {
                List<Map<String, Object>> frame = new ArrayList<>();
                if (orderByKeys.isEmpty()) {
                    // 无 ORDER BY：整分区聚合，分区内所有行得到同一个值
                    for (int i = start; i < end; i++) {
                        frame.add(finalRows.get(order[i]));
                    }
                    Object agg = evaluateAggregateFunction(windowAggregateCall(w, funcName), frame);
                    for (int i = start; i < end; i++) {
                        values.set(order[i], agg);
                    }
                } else {
                    // 有 ORDER BY：默认 RANGE BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW，
                    // 同序（peer）行一起进入当前帧，累计聚合值相同
                    int i = start;
                    while (i < end) {
                        int peerEnd = i + 1;
                        while (peerEnd < end && orderKeysEqual(orderByKeys,
                                finalRows.get(order[i]), finalRows.get(order[peerEnd]))) {
                            peerEnd++;
                        }
                        for (int j = i; j < peerEnd; j++) {
                            frame.add(finalRows.get(order[j]));
                        }
                        Object agg = evaluateAggregateFunction(windowAggregateCall(w, funcName), frame);
                        for (int j = i; j < peerEnd; j++) {
                            values.set(order[j], agg);
                        }
                        i = peerEnd;
                    }
                }
            }
        }
        return values;
    }

    private boolean isWindowAggregate(String funcName) {
        return "SUM".equals(funcName) || "COUNT".equals(funcName) || "AVG".equals(funcName)
                || "MAX".equals(funcName) || "MIN".equals(funcName);
    }

    private void validateWindowAggregateArgs(WindowFuncExpr w, String funcName) {
        List<Expression> args = w.getArguments();
        if (args.isEmpty()) {
            throw new SqlException("窗口函数 " + w.getName() + " 缺少参数");
        }
        if (!"COUNT".equals(funcName) && args.size() != 1) {
            throw new SqlException("窗口函数 " + w.getName() + " 只支持单参数，实际参数数量: " + args.size());
        }
        if (args.size() > 1) {
            throw new SqlException("窗口函数 " + w.getName() + " 只支持单参数，实际参数数量: " + args.size());
        }
    }

    private FunctionCall windowAggregateCall(WindowFuncExpr w, String funcName) {
        return new FunctionCall(funcName, w.getArguments(), false);
    }

    private boolean partitionChanged(List<Expression> partitionBy, Map<String, Object> a, Map<String, Object> b) {
        for (Expression p : partitionBy) {
            Object va = evaluate(p, a);
            Object vb = evaluate(p, b);
            if (!Objects.equals(canonicalKey(va), canonicalKey(vb))) {
                return true;
            }
        }
        return false;
    }

    private boolean orderKeysEqual(List<SortKey> orderByKeys, Map<String, Object> a, Map<String, Object> b) {
        for (SortKey key : orderByKeys) {
            Object va = evaluate(key.getExpression(), a);
            Object vb = evaluate(key.getExpression(), b);
            if (compareValues(va, vb) != 0) {
                return false;
            }
        }
        return true;
    }

    private List<Map<String, Object>> applyOrderBy(List<Map<String, Object>> rows, List<SortKey> sortKeys) {
        List<Map<String, Object>> result = new ArrayList<>(rows);
        result.sort((a, b) -> {
            for (SortKey key : sortKeys) {
                Object va = evaluate(key.getExpression(), a);
                Object vb = evaluate(key.getExpression(), b);
                int cmp = compareValues(va, vb);
                if (cmp != 0) {
                    return key.isDescending() ? -cmp : cmp;
                }
            }
            return 0;
        });
        return result;
    }

    // ==================== 隐式聚合 ====================

    /**
     * 递归扫描一个表达式树里是否出现聚合函数。
     * <p>
     * 顶层只是 {@code SUM(x)*1.0/COUNT(*)} 这种 BinaryExpr 时，原来的"只看顶层
     * {@code FunctionCall}"会把隐式聚合漏判，逐行退化返回 N 行；这里改成深度优先。
     */
    private boolean hasAggregateFunction(List<Expression> selectItems) {
        for (Expression item : selectItems) {
            if (containsAggregate(item)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsAggregate(Expression expr) {
        if (expr == null) {
            return false;
        }
        if (expr instanceof FunctionCall) {
            return AGGREGATE_FUNCTIONS.contains(((FunctionCall) expr).getName());
        }
        if (expr instanceof AliasedExpr) {
            return containsAggregate(((AliasedExpr) expr).getExpression());
        }
        if (expr instanceof BinaryExpr) {
            return containsAggregate(((BinaryExpr) expr).getLeft())
                    || containsAggregate(((BinaryExpr) expr).getRight());
        }
        if (expr instanceof UnaryExpr) {
            return containsAggregate(((UnaryExpr) expr).getOperand());
        }
        if (expr instanceof CastExpr) {
            return containsAggregate(((CastExpr) expr).getExpression());
        }
        if (expr instanceof BetweenExpr) {
            return containsAggregate(((BetweenExpr) expr).getExpression())
                    || containsAggregate(((BetweenExpr) expr).getLow())
                    || containsAggregate(((BetweenExpr) expr).getHigh());
        }
        if (expr instanceof InExpr) {
            return containsAggregate(((InExpr) expr).getExpression());
        }
        if (expr instanceof CaseExpr) {
            CaseExpr c = (CaseExpr) expr;
            if (containsAggregate(c.getOperand()) || containsAggregate(c.getElseResult())) {
                return true;
            }
            for (Expression cond : c.getConditions()) {
                if (containsAggregate(cond)) return true;
            }
            for (Expression res : c.getResults()) {
                if (containsAggregate(res)) return true;
            }
            return false;
        }
        return false;
    }

    private List<Map<String, Object>> applyImplicitAggregate(List<Map<String, Object>> rows,
                                                              List<Expression> selectItems) {
        LinkedHashMap<String, Object> resultRow = new LinkedHashMap<>();
        for (Expression item : selectItems) {
            String outputName = getExprOutputName(item);
            Expression expr = item instanceof AliasedExpr ? ((AliasedExpr) item).getExpression() : item;
            resultRow.put(outputName, evaluateForImplicitAggregate(expr, rows));
        }
        return Collections.singletonList(resultRow);
    }

    /**
     * 隐式聚合（无 GROUP BY）下的 HAVING：聚合调用对原始全集求值，
     * 别名/裸列引用对聚合后的单行求值——此前对聚合结果行重新聚合，HAVING SUM(v) 恒判 0。
     */
    private boolean evaluateImplicitHaving(Expression having,
                                           List<Map<String, Object>> originalRows,
                                           List<Map<String, Object>> aggregatedRows) {
        // applyImplicitAggregate 恒返回单行，这里直接取（不再写假防御分支误导读者）
        Map<String, Object> evalRow = new LinkedHashMap<>(aggregatedRows.get(0));
        for (FunctionCall agg : collectAggregateCalls(having)) {
            String key = getExprOutputName(agg);
            if (!evalRow.containsKey(key)) {
                evalRow.put(key, evaluateAggregateFunction(agg, originalRows));
            }
        }
        if (!originalRows.isEmpty()) {
            // 裸列引用按组代表行取值（MySQL 宽松语义）；只进求值副本，不写回输出行
            for (Map.Entry<String, Object> e : originalRows.get(0).entrySet()) {
                evalRow.putIfAbsent(e.getKey(), e.getValue());
            }
        }
        return toBool(evaluate(having, evalRow));
    }

    static boolean isStarSelect(List<Expression> selectItems) {
        return selectItems.size() == 1 && selectItems.get(0) instanceof ColumnRef
                && "*".equals(((ColumnRef) selectItems.get(0)).getColumn());
    }

    /** 剥掉内部 join 上下文键（含 "." 的前缀键），只留裸列名，保序。 */
    private static List<Map<String, Object>> stripPrefixedKeys(List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            boolean hasPrefixed = false;
            for (String key : row.keySet()) {
                if (key.indexOf('.') >= 0) {
                    hasPrefixed = true;
                    break;
                }
            }
            if (!hasPrefixed) {
                out.add(row);
                continue;
            }
            LinkedHashMap<String, Object> clean = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : row.entrySet()) {
                if (e.getKey().indexOf('.') < 0) {
                    clean.put(e.getKey(), e.getValue());
                }
            }
            out.add(clean);
        }
        return out;
    }

    /**
     * 隐式聚合求值：表达式树里聚合函数走全集，非聚合节点走首行（同 SQL 同义）。
     * 让 {@code SUM(x)*1.0/COUNT(*)} 这种包裹聚合整棵子树都能在隐式聚合模式下拿到单行结果。
     */
    private Object evaluateForImplicitAggregate(Expression expr, List<Map<String, Object>> rows) {
        if (expr instanceof FunctionCall && isAggregateCall((FunctionCall) expr)) {
            // 空集也走聚合分支：COUNT(*)→0、SUM→0（与 GROUP BY 空表口径一致）、AVG/MAX/MIN→null
            return evaluateAggregateFunction((FunctionCall) expr, rows);
        }
        if (rows.isEmpty()) {
            // 非聚合部分对空集取 NULL（SQL 语义）
            return null;
        }
        if (expr instanceof AliasedExpr) {
            return evaluateForImplicitAggregate(((AliasedExpr) expr).getExpression(), rows);
        }
        if (expr instanceof BinaryExpr) {
            BinaryExpr bin = (BinaryExpr) expr;
            Object l = evaluateForImplicitAggregate(bin.getLeft(), rows);
            Object r = evaluateForImplicitAggregate(bin.getRight(), rows);
            switch (bin.getOperator()) {
                case "=": case "==": return numericEquals(l, r);
                case "<>": case "!=": return l != null && r != null && !numericEquals(l, r);
                case "<": return compareValues(l, r) < 0;
                case ">": return compareValues(l, r) > 0;
                case "<=": return compareValues(l, r) <= 0;
                case ">=": return compareValues(l, r) >= 0;
                case "AND": return toBool(l) && toBool(r);
                case "OR": return toBool(l) || toBool(r);
                case "+": case "-": case "*": case "/": case "%":
                    return doArithmetic(l, bin.getOperator(), r);
            }
            throw new SqlException("未知的二元运算符: " + bin.getOperator());
        }
        if (expr instanceof UnaryExpr) {
            UnaryExpr unary = (UnaryExpr) expr;
            Object operand = evaluateForImplicitAggregate(unary.getOperand(), rows);
            if ("NOT".equals(unary.getOperator())) {
                return !toBool(operand);
            }
            if ("-".equals(unary.getOperator())) {
                if (operand == null) return null;
                if (operand instanceof Number) return -((Number) operand).doubleValue();
                return null;
            }
            throw new SqlException("未知的一元运算符: " + unary.getOperator());
        }
        if (expr instanceof CastExpr) {
            return castValue(evaluateForImplicitAggregate(((CastExpr) expr).getExpression(), rows),
                    ((CastExpr) expr).getTargetType());
        }
        if (expr instanceof IsNullExpr) {
            IsNullExpr isNull = (IsNullExpr) expr;
            Object val = evaluateForImplicitAggregate(isNull.getExpression(), rows);
            return isNull.isNegated() ? val != null : val == null;
        }
        if (expr instanceof BetweenExpr) {
            BetweenExpr between = (BetweenExpr) expr;
            Object val = evaluateForImplicitAggregate(between.getExpression(), rows);
            Object low = evaluateForImplicitAggregate(between.getLow(), rows);
            Object high = evaluateForImplicitAggregate(between.getHigh(), rows);
            boolean inRange = compareValues(val, low) >= 0 && compareValues(val, high) <= 0;
            return between.isNegated() ? !inRange : inRange;
        }
        if (expr instanceof InExpr) {
            InExpr inExpr = (InExpr) expr;
            Object val = evaluateForImplicitAggregate(inExpr.getExpression(), rows);
            boolean found = false;
            for (Expression v : inExpr.getValues()) {
                if (Objects.equals(val, evaluateForImplicitAggregate(v, rows))) {
                    found = true;
                    break;
                }
            }
            return inExpr.isNegated() ? !found : found;
        }
        // 非聚合叶子（列名 / 字面量 / 普通函数）：按首行求值（同 SQL 同义）。
        Map<String, Object> firstRow = rows.get(0);
        if (expr instanceof Literal) {
            return ((Literal) expr).getValue();
        }
        if (expr instanceof ColumnRef) {
            ColumnRef col = (ColumnRef) expr;
            if ("*".equals(col.getColumn())) return null;
            if (col.getTable() != null) {
                Object val = VirtualTable.getCellValue(firstRow, col.getQualifiedName());
                if (val != null || firstRow.containsKey(col.getQualifiedName())) return val;
            }
            return VirtualTable.getCellValue(firstRow, col.getColumn());
        }
        // 普通函数：以首行为上下文求值（与 evaluate 一致；无副作用参与聚合）
        if (expr instanceof FunctionCall) {
            return evaluateFunction((FunctionCall) expr, firstRow);
        }
        return evaluate(expr, firstRow);
    }

    // ==================== GROUP BY ====================

    private List<Map<String, Object>> applyGroupBy(List<Map<String, Object>> rows,
                                                    List<Expression> groupByExprs,
                                                    List<Expression> selectItems,
                                                    Expression havingClause,
                                                    List<SortKey> orderBy) {
        Map<List<Object>, List<Map<String, Object>>> groups = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            List<Object> key = computeGroupKey(groupByExprs, row);
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        List<List<Map<String, Object>>> resultGroups = new ArrayList<>();
        for (Map.Entry<List<Object>, List<Map<String, Object>>> entry : groups.entrySet()) {
            List<Map<String, Object>> groupRows = entry.getValue();
            Map<String, Object> firstRow = groupRows.get(0);
            LinkedHashMap<String, Object> resultRow = new LinkedHashMap<>();

            for (Expression expr : groupByExprs) {
                String name = getExprOutputName(expr);
                resultRow.put(name, evaluate(expr, firstRow));
            }

            for (Expression item : selectItems) {
                String outputName = getExprOutputName(item);
                if (!resultRow.containsKey(outputName)) {
                    resultRow.put(outputName, evaluateSelectItemForGroup(item, groupRows, firstRow));
                }
            }

            // HAVING 里的聚合调用（含 SELECT 未出现的）先在求值副本里物化，
            // 再走普通行级求值——HAVING SUM(x) 直接引用与别名引用都可达，
            // 副本用完即弃，不会把仅用于比较的聚合键漏进输出行。
            if (havingClause != null) {
                Map<String, Object> havingRow = groupEvalRow(resultRow, groupRows, havingClause);
                if (!evaluateBool(havingClause, havingRow)) {
                    continue;
                }
            }

            result.add(resultRow);
            resultGroups.add(groupRows);
        }

        if (orderBy != null && !orderBy.isEmpty()) {
            // 分组后 ORDER BY 在组上下文里求值：SUM(v) 这类未起别名的聚合表达式
            // 在投影后的行上拿不到值（stash 未命中会按列求值得到 null），必须回组内取数。
            List<Integer> idx = new ArrayList<>(result.size());
            for (int i = 0; i < result.size(); i++) {
                idx.add(i);
            }
            List<Map<String, Object>> sortRows = new ArrayList<>(result.size());
            for (int i = 0; i < result.size(); i++) {
                sortRows.add(sortedEvalRow(result.get(i), resultGroups.get(i), orderBy));
            }
            idx.sort((a, b) -> {
                Map<String, Object> ra = sortRows.get(a);
                Map<String, Object> rb = sortRows.get(b);
                for (SortKey key : orderBy) {
                    Object va = evaluate(key.getExpression(), ra);
                    Object vb = evaluate(key.getExpression(), rb);
                    int cmp = compareValues(va, vb);
                    if (cmp != 0) {
                        return key.isDescending() ? -cmp : cmp;
                    }
                }
                return 0;
            });
            List<Map<String, Object>> sorted = new ArrayList<>(result.size());
            for (Integer i : idx) {
                sorted.add(result.get(i));
            }
            result = sorted;
        }
        return result;
    }

    /** 在 resultRow 副本上补齐表达式中聚合调用的组内求值结果（不写回 resultRow）。 */
    private Map<String, Object> groupEvalRow(Map<String, Object> resultRow,
                                             List<Map<String, Object>> groupRows,
                                             Expression expr) {
        Map<String, Object> evalRow = new LinkedHashMap<>(resultRow);
        for (FunctionCall agg : collectAggregateCalls(expr)) {
            String key = getExprOutputName(agg);
            if (!evalRow.containsKey(key)) {
                evalRow.put(key, evaluateAggregateFunction(agg, groupRows));
            }
        }
        putGroupColumns(evalRow, groupRows);
        return evalRow;
    }

    /** 裸列引用回退到组代表行（MySQL 宽松语义）：HAVING/ORDER BY 引用未投影列时有值可取 */
    private static void putGroupColumns(Map<String, Object> evalRow, List<Map<String, Object>> groupRows) {
        if (!groupRows.isEmpty()) {
            for (Map.Entry<String, Object> e : groupRows.get(0).entrySet()) {
                evalRow.putIfAbsent(e.getKey(), e.getValue());
            }
        }
    }

    /** 分组排序求值行：结果行 + 所有排序键表达式里聚合调用的组内值 + 组代表行列（副本，不污染输出）。 */
    private Map<String, Object> sortedEvalRow(Map<String, Object> resultRow,
                                              List<Map<String, Object>> groupRows,
                                              List<SortKey> orderBy) {
        Map<String, Object> evalRow = new LinkedHashMap<>(resultRow);
        for (SortKey key : orderBy) {
            for (FunctionCall agg : collectAggregateCalls(key.getExpression())) {
                String stashKey = getExprOutputName(agg);
                if (!evalRow.containsKey(stashKey)) {
                    evalRow.put(stashKey, evaluateAggregateFunction(agg, groupRows));
                }
            }
        }
        putGroupColumns(evalRow, groupRows);
        return evalRow;
    }

    /**
     * 收集表达式树里所有的聚合函数调用（去重按实例）。
     */
    private List<FunctionCall> collectAggregateCalls(Expression expr) {
        List<FunctionCall> out = new ArrayList<>();
        collectAggregateCalls(expr, out);
        return out;
    }

    private void collectAggregateCalls(Expression expr, List<FunctionCall> out) {
        if (expr == null) {
            return;
        }
        if (expr instanceof FunctionCall) {
            FunctionCall f = (FunctionCall) expr;
            if (isAggregateCall(f)) {
                out.add(f);
                return;
            }
            for (Expression arg : f.getArguments()) {
                collectAggregateCalls(arg, out);
            }
            return;
        }
        if (expr instanceof AliasedExpr) {
            collectAggregateCalls(((AliasedExpr) expr).getExpression(), out);
        } else if (expr instanceof BinaryExpr) {
            collectAggregateCalls(((BinaryExpr) expr).getLeft(), out);
            collectAggregateCalls(((BinaryExpr) expr).getRight(), out);
        } else if (expr instanceof UnaryExpr) {
            collectAggregateCalls(((UnaryExpr) expr).getOperand(), out);
        } else if (expr instanceof CastExpr) {
            collectAggregateCalls(((CastExpr) expr).getExpression(), out);
        } else if (expr instanceof IsNullExpr) {
            collectAggregateCalls(((IsNullExpr) expr).getExpression(), out);
        } else if (expr instanceof BetweenExpr) {
            collectAggregateCalls(((BetweenExpr) expr).getExpression(), out);
            collectAggregateCalls(((BetweenExpr) expr).getLow(), out);
            collectAggregateCalls(((BetweenExpr) expr).getHigh(), out);
        } else if (expr instanceof InExpr) {
            collectAggregateCalls(((InExpr) expr).getExpression(), out);
            for (Expression v : ((InExpr) expr).getValues()) {
                if (v != null) collectAggregateCalls(v, out);
            }
        } else if (expr instanceof CaseExpr) {
            CaseExpr c = (CaseExpr) expr;
            collectAggregateCalls(c.getOperand(), out);
            for (Expression cond : c.getConditions()) collectAggregateCalls(cond, out);
            for (Expression res : c.getResults()) collectAggregateCalls(res, out);
            collectAggregateCalls(c.getElseResult(), out);
        }
    }

    private List<Object> computeGroupKey(List<Expression> groupByExprs, Map<String, Object> row) {
        List<Object> key = new ArrayList<>(groupByExprs.size());
        for (Expression expr : groupByExprs) {
            key.add(canonicalKey(evaluate(expr, row)));
        }
        return key;
    }

    /**
     * 分组/去重/分区用的规范化键：保留 null 与类型差异，数值按数值相等（1 与 1.0 同键）。
     */
    private Object canonicalKey(Object val) {
        if (val == null) return null;
        if (val instanceof Number) {
            if (val instanceof Double || val instanceof Float) {
                double d = ((Number) val).doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    return "F:" + d;
                }
            }
            try {
                return new BigDecimal(val.toString()).stripTrailingZeros();
            } catch (NumberFormatException e) {
                return val;
            }
        }
        return val;
    }

    private Object evaluateSelectItemForGroup(Expression item, List<Map<String, Object>> groupRows, Map<String, Object> firstRow) {
        Expression expr;
        if (item instanceof AliasedExpr) {
            expr = ((AliasedExpr) item).getExpression();
        } else {
            expr = item;
        }

        if (expr instanceof FunctionCall && isAggregateCall((FunctionCall) expr)) {
            return evaluateAggregateFunction((FunctionCall) expr, groupRows);
        }
        // 聚合包裹在表达式里（如 SUM(x)*1.0/COUNT(*)）：先把组内聚合值物化进求值副本再算
        if (containsAggregate(expr)) {
            Map<String, Object> evalRow = groupEvalRow(firstRow, groupRows, expr);
            return evaluate(expr, evalRow);
        }
        // 非聚合函数（DATE/IF/INSTR/JSON_* 等）按标量对组代表行求值（MySQL 宽松语义）
        return evaluate(expr, firstRow);
    }

    private boolean isAggregateCall(FunctionCall func) {
        return AGGREGATE_FUNCTIONS.contains(func.getName());
    }

    private Object evaluateAggregateFunction(FunctionCall func, List<Map<String, Object>> rows) {
        String funcName = func.getName();
        List<Expression> args = func.getArguments();

        switch (funcName) {
            case "COUNT": {
                if (args.size() == 1 && args.get(0) instanceof ColumnRef
                        && "*".equals(((ColumnRef) args.get(0)).getColumn())) {
                    return (long) rows.size();
                }
                long count = 0;
                for (Map<String, Object> row : rows) {
                    Object val = evaluate(args.get(0), row);
                    if (val != null) count++;
                }
                return count;
            }
            case "SUM": {
                // 类型口径与 zlang.shape.Aggregates 对齐：
                // 全整型列给 Long，掺了浮点才给 Double（前端拿到的 1000 不该渲染成 1000.0）
                BigDecimal sum = BigDecimal.ZERO;
                boolean integral = true;
                for (Map<String, Object> row : rows) {
                    Object val = evaluate(args.get(0), row);
                    if (val != null) {
                        sum = sum.add(toBigDecimal(val));
                        integral &= isIntegralValue(val);
                    }
                }
                if (integral) {
                    try {
                        return sum.longValueExact();
                    } catch (ArithmeticException e) {
                        return sum; // 超出 long 的整型和，保精度降级为 BigDecimal
                    }
                }
                return sum.doubleValue();
            }
            case "AVG": {
                BigDecimal sum = BigDecimal.ZERO;
                long count = 0;
                for (Map<String, Object> row : rows) {
                    Object val = evaluate(args.get(0), row);
                    if (val != null) {
                        sum = sum.add(toBigDecimal(val));
                        count++;
                    }
                }
                if (count == 0) return null;
                BigDecimal avg = sum.divide(BigDecimal.valueOf(count), 10, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
                // stripTrailingZeros 会把 100 变成 1E+2（scale<0），Jackson 会原样序列化成科学计数法
                if (avg.scale() < 0) {
                    avg = avg.setScale(0);
                }
                return avg;
            }
            case "MAX": {
                Object max = null;
                for (Map<String, Object> row : rows) {
                    Object val = evaluate(args.get(0), row);
                    if (val != null && (max == null || compareValues(val, max) > 0)) {
                        max = val;
                    }
                }
                return max;
            }
            case "MIN": {
                Object min = null;
                for (Map<String, Object> row : rows) {
                    Object val = evaluate(args.get(0), row);
                    if (val != null && (min == null || compareValues(val, min) < 0)) {
                        min = val;
                    }
                }
                return min;
            }
            case "GROUP_CONCAT": {
                List<Expression> gArgs = func.getArguments();
                if (gArgs.isEmpty()) {
                    return null;
                }
                Expression valueExpr = gArgs.get(0);
                String separator = ",";
                if (gArgs.size() == 3 && gArgs.get(1) instanceof ColumnRef
                        && "SEPARATOR".equalsIgnoreCase(((ColumnRef) gArgs.get(1)).getColumn())) {
                    Object sepVal = rows.isEmpty() ? null : evaluate(gArgs.get(2), rows.get(0));
                    separator = sepVal != null ? sepVal.toString() : ",";
                }
                Set<Object> seen = func.isDistinct() ? new LinkedHashSet<>() : null;
                StringBuilder joined = new StringBuilder();
                for (Map<String, Object> row : rows) {
                    Object val = evaluate(valueExpr, row);
                    if (val == null) {
                        continue;
                    }
                    if (seen != null && !seen.add(canonicalKey(val))) {
                        continue;
                    }
                    if (joined.length() > 0) {
                        joined.append(separator);
                    }
                    joined.append(val);
                }
                return joined.length() == 0 ? null : joined.toString();
            }
            default:
                throw new SqlException("未知的聚合函数: " + funcName);
        }
    }

    // ==================== DISTINCT ====================

    private List<Map<String, Object>> applyDistinct(List<Map<String, Object>> rows) {
        LinkedHashSet<List<Object>> seen = new LinkedHashSet<>();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            List<Object> key = new ArrayList<>(row.size());
            for (Object val : row.values()) {
                key.add(canonicalKey(val));
            }
            if (seen.add(key)) {
                result.add(row);
            }
        }
        return result;
    }

    // ==================== LIMIT / OFFSET ====================

    private List<Map<String, Object>> applyLimitOffset(List<Map<String, Object>> rows, Integer offset, Integer limit) {
        int start = offset != null ? Math.max(0, offset) : 0;
        int end = limit != null ? Math.min(rows.size(), start + limit) : rows.size();
        if (start >= rows.size()) return Collections.emptyList();
        return new ArrayList<>(rows.subList(start, end));
    }

    // ==================== 表达式求值 ====================

    public Object evaluate(Expression expr, Map<String, Object> row) {
        if (expr == null) return null;

        if (expr instanceof Literal) {
            return ((Literal) expr).getValue();
        }

        if (expr instanceof ColumnRef) {
            ColumnRef col = (ColumnRef) expr;
            if ("*".equals(col.getColumn())) return null;
            if (col.getTable() != null) {
                Object val = VirtualTable.getCellValue(row, col.getQualifiedName());
                if (val != null || row.containsKey(col.getQualifiedName())) return val;
            }
            return VirtualTable.getCellValue(row, col.getColumn());
        }

        if (expr instanceof BinaryExpr) {
            BinaryExpr bin = (BinaryExpr) expr;
            String op = bin.getOperator();

            if ("AND".equals(op)) {
                return toBool(evaluate(bin.getLeft(), row)) && toBool(evaluate(bin.getRight(), row));
            }
            if ("OR".equals(op)) {
                return toBool(evaluate(bin.getLeft(), row)) || toBool(evaluate(bin.getRight(), row));
            }

            Object left = evaluate(bin.getLeft(), row);
            Object right = evaluate(bin.getRight(), row);

            switch (op) {
                case "=":
                case "==": return numericEquals(left, right);
                case "<>":
                case "!=": return left != null && right != null && !numericEquals(left, right);
                case "<": return compareValues(left, right) < 0;
                case ">": return compareValues(left, right) > 0;
                case "<=": return compareValues(left, right) <= 0;
                case ">=": return compareValues(left, right) >= 0;
                case "LIKE": return matchLike(left != null ? left.toString() : "", right != null ? right.toString() : "");
                case "+": case "-": case "*": case "/": case "%":
                    return doArithmetic(left, op, right);
            }
            throw new SqlException("未知的二元运算符: " + op);
        }

        if (expr instanceof UnaryExpr) {
            UnaryExpr unary = (UnaryExpr) expr;
            Object operand = evaluate(unary.getOperand(), row);
            switch (unary.getOperator()) {
                case "NOT": return !toBool(operand);
                case "-":
                    if (operand == null) return null;
                    if (operand instanceof Number) return -((Number) operand).doubleValue();
                    return null;
                default:
                    throw new SqlException("未知的一元运算符: " + unary.getOperator());
            }
        }

        if (expr instanceof FunctionCall) {
            return evaluateFunction((FunctionCall) expr, row);
        }

        if (expr instanceof CastExpr) {
            CastExpr cast = (CastExpr) expr;
            Object val = evaluate(cast.getExpression(), row);
            return castValue(val, cast.getTargetType());
        }

        if (expr instanceof IsNullExpr) {
            IsNullExpr isNull = (IsNullExpr) expr;
            Object val = evaluate(isNull.getExpression(), row);
            return isNull.isNegated() ? val != null : val == null;
        }

        if (expr instanceof BetweenExpr) {
            BetweenExpr between = (BetweenExpr) expr;
            Object val = evaluate(between.getExpression(), row);
            Object low = evaluate(between.getLow(), row);
            Object high = evaluate(between.getHigh(), row);
            boolean inRange = compareValues(val, low) >= 0 && compareValues(val, high) <= 0;
            return between.isNegated() ? !inRange : inRange;
        }

        if (expr instanceof InExpr) {
            InExpr inExpr = (InExpr) expr;
            Object val = evaluate(inExpr.getExpression(), row);
            // 未预物化的子查询兜底（理论上 execute 入口已统一物化）
            List<Object> candidates;
            if (inExpr.getSubquery() != null) {
                List<Map<String, Object>> subRows = execute(inExpr.getSubquery());
                candidates = new ArrayList<>(subRows.size());
                for (Map<String, Object> subRow : subRows) {
                    candidates.add(subRow.isEmpty() ? null : subRow.values().iterator().next());
                }
            } else {
                candidates = new ArrayList<>(inExpr.getValues().size());
                for (Expression v : inExpr.getValues()) {
                    candidates.add(evaluate(v, row));
                }
            }
            boolean found = false;
            for (Object vVal : candidates) {
                if (numericEquals(val, vVal)) {
                    found = true;
                    break;
                }
            }
            return inExpr.isNegated() ? !found : found;
        }

        if (expr instanceof CaseExpr) {
            CaseExpr caseExpr = (CaseExpr) expr;
            Object operand = caseExpr.getOperand() != null ? evaluate(caseExpr.getOperand(), row) : null;
            for (int i = 0; i < caseExpr.getConditions().size(); i++) {
                Expression cond = caseExpr.getConditions().get(i);
                Expression result = caseExpr.getResults().get(i);
                if (caseExpr.getOperand() != null) {
                    if (numericEquals(operand, evaluate(cond, row))) {
                        return evaluate(result, row);
                    }
                } else if (toBool(evaluate(cond, row))) {
                    return evaluate(result, row);
                }
            }
            return caseExpr.getElseResult() != null ? evaluate(caseExpr.getElseResult(), row) : null;
        }

        if (expr instanceof WindowFuncExpr) {
            WindowEvalContext ctx = windowEvalContext.get();
            if (ctx != null) {
                List<Object> vals = ctx.values.get(expr);
                if (vals != null) {
                    return vals.get(ctx.rowIndex);
                }
            }
            throw new SqlException("窗口函数 " + ((WindowFuncExpr) expr).getName()
                    + " 仅支持在 SELECT 列表中使用（不支持 WHERE/HAVING/GROUP BY；ORDER BY 请先起别名再引用）");
        }

        throw new SqlException("不支持的表达式类型: " + expr.getClass().getSimpleName());
    }

    public boolean evaluateBool(Expression expr, Map<String, Object> row) {
        Object result = evaluate(expr, row);
        return toBool(result);
    }

    // ==================== 函数调用 ====================

    private Object evaluateFunction(FunctionCall func, Map<String, Object> row) {
        String funcName = func.getName();
        List<Expression> args = func.getArguments();

        // 组结果行上已物化的聚合值直接取（HAVING/外层包裹表达式场景）
        if (isAggregateCall(func)) {
            String stashKey = getExprOutputName(func);
            if (row.containsKey(stashKey)) {
                return row.get(stashKey);
            }
            // 聚合名落到行级求值且没有物化值：假值（COUNT(*)→1、SUM→单行值）会静默污染
            // WHERE/ORDER BY 结果（同 MySQL Invalid use of group function），必须响亮报错
            throw new SqlException("聚合函数 " + funcName
                    + " 不能用在没有聚合上下文（无 GROUP BY 且 SELECT 无聚合）的行级求值里: "
                    + func + "；请改写为 GROUP BY 查询或把聚合放进 SELECT/HAVING");
        }

        SqlFunctionDef def = SqlFunctionRegistry.get().find(funcName);
        if (def != null) {
            Object[] resolvedArgs = new Object[args.size()];
            for (int i = 0; i < args.size(); i++) {
                resolvedArgs[i] = evaluate(args.get(i), row);
            }
            return def.exec(row, resolvedArgs);
        }

        throw new SqlException("未知的函数: " + funcName
                + "（内置函数已随注册表自动注册，请检查拼写；自定义函数需先 SqlFunctionRegistry.get().register(...)）");
    }

    // ==================== 工具方法 ====================

    private Object doArithmetic(Object a, String op, Object b) {
        if (a == null || b == null) return null;
        double av = toDouble(a), bv = toDouble(b);
        switch (op) {
            case "+": return av + bv;
            case "-": return av - bv;
            case "*": return av * bv;
            case "/": return bv == 0 ? null : av / bv;
            case "%": return bv == 0 ? null : av % bv;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private int compareValues(Object a, Object b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        if (a instanceof Comparable && b instanceof Comparable) {
            if (a.getClass().isAssignableFrom(b.getClass()) || b.getClass().isAssignableFrom(a.getClass())) {
                return ((Comparable<Object>) a).compareTo(b);
            }
        }
        if (a instanceof Number && b instanceof Number) {
            return Double.compare(((Number) a).doubleValue(), ((Number) b).doubleValue());
        }
        return a.toString().compareTo(b.toString());
    }

    private boolean toBool(Object val) {
        if (val == null) return false;
        if (val instanceof Boolean) return (Boolean) val;
        if (val instanceof Number) return ((Number) val).doubleValue() != 0;
        return Boolean.parseBoolean(val.toString());
    }

    private double toDouble(Object val) {
        if (val instanceof Number) return ((Number) val).doubleValue();
        return Double.parseDouble(val.toString());
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val instanceof BigDecimal) return (BigDecimal) val;
        if (val instanceof Number) return BigDecimal.valueOf(((Number) val).doubleValue());
        return new BigDecimal(val.toString());
    }

    /**
     * 与 zlang.shape.Aggregates#isIntegral 同一口径：
     * 整型包装类恒真；BigDecimal 看 scale<=0；浮点看是否整值。
     */
    private boolean isIntegralValue(Object v) {
        if (v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte) {
            return true;
        }
        if (v instanceof BigDecimal) {
            return ((BigDecimal) v).scale() <= 0;
        }
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            return d == Math.floor(d) && !Double.isInfinite(d);
        }
        return false;
    }

    /**
     * SQL LIKE 匹配：{@code %} 匹配任意串、{@code _} 匹配单字符，其余字符一律按字面量转义
     * （含 . [ ] ( ) + * ? { } ^ $ | \），逐字符扫描后再拼接通配符，避免正则元字符裸露
     * 导致 PatternSyntaxException（如 {@code LIKE 'a[b'} / {@code LIKE 'a('}）或把 {@code +}/{@code *}
     * 当成量词误匹配。当前解析器不支持 ESCAPE 子句。
     */
    private boolean matchLike(String text, String pattern) {
        StringBuilder regex = new StringBuilder(pattern.length() * 2 + 2);
        regex.append('^');
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '%') {
                regex.append(".*");
            } else if (c == '_') {
                regex.append('.');
            } else {
                if ("\\.[]{}()*+?^$|".indexOf(c) >= 0) {
                    regex.append('\\');
                }
                regex.append(c);
            }
        }
        regex.append('$');
        return text.matches(regex.toString());
    }

    private boolean numericEquals(Object a, Object b) {
        if (a == null || b == null) return false;
        if (a instanceof Number && b instanceof Number) {
            return Double.compare(((Number) a).doubleValue(), ((Number) b).doubleValue()) == 0;
        }
        return Objects.equals(a, b);
    }

    private Object castValue(Object val, String targetType) {
        if (val == null) return null;
        String type = targetType.toUpperCase().trim();
        switch (type) {
            case "INTEGER": case "INT":
                if (val instanceof Number) return ((Number) val).intValue();
                return Integer.parseInt(val.toString());
            case "LONG": case "BIGINT":
                if (val instanceof Number) return ((Number) val).longValue();
                return Long.parseLong(val.toString());
            case "DOUBLE":
                if (val instanceof Number) return ((Number) val).doubleValue();
                return Double.parseDouble(val.toString());
            case "FLOAT":
                if (val instanceof Number) return ((Number) val).floatValue();
                return Float.parseFloat(val.toString());
            case "STRING": case "VARCHAR": case "TEXT":
                return val.toString();
            case "BOOLEAN": case "BOOL":
                return toBool(val);
            case "DECIMAL": case "NUMERIC":
                return toBigDecimal(val);
            default:
                return val;
        }
    }

    private String getExprOutputName(Expression expr) {
        if (expr instanceof AliasedExpr) {
            return ((AliasedExpr) expr).getAlias();
        }
        if (expr instanceof ColumnRef) {
            return ((ColumnRef) expr).getColumn();
        }
        if (expr instanceof FunctionCall) {
            FunctionCall fc = (FunctionCall) expr;
            StringBuilder sb = new StringBuilder(fc.getName()).append("(");
            for (int i = 0; i < fc.getArguments().size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(getExprOutputName(fc.getArguments().get(i)));
            }
            sb.append(")");
            return sb.toString();
        }
        return expr.toString();
    }


    // ==================== Schema 推断 ====================

    String explainName(Expression item) {
        if (item instanceof AliasedExpr) {
            return ((AliasedExpr) item).getAlias();
        }
        if (item instanceof ColumnRef) {
            return ((ColumnRef) item).getColumn();
        }
        if (item instanceof FunctionCall) {
            return getExprOutputName(item);
        }
        return item.toString();
    }

    String explainType(Expression item, VirtualTable main) {
        return inferType(item, main);
    }

    @SuppressWarnings("unchecked")
    private String inferType(Expression expr, VirtualTable main) {
        if (expr == null) {
            return "UNKNOWN";
        }
        if (expr instanceof AliasedExpr) {
            return inferType(((AliasedExpr) expr).getExpression(), main);
        }
        if (expr instanceof Literal) {
            Object v = ((Literal) expr).getValue();
            if (v == null) {
                return "NULL";
            }
            if (v instanceof Integer) return "INTEGER";
            if (v instanceof Long) return "LONG";
            if (v instanceof Number) return "DOUBLE";
            if (v instanceof Boolean) return "BOOLEAN";
            if (v instanceof java.time.LocalDate) return "DATE";
            if (v instanceof java.time.LocalDateTime) return "DATETIME";
            return "STRING";
        }
        if (expr instanceof ColumnRef) {
            ColumnRef col = (ColumnRef) expr;
            if ("*".equals(col.getColumn())) {
                return "ROW";
            }
            // 没有列元数据时从首行样本里拿：「dry-run 不取数」是底线，但列名已知时
            // 直接用样本碰一下类是便宜且 100% 准的；纯内存引擎下没有这一笔就 UNKNOWN。
            if (main != null) {
                Map<String, Object> sample = main.getRow(0);
                if (sample != null) {
                    Object v = VirtualTable.getCellValue(sample, col.getColumn());
                    if (v == null) {
                        return "UNKNOWN";
                    }
                    if (v instanceof Integer) return "INTEGER";
                    if (v instanceof Long) return "LONG";
                    if (v instanceof Number) return "DOUBLE";
                    if (v instanceof Boolean) return "BOOLEAN";
                    if (v instanceof java.time.LocalDate) return "DATE";
                    if (v instanceof java.time.LocalDateTime) return "DATETIME";
                    return "STRING";
                }
            }
            return "UNKNOWN";
        }
        if (expr instanceof CastExpr) {
            String t = ((CastExpr) expr).getTargetType().toUpperCase();
            switch (t) {
                case "INTEGER": case "INT": return "INTEGER";
                case "BIGINT": case "LONG": return "LONG";
                case "DOUBLE": case "FLOAT": case "REAL": return "DOUBLE";
                case "DECIMAL": case "NUMERIC": return "DECIMAL";
                case "BOOLEAN": case "BOOL": return "BOOLEAN";
                case "DATE": return "DATE";
                case "DATETIME": case "TIMESTAMP": return "DATETIME";
                case "STRING": case "VARCHAR": case "CHAR": return "STRING";
                default: return t;
            }
        }
        if (expr instanceof FunctionCall) {
            String fname = ((FunctionCall) expr).getName();
            if ("COUNT".equalsIgnoreCase(fname)) return "LONG";
            if ("SUM".equalsIgnoreCase(fname) || "AVG".equalsIgnoreCase(fname)) return "DECIMAL";
            if ("MAX".equalsIgnoreCase(fname) || "MIN".equalsIgnoreCase(fname)) {
                if (!((FunctionCall) expr).getArguments().isEmpty()) {
                    String child = inferType(((FunctionCall) expr).getArguments().get(0), main);
                    if (!"UNKNOWN".equals(child)) return child;
                }
                return "UNKNOWN";
            }
            if (((FunctionCall) expr).getArguments().isEmpty()) {
                return "UNKNOWN";
            }
            return inferType(((FunctionCall) expr).getArguments().get(0), main);
        }
        if (expr instanceof BinaryExpr) {
            String op = ((BinaryExpr) expr).getOperator();
            switch (op) {
                case "=": case "==": case "<>": case "!=":
                case "<": case ">": case "<=": case ">=":
                case "AND": case "OR":
                case "LIKE": case "IN": case "BETWEEN":
                    return "BOOLEAN";
                case "+": case "-": case "*": case "/": case "%":
                    return "DOUBLE";
                default:
                    return "UNKNOWN";
            }
        }
        if (expr instanceof IsNullExpr || expr instanceof BetweenExpr || expr instanceof InExpr) {
            return "BOOLEAN";
        }
        if (expr instanceof UnaryExpr) {
            return "DOUBLE";
        }
        return "UNKNOWN";
    }
}
