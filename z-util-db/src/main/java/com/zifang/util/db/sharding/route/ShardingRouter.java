package com.zifang.util.db.sharding.route;

import com.zifang.util.db.sharding.ShardingException;
import com.zifang.util.db.sharding.algorithm.HintManager;
import com.zifang.util.db.sharding.algorithm.HintShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ShardingValue;
import com.zifang.util.db.sharding.config.ShardingStrategyConfiguration;
import com.zifang.util.db.sharding.rewrite.SqlRewriter;
import com.zifang.util.db.sharding.rule.ActualDataNode;
import com.zifang.util.db.sharding.rule.ShardingRule;
import com.zifang.util.db.sharding.rule.TableRule;
import com.zifang.util.db.sharding.sql.SqlLexer;
import com.zifang.util.db.sharding.sql.SqlStatement;
import com.zifang.util.db.sharding.sql.SqlToken;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 路由引擎：把逻辑表 + SQL 条件/参数/插入值映射成一到多个 {@link RouteUnit}
 * （数据源名 + 实际表名 + 改写后的 SQL + 该分片绑定参数）。
 */
public final class ShardingRouter {

    private final ShardingRule rule;

    public ShardingRouter(ShardingRule rule) {
        if (rule == null) {
            throw new IllegalArgumentException("分片规则不能为空");
        }
        this.rule = rule;
    }

    public ShardingRule getRule() {
        return rule;
    }

    /**
     * 路由入口。
     *
     * @param stmt           已解析 SQL
     * @param contextTable   主逻辑表名（可空：从 stmt 取）
     * @param additional     额外参数（INSERT/UPDATE 场景由调用方合并）
     */
    public List<RouteUnit> route(SqlStatement stmt, String contextTable, Map<String, List<Object>> additional) {
        List<RouteUnit> units = routeInternal(stmt, contextTable, additional);
        return applyLimitPushdown(stmt, units);
    }

    private List<RouteUnit> routeInternal(SqlStatement stmt, String contextTable,
                                          Map<String, List<Object>> additional) {
        String logicTable = contextTable != null ? contextTable : stmt.getPrimaryTable();
        if (logicTable == null) {
            return Collections.singletonList(new RouteUnit(null, null, stmt.getRawSql(),
                    Collections.<List<Object>>emptyList()));
        }
        if (rule.isBroadcastTable(logicTable)) {
            return routeBroadcast(stmt, logicTable, additional);
        }
        TableRule tableRule = rule.findTableRule(logicTable);
        if (tableRule != null) {
            return routeTable(stmt, tableRule, additional);
        }
        if (stmt.isSelect()) {
            // 未配置规则的逻辑表查询保持既有兜底行为（聚合查全库，否则取首个数据源）
            return routeBroadcast(stmt, logicTable, additional);
        }
        throw new ShardingException("逻辑表 " + logicTable + " 未配置分片规则，拒绝将写操作广播到所有数据源: "
                + stmt.getRawSql() + "；请显式配置表规则或将其加入 broadcastTables");
    }

    /**
     * 多分片 SELECT 分页下推：每个分片最多取 offset+limit 条，归并后再统一 OFFSET/LIMIT。
     * 单分片不改写，由数据库直接完成分页；无 OFFSET 时 LIMIT 本身即可安全下推，无需改写。
     */
    private List<RouteUnit> applyLimitPushdown(SqlStatement stmt, List<RouteUnit> units) {
        if (stmt == null || !stmt.isSelect() || units.size() <= 1 || !stmt.isHasLimit()
                || stmt.getLimit() == null || stmt.getLimit() < 0
                || stmt.getOffset() == null || stmt.getOffset() <= 0) {
            return units;
        }
        int offset = stmt.getOffset();
        int limit = stmt.getLimit();
        List<RouteUnit> pushed = new ArrayList<RouteUnit>(units.size());
        for (RouteUnit unit : units) {
            String rewritten = rewriteLimitForShard(unit.getSql(), offset, limit);
            if (rewritten.equals(unit.getSql())) {
                pushed.add(unit);
            } else {
                pushed.add(new RouteUnit(unit.getDataSourceName(), unit.getLogicTable(), unit.getActualTable(),
                        rewritten, unit.getParameters(), unit.getRowValues()));
            }
        }
        return pushed;
    }

