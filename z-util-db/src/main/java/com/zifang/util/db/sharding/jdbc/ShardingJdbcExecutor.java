package com.zifang.util.db.sharding.jdbc;

import com.zifang.util.db.sharding.ShardingException;
import com.zifang.util.db.sharding.config.KeyGenerateStrategyConfiguration;
import com.zifang.util.db.sharding.keygen.KeyGenerator;
import com.zifang.util.db.sharding.merge.QueryResult;
import com.zifang.util.db.sharding.merge.ResultMerger;
import com.zifang.util.db.sharding.rewrite.SqlRewriter;
import com.zifang.util.db.sharding.route.ShardingRouter;
import com.zifang.util.db.sharding.rule.ShardingRule;
import com.zifang.util.db.sharding.rule.TableRule;
import com.zifang.util.db.sharding.sql.SqlStatement;
import com.zifang.util.db.sharding.sql.SqlStatementParser;
import com.zifang.util.db.sharding.sql.SqlLexer;
import com.zifang.util.db.sharding.sql.SqlToken;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分片执行器：解析 → 路由 → 改写 → 下发到物理数据源 → 结果归并。
 * <p>
 * 与 JDBC 门面 {@link ShardingJdbcDataSource} 解耦，既可直接编程式调用，
 * 也可被 PreparedStatement 代理复用。
 */
public final class ShardingJdbcExecutor {

    private final ShardingRule rule;
    private final ShardingRouter router;
    private final Map<String, DataSource> dataSources;
    private final List<String> dataSourceOrder;

    public ShardingJdbcExecutor(ShardingRule rule, Map<String, DataSource> dataSources) {
        if (rule == null) {
            throw new IllegalArgumentException("分片规则不能为空");
        }
        if (dataSources == null || dataSources.isEmpty()) {
            throw new IllegalArgumentException("数据源映射不能为空");
        }
        this.rule = rule;
        this.router = new ShardingRouter(rule);
        this.dataSources = Collections.unmodifiableMap(new LinkedHashMap<String, DataSource>(dataSources));
        this.dataSourceOrder = new ArrayList<String>(dataSources.keySet());
    }

    public ShardingRule getRule() {
        return rule;
    }

    public ShardingRouter getRouter() {
        return router;
    }

    // ------------------------------------------------------------------ 查询

    public QueryResult executeQuery(String sql, ShardingBinder binder) throws SQLException {
        ShardingBinder b = binder == null ? new ShardingBinder() : binder;
        SqlStatement parsed = SqlStatementParser.parse(sql, b);
        SqlStatement routingStmt = parsed;
        String execSql = sql;
        if (parsed.isSelect() && parsed.hasAggregation()) {
            String rewritten = SqlRewriter.rewriteAvg(parsed);
            if (!rewritten.equals(sql)) {
                execSql = rewritten;
                routingStmt = SqlStatementParser.parse(rewritten, b);
            }
        }
        List<ShardingRouter.RouteUnit> units = router.route(routingStmt, null, null);
        List<QueryResult> shardResults = new ArrayList<QueryResult>();
        for (ShardingRouter.RouteUnit unit : units) {
            DataSource ds = resolveDataSource(unit.getDataSourceName());
            shardResults.add(executeOnDataSource(ds, unit.getSql(), b));
        }
        if (shardResults.isEmpty()) {
            return QueryResult.empty();
        }
        if (shardResults.size() == 1) {
            QueryResult only = shardResults.get(0);
            // 单分片数据库已完成 DISTINCT/ORDER BY/LIMIT，仅需处理 AVG 等聚合改写，避免二次分页
            return ResultMerger.merge(parsed, Collections.singletonList(only), false);
        }
        return ResultMerger.merge(parsed, shardResults);
    }

    // ------------------------------------------------------------------ 写入

