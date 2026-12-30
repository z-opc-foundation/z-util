package com.zifang.util.db.sharding.route;

import com.zifang.util.db.sharding.algorithm.HintManager;
import com.zifang.util.db.sharding.algorithm.HintShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ShardingValue;
import com.zifang.util.db.sharding.config.ShardingStrategyConfiguration;
import com.zifang.util.db.sharding.rule.ActualDataNode;
import com.zifang.util.db.sharding.rule.ShardingRule;
import com.zifang.util.db.sharding.rule.TableRule;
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
        String logicTable = contextTable != null ? contextTable : stmt.getPrimaryTable();
        if (logicTable == null) {
            return Collections.singletonList(new RouteUnit(null, null, stmt.getRawSql(),
                    Collections.<List<Object>>emptyList()));
        }
        if (rule.isBroadcastTableOrNoRule(logicTable)) {
            return routeBroadcast(stmt, logicTable, additional);
        }
        TableRule tableRule = rule.findTableRule(logicTable);
        return routeTable(stmt, tableRule, additional);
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
                    // OR 分支每个子条件都可能是命中值：对等值条件做并集；含 OTHER 子条件则退化为无条件
                    List<Object> localValues = new ArrayList<Object>();
                    List<ShardingValue> localRanges = new ArrayList<ShardingValue>();
                    for (SqlStatement.Condition child : cond.getChildren()) {
                        if (child.getKind() == SqlStatement.ConditionKind.OTHER) {
                            return;
                        }
                        collectColumnConditions(child, column, localValues, localRanges, additional);
                    }
                    if (!localValues.isEmpty() && localRanges.isEmpty()) {
                        values.addAll(localValues);
                    }
                    // OR 含区间/混合：无法精确路由，忽略（走全量）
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

    /** INSERT 单行改写：把逻辑表改为实际表；多行 VALUES 拆成单行并仅保留对应行。 */
    private String rewriteSingleInsert(SqlStatement stmt, String logicTable, String actualTable,
                                       int rowIndex, List<Object> row) {
        String sql = rewriteSingle(stmt, logicTable, actualTable);
        if (!stmt.isBatchInsert()) {
            return sql;
        }
        List<SqlToken> tokens = stmt.getTokens();
        String raw = stmt.getRawSql();
        int[] span = stmt.getInsertValueSpans().get(rowIndex);
        int openIdx = span[0] - 1;
        if (openIdx < 0 || !tokens.get(openIdx).isPunct('(')) {
            return sql;
        }
        int closeIdx = span[1];
        int valuesPos = raw.toUpperCase().indexOf("VALUES");
        if (valuesPos < 0) {
            return sql;
        }
        String head = raw.substring(0, valuesPos + 6);
        head = replaceTableNameInText(head, logicTable, actualTable);
        return head + " " + raw.substring(tokens.get(openIdx).getStart(), tokens.get(closeIdx).getEnd());
    }

    private static String replaceTableNameInText(String text, String logicTable, String actualTable) {
        if (logicTable == null || actualTable == null || logicTable.equalsIgnoreCase(actualTable)) {
            return text;
        }
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(
                "(?i)(?<![A-Za-z0-9_$])" + java.util.regex.Pattern.quote(logicTable) + "(?![A-Za-z0-9_$])");
        return p.matcher(text).replaceFirst(java.util.regex.Matcher.quoteReplacement(actualTable));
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