    /**
     * 将 SQL 末尾的 LIMIT/OFFSET 子句改写为单分片可下推的 {@code LIMIT offset+limit}。
     */
    public static String rewriteLimitForShard(String sql, int offset, int limit) {
        if (sql == null || offset <= 0 || limit < 0) {
            return sql;
        }
        List<SqlToken> tokens = SqlLexer.tokenize(sql);
        int depth = 0;
        int limitIdx = -1;
        for (int i = 0; i < tokens.size(); i++) {
            SqlToken token = tokens.get(i);
            if (token.isPunct('(')) {
                depth++;
            } else if (token.isPunct(')')) {
                depth = Math.max(0, depth - 1);
            } else if (depth == 0 && token.is("LIMIT")) {
                limitIdx = i;
            }
        }
        if (limitIdx < 0 || limitIdx + 1 >= tokens.size()) {
            return sql;
        }
        int i = limitIdx + 1;
        i++; // 第一个数字/占位符
        if (i < tokens.size() && tokens.get(i).isPunct(',')) {
            i++;
            if (i < tokens.size()) {
                i++;
            }
        } else if (i < tokens.size() && tokens.get(i).is("OFFSET")) {
            i++;
            if (i < tokens.size()) {
                i++;
            }
        }
        int start = tokens.get(limitIdx).getStart();
        int end = tokens.get(i - 1).getEnd();
        long pushedLimit = (long) offset + (long) limit;
        return sql.substring(0, start) + "LIMIT " + pushedLimit + sql.substring(end);
    }

    // ------------------------------------------------------------------ 广播表/无规则表

    private List<RouteUnit> routeBroadcast(SqlStatement stmt, String logicTable,
                                           Map<String, List<Object>> additional) {
        List<RouteUnit> units = new ArrayList<RouteUnit>();
        if (stmt.isInsert() && !stmt.getInsertValues().isEmpty()) {
            // 广播表 INSERT：所有数据源都执行
            List<List<Object>> rows = expandInsertRows(stmt, additional);
            for (String ds : rule.getDataSourceNames()) {
                for (List<Object> row : rows) {
                    units.add(new RouteUnit(ds, logicTable, logicTable, stmt.getRawSql(),
                            Collections.<List<Object>>emptyList(), row));
                }
            }
            if (units.isEmpty()) {
                units.add(new RouteUnit(null, logicTable, stmt.getRawSql(), Collections.<List<Object>>emptyList()));
            }
            return units;
        }
        if (stmt.isSelect()) {
            if (stmt.hasAggregation()) {
                for (String ds : rule.getDataSourceNames()) {
                    units.add(new RouteUnit(ds, logicTable, logicTable, stmt.getRawSql(),
                            Collections.<List<Object>>emptyList()));
                }
            } else {
                String ds = rule.getDataSourceNames().isEmpty() ? null : rule.getDataSourceNames().get(0);
                units.add(new RouteUnit(ds, logicTable, logicTable, stmt.getRawSql(),
                        Collections.<List<Object>>emptyList()));
            }
            if (units.isEmpty()) {
                units.add(new RouteUnit(null, logicTable, logicTable, stmt.getRawSql(),
                        Collections.<List<Object>>emptyList()));
            }
            return units;
        }
        // 广播表写操作（UPDATE/DELETE/无 VALUES 的 INSERT）：所有数据源都执行
        for (String ds : rule.getDataSourceNames()) {
            units.add(new RouteUnit(ds, logicTable, logicTable, stmt.getRawSql(),
                    Collections.<List<Object>>emptyList()));
        }
        if (units.isEmpty()) {
            units.add(new RouteUnit(null, logicTable, logicTable, stmt.getRawSql(),
                    Collections.<List<Object>>emptyList()));
        }
        return units;
    }

    // ------------------------------------------------------------------ 分片表路由