    public int executeUpdate(String sql, ShardingBinder binder) throws SQLException {
        ShardingBinder b = binder == null ? new ShardingBinder() : binder;
        SqlStatement parsed = SqlStatementParser.parse(sql, b);
        if (!parsed.isInsert() && !parsed.isUpdate() && !parsed.isDelete()) {
            throw new ShardingException("不支持的分片写语句 [类型=" + parsed.getType()
                    + ", 表=" + parsed.getPrimaryTable() + "]: " + sql
                    + "；当前仅支持 INSERT/UPDATE/DELETE/REPLACE");
        }
        SqlStatement routingStmt = parsed;
        if (parsed.isInsert()) {
            String logicTable = parsed.getPrimaryTable();
            TableRule tableRule = logicTable == null ? null : rule.findTableRule(logicTable);
            if (tableRule != null && tableRule.getKeyGenerateStrategy() != null) {
                KeyGenerateStrategyConfiguration keyCfg = tableRule.getKeyGenerateStrategy();
                boolean hasKeyCol = false;
                for (String col : parsed.getInsertColumns()) {
                    if (col.equalsIgnoreCase(keyCfg.getColumn())) {
                        hasKeyCol = true;
                        break;
                    }
                }
                if (!hasKeyCol) {
                    KeyGenerator generator = keyCfg.getKeyGenerator();
                    Object key = generator.generateKey(logicTable, keyCfg.getColumn());
                    List<String> tableColumns = parsed.getInsertColumns().isEmpty()
                            ? resolveTableColumns(logicTable, tableRule) : null;
                    String injected = SqlRewriter.injectGeneratedKey(parsed, keyCfg.getColumn(), key, tableColumns);
                    routingStmt = SqlStatementParser.parse(injected, b);
                }
            }
        }
        List<ShardingRouter.RouteUnit> units = router.route(routingStmt, null, null);
        int affected = 0;
        for (ShardingRouter.RouteUnit unit : units) {
            DataSource ds = resolveDataSource(unit.getDataSourceName());
            affected += executeUpdateOnDataSource(ds, unit.getSql(), b);
        }
        return affected;
    }

    /** 通用执行：返回 true 表示有结果集。 */
    public Object execute(String sql, ShardingBinder binder) throws SQLException {
        SqlStatement parsed = SqlStatementParser.parse(sql, binder == null ? new ShardingBinder() : binder);
        if (parsed.isSelect()) {
            return executeQuery(sql, binder);
        }
        return executeUpdate(sql, binder);
    }

    // ------------------------------------------------------------------ 物理执行

    private DataSource resolveDataSource(String name) {
        if (name != null && !name.isEmpty()) {
            DataSource ds = dataSources.get(name);
            if (ds == null) {
                throw new ShardingException("未知数据源: " + name + "，可用数据源: " + dataSourceOrder);
            }
            return ds;
        }
        if (!dataSourceOrder.isEmpty()) {
            return dataSources.get(dataSourceOrder.get(0));
        }
        throw new ShardingException("未配置任何可用数据源");
    }

    /**
     * 通过物理数据源 JDBC 元数据获取实际表列名（按 ORDINAL_POSITION 排序）。
     * 优先使用 DatabaseMetaData.getColumns，失败时回退 SELECT * WHERE 1=0。
     */
    private List<String> resolveTableColumns(String logicTable, TableRule tableRule) {
        if (tableRule == null) {
            return null;
        }
        List<String> dataSourceNames = new ArrayList<String>(tableRule.getDataSourceNames());
        if (dataSourceNames.isEmpty()) {
            dataSourceNames.addAll(dataSourceOrder);
        }
        List<String> tableCandidates = new ArrayList<String>();
        for (String dsName : dataSourceNames) {
            for (String table : tableRule.getActualTables(dsName)) {
                if (!tableCandidates.contains(table)) {
                    tableCandidates.add(table);
                }
            }
        }
        if (logicTable != null && !tableCandidates.contains(logicTable)) {
            tableCandidates.add(logicTable);
        }
        for (String dsName : dataSourceNames) {
            DataSource ds = dataSources.get(dsName);
            if (ds == null) {
                continue;
            }
            try (Connection conn = ds.getConnection()) {
                for (String table : tableCandidates) {
                    List<String> columns = readColumns(conn, table);
                    if (!columns.isEmpty()) {
                        return columns;
                    }
                }
            } catch (SQLException ignored) {
                // 尝试下一个数据源；若全部失败由调用方抛出明确错误
            }
        }
        return null;
    }

    private List<String> readColumns(Connection conn, String tableName) {
        try {
            DatabaseMetaData meta = conn.getMetaData();
            java.util.TreeMap<Integer, String> ordered = new java.util.TreeMap<Integer, String>();
            try (ResultSet rs = meta.getColumns(null, null, tableName, null)) {
                collectColumns(rs, tableName, ordered);
            }
            if (ordered.isEmpty()) {
                // 某些数据库表名大小写敏感或模式匹配不匹配，做一次全量扫描并按表名过滤
                try (ResultSet rs = meta.getColumns(null, null, null, null)) {
                    collectColumns(rs, tableName, ordered);
                }
            }
            if (!ordered.isEmpty()) {
                return new ArrayList<String>(ordered.values());
            }
        } catch (SQLException ignored) {
            // fallback below
        }
        // 回退：直接查询空结果集拿 ResultSetMetaData 的列顺序（最可靠）
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM " + tableName + " WHERE 1=0")) {
            ResultSetMetaData md = rs.getMetaData();
            List<String> columns = new ArrayList<String>();
            for (int i = 1; i <= md.getColumnCount(); i++) {
                columns.add(md.getColumnName(i));
            }
            return columns;
        } catch (SQLException ignored) {
            return Collections.emptyList();
        }
    }

    private static void collectColumns(ResultSet rs, String tableName, java.util.TreeMap<Integer, String> ordered)
            throws SQLException {
        int ordinal = 0;
        while (rs.next()) {
            String actualTable = null;
            try {
                actualTable = rs.getString("TABLE_NAME");
            } catch (SQLException ignored) {
                // ignore
            }
            if (actualTable != null && !actualTable.equalsIgnoreCase(tableName)) {
                continue;
            }
            String column = rs.getString("COLUMN_NAME");
            if (column == null) {
                continue;
            }
            int pos;
            try {
                pos = rs.getInt("ORDINAL_POSITION");
            } catch (SQLException e) {
                pos = ordinal;
            }
            ordinal++;
            while (ordered.containsKey(pos)) {
                pos++;
            }
            ordered.put(pos, column);
        }
    }

    private QueryResult executeOnDataSource(DataSource ds, String sql, ShardingBinder binder) throws SQLException {
        PreparedSql prepared = prepareSql(sql, binder);
        try (Connection conn = ds.getConnection(); PreparedStatement ps = conn.prepareStatement(prepared.sql)) {
            bindValues(ps, prepared.values);
            try (ResultSet rs = ps.executeQuery()) {
                return QueryResult.from(rs);
            }
        }
    }

    private int executeUpdateOnDataSource(DataSource ds, String sql, ShardingBinder binder) throws SQLException {
        PreparedSql prepared = prepareSql(sql, binder);
        try (Connection conn = ds.getConnection(); PreparedStatement ps = conn.prepareStatement(prepared.sql)) {
            bindValues(ps, prepared.values);
            return ps.executeUpdate();
        }
    }

    private static final class PreparedSql {
        final String sql;
        final List<Object> values;

        PreparedSql(String sql, List<Object> values) {
            this.sql = sql;
            this.values = values;
        }
    }

    /**
     * 把 SQL 中的占位符统一转换为 JDBC 的 {@code ?} 并按出现顺序收集绑定值：
     * {@code ?} 按位置从 binder 取，{@code :name} 按名称从 binder 取（重复出现重复绑定）。
     */
    private static PreparedSql prepareSql(String sql, ShardingBinder binder) throws SQLException {
        if (sql == null) {
            throw new SQLException("SQL 不能为空");
        }
        List<SqlToken> tokens = SqlLexer.tokenize(sql);
        ShardingBinder b = binder == null ? new ShardingBinder() : binder;
        StringBuilder sb = new StringBuilder(sql.length());
        List<Object> values = new ArrayList<Object>();
        int last = 0;
        int positionalIndex = 0;
        for (SqlToken token : tokens) {
            if (token.getType() != SqlToken.Type.PARAM) {
                continue;
            }
            Object value;
            if ("?".equals(token.getText())) {
                if (!b.hasValueAt(positionalIndex)) {
                    throw new SQLException("缺少第 " + (positionalIndex + 1) + " 个位置参数");
                }
                value = b.valueAt(positionalIndex);
                positionalIndex++;
                values.add(value);
                continue;
            }
            String name = token.getText().substring(1);
            if (!b.hasValueOf(name)) {
                throw new SQLException("缺少命名参数: " + name);
            }
            value = b.valueOf(name);
            sb.append(sql, last, token.getStart()).append('?');
            last = token.getEnd();
            values.add(value);
        }
        sb.append(sql, last, sql.length());
        return new PreparedSql(sb.toString(), values);
    }

    private static void bindValues(PreparedStatement ps, List<Object> values) throws SQLException {
        for (int i = 0; i < values.size(); i++) {
            ps.setObject(i + 1, values.get(i));
        }
    }

    static void bindParameters(PreparedStatement ps, ShardingBinder binder) throws SQLException {
        if (binder == null) {
            return;
        }
        List<Object> values = binder.positionalValues();
        for (int i = 0; i < values.size(); i++) {
            ps.setObject(i + 1, values.get(i));
        }
    }

    public Map<String, DataSource> getDataSources() {
        return dataSources;
    }
}