    private List<RouteUnit> routeTable(SqlStatement stmt, TableRule tableRule,
                                       Map<String, List<Object>> additional) {
        List<ShardingValue> dbValues = resolveValues(tableRule, stmt, additional, false);
        List<ShardingValue> tableValues = resolveValues(tableRule, stmt, additional, true);
        // 若分片键出现在 INSERT 或 UPDATE SET 中，则按行级值路由
        if (stmt.isInsert() && !stmt.getInsertValues().isEmpty()) {
            return routeInsert(stmt, tableRule, additional);
        }
        List<String> dataSources = routeTargets(tableRule, tableRule.getDatabaseStrategy(), dbValues,
                tableRule.getDataSourceNames(), false);
        List<String> tables = routeTargets(tableRule, tableRule.getTableStrategy(), tableValues,
                tableRule.allActualTables().isEmpty() ? Collections.singletonList(tableRule.getLogicTable())
                        : new ArrayList<String>(tableRule.allActualTables()), true);
        // 若未指定库策略但有多个数据源，默认全部；若未指定表策略，则所有表
        List<RouteUnit> units = new ArrayList<RouteUnit>();
        for (String ds : dataSources) {
            List<String> dsTables = tableRule.getActualTables(ds);
            List<String> effectiveTables = tables;
            if (!tableRule.getTableStrategy().isNone()) {
                effectiveTables = new ArrayList<String>();
                for (String t : tables) {
                    if (dsTables.isEmpty() || dsTables.contains(t)) {
                        effectiveTables.add(t);
                    }
                }
            } else if (!dsTables.isEmpty()) {
                effectiveTables = dsTables;
            }
            if (effectiveTables.isEmpty()) {
                effectiveTables = Collections.singletonList(tableRule.getLogicTable());
            }
            for (String actualTable : effectiveTables) {
                String sql = rewriteSingle(stmt, tableRule.getLogicTable(), actualTable);
                units.add(new RouteUnit(ds, tableRule.getLogicTable(), actualTable, sql,
                        Collections.<List<Object>>emptyList(), null));
            }
        }
        // 无任何路由目标时，按主库/全表兜底（避免 SQL 丢失）
        if (units.isEmpty()) {
            String ds = tableRule.getDataSourceNames().isEmpty() ? null : tableRule.getDataSourceNames().get(0);
            String actualTable = tableRule.allActualTables().isEmpty()
                    ? tableRule.getLogicTable()
                    : tableRule.allActualTables().iterator().next();
            units.add(new RouteUnit(ds, tableRule.getLogicTable(), actualTable,
                    rewriteSingle(stmt, tableRule.getLogicTable(), actualTable),
                    Collections.<List<Object>>emptyList(), null));
        }
        return units;
    }

    private List<RouteUnit> routeInsert(SqlStatement stmt, TableRule tableRule,
                                        Map<String, List<Object>> additional) {
        List<List<Object>> rows = expandInsertRows(stmt, additional);
        List<RouteUnit> units = new ArrayList<RouteUnit>();
        int rowIndex = 0;
        for (List<Object> row : rows) {
            Map<String, List<Object>> rowValues = insertColumnsMap(stmt, row);
            List<ShardingValue> dbValues = valuesFromRowMap(tableRule, rowValues, false, stmt);
            List<ShardingValue> tableValues = valuesFromRowMap(tableRule, rowValues, true, stmt);
            List<String> dataSources = routeTargets(tableRule, tableRule.getDatabaseStrategy(), dbValues,
                    tableRule.getDataSourceNames(), false);
            String ds = dataSources.isEmpty()
                    ? (tableRule.getDataSourceNames().isEmpty() ? null : tableRule.getDataSourceNames().get(0))
                    : dataSources.get(0);
            List<String> dsTables = tableRule.getActualTables(ds);
            List<String> tableCandidates = dsTables.isEmpty()
                    ? new ArrayList<String>(tableRule.allActualTables())
                    : new ArrayList<String>(dsTables);
            if (tableCandidates.isEmpty()) {
                tableCandidates = Collections.singletonList(tableRule.getLogicTable());
            }
            List<String> tables = routeTargets(tableRule, tableRule.getTableStrategy(), tableValues,
                    tableCandidates, true);
            if (tables.isEmpty()) {
                tables = tableCandidates;
            }
            for (String actualTable : tables) {
                String sql = rewriteSingleInsert(stmt, tableRule.getLogicTable(), actualTable, rowIndex, row);
                units.add(new RouteUnit(ds, tableRule.getLogicTable(), actualTable, sql,
                        Collections.<List<Object>>emptyList(), row));
            }
            rowIndex++;
        }
        return units;
    }

    private Map<String, List<Object>> insertColumnsMap(SqlStatement stmt, List<Object> row) {
        Map<String, List<Object>> map = new LinkedHashMap<String, List<Object>>();
        List<String> cols = stmt.getInsertColumns();
        for (int i = 0; i < cols.size() && i < row.size(); i++) {
            List<Object> vals = map.get(cols.get(i));
            if (vals == null) {
                vals = new ArrayList<Object>();
                map.put(cols.get(i), vals);
            }
            vals.add(row.get(i));
        }
        return map;
    }

    /** 展开 INSERT 多行 + additional 覆盖（未绑定参数场景）。 */
    private List<List<Object>> expandInsertRows(SqlStatement stmt, Map<String, List<Object>> additional) {
        List<List<Object>> rows = new ArrayList<List<Object>>();
        for (List<Object> row : stmt.getInsertValues()) {
            List<Object> resolved = new ArrayList<Object>(row);
            for (int i = 0; i < resolved.size(); i++) {
                if (resolved.get(i) == SqlStatement.UNRESOLVED && additional != null) {
                    String col = i < stmt.getInsertColumns().size() ? stmt.getInsertColumns().get(i) : null;
                    if (col != null && additional.containsKey(col)) {
                        resolved.set(i, additional.get(col).get(0));
                    }
                }
            }
            rows.add(resolved);
        }
        return rows;
    }

    // ------------------------------------------------------------------ 分片值解析

    private List<ShardingValue> resolveValues(TableRule tableRule, SqlStatement stmt,
                                              Map<String, List<Object>> additional, boolean tableSide) {
        ShardingStrategyConfiguration strategy = tableSide
                ? tableRule.getTableStrategy() : tableRule.getDatabaseStrategy();
        if (strategy.isHint()) {
            List<Object> hints = tableSide
                    ? HintManager.getTableShardingValues(tableRule.getLogicTable())
                    : HintManager.getDatabaseShardingValues(tableRule.getLogicTable());
            if (!hints.isEmpty()) {
                return Collections.singletonList(ShardingValue.ofValues(HINT_COLUMN, hints));
            }
            return Collections.singletonList(ShardingValue.ofValues(HINT_COLUMN,
                    Collections.<Object>singletonList(ANY_HINT)));
        }
        if (strategy.isNone()) {
            return Collections.<ShardingValue>emptyList();
        }
        List<ShardingValue> values = new ArrayList<ShardingValue>();
        List<String> columns = strategy.getShardingColumns();
        if (strategy.getType() == ShardingStrategyConfiguration.Type.COMPLEX) {
            Map<String, List<Object>> columnValues = new LinkedHashMap<String, List<Object>>();
            for (String col : columns) {
                List<Object> vals = extractColumnValues(stmt, col, additional);
                if (vals != null && !vals.isEmpty()) {
                    columnValues.put(col, vals);
                }
            }
            values.add(columnValues.isEmpty()
                    ? ShardingValue.ofColumns(Collections.<String, List<Object>>emptyMap())
                    : ShardingValue.ofColumns(columnValues));
            return values;
        }
        for (String col : columns) {
            ShardingValue v = extractShardingValue(stmt, col, additional);
            if (v != null) {
                values.add(v);
            }
        }
        return values;
    }

    private List<ShardingValue> valuesFromRowMap(TableRule tableRule, Map<String, List<Object>> rowValues,
                                                 boolean tableSide, SqlStatement stmt) {
        ShardingStrategyConfiguration strategy = tableSide
                ? tableRule.getTableStrategy() : tableRule.getDatabaseStrategy();
        if (strategy.isHint()) {
            List<Object> hints = tableSide
                    ? HintManager.getTableShardingValues(tableRule.getLogicTable())
                    : HintManager.getDatabaseShardingValues(tableRule.getLogicTable());
            if (!hints.isEmpty()) {
                return Collections.singletonList(ShardingValue.ofValues(HINT_COLUMN, hints));
            }
            return Collections.singletonList(ShardingValue.ofValues(HINT_COLUMN,
                    Collections.<Object>singletonList(ANY_HINT)));
        }
        if (strategy.isNone()) {
            return Collections.<ShardingValue>emptyList();
        }
        List<String> columns = strategy.getShardingColumns();
        if (strategy.getType() == ShardingStrategyConfiguration.Type.COMPLEX) {
            Map<String, List<Object>> columnValues = new LinkedHashMap<String, List<Object>>();
            for (String col : columns) {
                List<Object> vals = caseInsensitiveGet(rowValues, col);
                if (vals != null && !vals.isEmpty()) {
                    columnValues.put(col, vals);
                }
            }
            return Collections.singletonList(columnValues.isEmpty()
                    ? ShardingValue.ofColumns(Collections.<String, List<Object>>emptyMap())
                    : ShardingValue.ofColumns(columnValues));
        }
        List<ShardingValue> values = new ArrayList<ShardingValue>();
        for (String col : columns) {
            List<Object> vals = caseInsensitiveGet(rowValues, col);
            if (vals != null && !vals.isEmpty() && !vals.contains(SqlStatement.UNRESOLVED)) {
                values.add(ShardingValue.ofValues(col, vals));
            }
        }
        return values;
    }

    private static List<Object> caseInsensitiveGet(Map<String, List<Object>> rowValues, String column) {
        if (rowValues == null || column == null) {
            return null;
        }
        List<Object> direct = rowValues.get(column);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, List<Object>> e : rowValues.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(column)) {
                return e.getValue();
            }
        }
        return null;
    }

    private static final String HINT_COLUMN = "#hint";
    private static final Object ANY_HINT = new Object() {
        @Override
        public String toString() {
            return "ANY";
        }
    };

    /** 从 WHERE 树提取某列的全部可确定取值（= / IN / BETWEEN 区间）。 */
    private ShardingValue extractShardingValue(SqlStatement stmt, String column,
                                               Map<String, List<Object>> additional) {
        List<Object> values = new ArrayList<Object>();
        List<ShardingValue> ranges = new ArrayList<ShardingValue>();
        collectColumnConditions(stmt.getWhere(), column, values, ranges, additional);
        if (!ranges.isEmpty()) {
            Object lower = null;
            Object upper = null;
            boolean lowerInc = false;
            boolean upperInc = false;
            for (ShardingValue r : ranges) {
                if (r.getLower() != null) {
                    if (lower == null || compareNumeric(r.getLower(), lower) > 0) {
                        lower = r.getLower();
                        lowerInc = r.isLowerInclusive();
                    }
                }
                if (r.getUpper() != null) {
                    if (upper == null || compareNumeric(r.getUpper(), upper) < 0) {
                        upper = r.getUpper();
                        upperInc = r.isUpperInclusive();
                    }
                }
            }
            return ShardingValue.ofRange(column, lower, lowerInc, upper, upperInc);
        }
        if (additional != null && additional.containsKey(column) && values.isEmpty()) {
            values.addAll(additional.get(column));
        }
        if (values.isEmpty()) {
            return null;
        }
        return ShardingValue.ofValues(column, values);
    }

    private static int compareNumeric(Object a, Object b) {
        try {
            return new java.math.BigDecimal(String.valueOf(a)).compareTo(new java.math.BigDecimal(String.valueOf(b)));
        } catch (NumberFormatException e) {
            return String.valueOf(a).compareTo(String.valueOf(b));
        }
    }

    private List<Object> extractColumnValues(SqlStatement stmt, String column,
                                             Map<String, List<Object>> additional) {
        List<Object> values = new ArrayList<Object>();
        List<ShardingValue> ranges = new ArrayList<ShardingValue>();
        collectColumnConditions(stmt.getWhere(), column, values, ranges, additional);
        if (values.isEmpty() && additional != null && additional.containsKey(column)) {
            values.addAll(additional.get(column));
        }
        return values;
    }

    private void collectColumnConditions(SqlStatement.Condition cond, String column, List<Object> values,
                                         List<ShardingValue> ranges, Map<String, List<Object>> additional) {
        if (cond == null) {
            return;
        }
        switch (cond.getKind()) {
            case VALUE:
                if (column.equalsIgnoreCase(cond.getColumn()) && !cond.getValues().isEmpty()) {
                    Object v = cond.getValues().get(0);
                    if (v != SqlStatement.UNRESOLVED && v != null) {
                        values.add(v);
                    }
                }
                break;
            case IN:
                if (column.equalsIgnoreCase(cond.getColumn())) {
                    for (Object v : cond.getValues()) {
                        if (v != SqlStatement.UNRESOLVED && v != null) {
                            values.add(v);
                        }
                    }
                }
                break;
            case RANGE:
                if (column.equalsIgnoreCase(cond.getColumn())) {
                    ranges.add(ShardingValue.ofRange(cond.getColumn(),
                            cond.getRangeLower() == SqlStatement.UNRESOLVED ? null : cond.getRangeLower(),
                            cond.isLowerInclusive(),
                            cond.getRangeUpper() == SqlStatement.UNRESOLVED ? null : cond.getRangeUpper(),
                            cond.isUpperInclusive()));
                }
                break;
            case LOGICAL:
                if ("OR".equals(cond.getLogical())) {
                    // OR 分支每个子条件都可能是命中值：仅当所有分支都严格限定在当前分片列的
                    // 等值/IN 上时才可做并集收窄；分支含其他列条件、OTHER 或区间时，
                    // 该 OR 允许任意分片列取值，不能跳过其他分片（退化为全分片路由）。
                    if (!isExactColumnConstraint(cond, column)) {
                        return;
                    }
                    List<Object> localValues = new ArrayList<Object>();
                    List<ShardingValue> localRanges = new ArrayList<ShardingValue>();
                    for (SqlStatement.Condition child : cond.getChildren()) {
                        collectColumnConditions(child, column, localValues, localRanges, additional);
                    }
                    if (!localValues.isEmpty() && localRanges.isEmpty()) {
                        values.addAll(localValues);
                    }
                } else {
                    for (SqlStatement.Condition child : cond.getChildren()) {
                        collectColumnConditions(child, column, values, ranges, additional);
                    }
                }
                break;
            default:
                break;
        }
    }

    /**
     * 判断条件树是否完全由当前分片列上的等值/IN 条件组成（可安全用于 OR 分支并集收窄）。
     * 其他列条件、区间、OTHER 等无法确定当前分片列取值范围的分支返回 false，按全分片保守路由。
     */
    private static boolean isExactColumnConstraint(SqlStatement.Condition cond, String column) {
        if (cond == null) {
            return false;
        }
        switch (cond.getKind()) {
            case VALUE:
            case IN:
                return cond.getColumn() != null && column != null
                        && column.equalsIgnoreCase(cond.getColumn());
            case LOGICAL:
                if (cond.getChildren().isEmpty()) {
                    return false;
                }
                for (SqlStatement.Condition child : cond.getChildren()) {
                    if (!isExactColumnConstraint(child, column)) {
                        return false;
                    }
                }
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ 目标选择

    private List<String> routeTargets(TableRule tableRule, ShardingStrategyConfiguration strategy,
                                      List<ShardingValue> values, List<String> candidates, boolean tableSide) {
        if (strategy.isNone()) {
            return new ArrayList<String>(candidates);
        }
        if (strategy.isHint()) {
            HintShardingAlgorithm hint = strategy.getHintAlgorithm();
            List<Object> hintValues = new ArrayList<Object>();
            if (!values.isEmpty()) {
                for (Object o : values.get(0).getValues()) {
                    if (o != ANY_HINT) {
                        hintValues.add(o);
                    }
                }
            }
            if (hintValues.isEmpty()) {
                return new ArrayList<String>(candidates);
            }
            Collection<String> hit = hint.doSharding(candidates, hintValues);
            return new ArrayList<String>(hit);
        }
        if (values.isEmpty()) {
            // 无分片条件：全路由
            return new ArrayList<String>(candidates);
        }
        ShardingAlgorithm algorithm = strategy.getStandardAlgorithm();
        Set<String> result = new LinkedHashSet<String>();
        for (ShardingValue value : values) {
            if (value.isRange() && value.getLower() == null && value.getUpper() == null) {
                result.addAll(candidates);
                continue;
            }
            Collection<String> hit;
            if (strategy.getType() == ShardingStrategyConfiguration.Type.COMPLEX) {
                hit = algorithm.doSharding(candidates, value);
            } else {
                hit = algorithm.doSharding(candidates, value.singleColumn(value.getColumn()));
            }
            if (hit != null) {
                result.addAll(hit);
            }
        }
        if (result.isEmpty()) {
            // 任一列未命中时保守广播，不丢数据
            result.addAll(candidates);
        }
        return new ArrayList<String>(result);
    }

    // ------------------------------------------------------------------ SQL 改写

    /** 单表 SQL 中逻辑表名 -> 实际表名的 token 级改写（不误伤字符串与别名）。 */
    public static String rewriteSingle(SqlStatement stmt, String logicTable, String actualTable) {
        return com.zifang.util.db.sharding.rewrite.SqlRewriter.rewriteTableName(
                stmt.getRawSql(), logicTable, actualTable);
    }

    /** INSERT 单行改写：把逻辑表改为实际表；多行 VALUES 拆成单行并仅保留对应行（保留尾随子句）。 */
    private String rewriteSingleInsert(SqlStatement stmt, String logicTable, String actualTable,
                                       int rowIndex, List<Object> row) {
        String sql = rewriteSingle(stmt, logicTable, actualTable);
        if (!stmt.isBatchInsert()) {
            return sql;
        }
        List<SqlToken> tokens = stmt.getTokens();
        String raw = stmt.getRawSql();
        List<int[]> spans = stmt.getInsertValueSpans();
        if (rowIndex < 0 || rowIndex >= spans.size()) {
            return sql;
        }
        int[] span = spans.get(rowIndex);
        int openIdx = span[0] - 1;
        if (openIdx < 0 || openIdx >= tokens.size() || !tokens.get(openIdx).isPunct('(')) {
            return sql;
        }
        int closeIdx = span[1];
        if (closeIdx < 0 || closeIdx >= tokens.size()) {
            return sql;
        }
        int valuesKeywordIdx = findValuesKeywordIndex(tokens, stmt.getValuesStartToken());
        if (valuesKeywordIdx < 0) {
            return sql;
        }
        int firstOpenIdx = spans.get(0)[0] - 1;
        if (firstOpenIdx < 0 || firstOpenIdx >= tokens.size()) {
            return sql;
        }
        // 只替换 VALUES 行段：前缀保留到首个 VALUES 行左括号（含 VALUES 关键字与表名改写），
        // 中间取当前行，尾随子句（ON DUPLICATE KEY UPDATE / RETURNING 等）原样保留。
        String head = SqlRewriter.rewriteTableName(
                raw.substring(0, tokens.get(firstOpenIdx).getStart()), logicTable, actualTable);
        String rowText = raw.substring(tokens.get(openIdx).getStart(), tokens.get(closeIdx).getEnd());
        int lastCloseIdx = spans.get(spans.size() - 1)[1];
        String tail = lastCloseIdx >= 0 && lastCloseIdx < tokens.size()
                ? raw.substring(tokens.get(lastCloseIdx).getEnd()) : "";
        return head + rowText + tail;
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

    /** 路由结果单元：一次物理执行需要的数据源、逻辑表、实际表、SQL 与绑定参数。 */
    public static final class RouteUnit {
        private final String dataSourceName;
        private final String logicTable;
        private final String actualTable;
        private final String sql;
        private final List<List<Object>> parameters;
        private final Object rowValues;

        public RouteUnit(String dataSourceName, String actualTable, String sql, List<List<Object>> parameters) {
            this(dataSourceName, null, actualTable, sql, parameters, null);
        }

        public RouteUnit(String dataSourceName, String logicTable, String actualTable, String sql,
                         List<List<Object>> parameters) {
            this(dataSourceName, logicTable, actualTable, sql, parameters, null);
        }

        public RouteUnit(String dataSourceName, String logicTable, String actualTable, String sql,
                         List<List<Object>> parameters, Object rowValues) {
            this.dataSourceName = dataSourceName;
            this.logicTable = logicTable;
            this.actualTable = actualTable;
            this.sql = sql;
            this.parameters = parameters == null ? Collections.<List<Object>>emptyList() : parameters;
            this.rowValues = rowValues;
        }

        public String getDataSourceName() {
            return dataSourceName;
        }

        public String getLogicTable() {
            return logicTable;
        }

        public String getActualTable() {
            return actualTable;
        }

        public String getSql() {
            return sql;
        }

        public List<List<Object>> getParameters() {
            return parameters;
        }

        public Object getRowValues() {
            return rowValues;
        }

        @Override
        public String toString() {
            return dataSourceName + "." + actualTable + " :: " + sql;
        }
    }

    /** 供测试/调用方查看某逻辑表的节点名。 */
    public List<ActualDataNode> nodesOf(String logicTable) {
        TableRule t = rule.findTableRule(logicTable);
        return t == null ? Collections.<ActualDataNode>emptyList() : t.getActualDataNodes();
    }
}
