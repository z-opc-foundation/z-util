package com.zifang.util.expr.sql.engine;

import com.zifang.util.expr.sql.SqlException;
import com.zifang.util.expr.sql.engine.ast.ColumnRef;
import com.zifang.util.expr.sql.engine.ast.DeleteStmt;
import com.zifang.util.expr.sql.engine.ast.DmlStatement;
import com.zifang.util.expr.sql.engine.ast.Expression;
import com.zifang.util.expr.sql.engine.ast.InsertStmt;
import com.zifang.util.expr.sql.engine.ast.SelectStmt;
import com.zifang.util.expr.sql.engine.ast.UnionBranch;
import com.zifang.util.expr.sql.engine.ast.UpdateStmt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内存 SQL 引擎门面。
 * <p>
 * 提供虚拟表注册、索引管理和 SQL 查询的统一入口。
 *
 * <pre>
 * // 使用示例
 * VirtualTableEngine engine = new VirtualTableEngine();
 *
 * // 注册虚拟表
 * List&lt;Map&lt;String, Object&gt;&gt; data = ...;
 * engine.register("users", data);
 *
 * // 创建索引加速查询
 * engine.createIndex("users", "id");
 * engine.createIndex("users", "name");
 *
 * // SQL 查询（自动利用索引）
 * List&lt;Map&lt;String, Object&gt;&gt; result = engine.query("SELECT name, age FROM users WHERE id = 1");
 *
 * // 转 Bean
 * List&lt;UserDTO&gt; dtos = engine.queryAs("SELECT name, age FROM users WHERE age &gt; 18", UserDTO.class);
 *
 * // 多表 JOIN（自动利用索引加速）
 * engine.register("orders", orderData);
 * engine.createIndex("orders", "user_id");
 * List&lt;Map&lt;String, Object&gt;&gt; joined = engine.query(
 *     "SELECT u.name, o.product FROM users u INNER JOIN orders o ON u.id = o.user_id");
 * </pre>
 */
public class VirtualTableEngine {

    private final TableRegistry registry;
    private final SqlAstBuilder astBuilder;
    private final SqlEngine engine;

    public VirtualTableEngine() {
        this.registry = new TableRegistry();
        this.astBuilder = new SqlAstBuilder();
        this.engine = new SqlEngine(registry);
    }

    // ==================== 表管理 ====================

    /**
     * 注册虚拟表。
     *
     * @param name 表名
     * @param data 行数据（List of Map）
     */
    public void register(String name, List<Map<String, Object>> data) {
        registry.register(name, data);
    }

    /**
     * 注册由调用方独占的行数据（表直接接管，跳过逐行拷贝）。
     * 调用方必须保证注册后不再引用或修改这组行（含行内 Map）。
     */
    public void registerOwned(String name, List<Map<String, Object>> data) {
        registry.registerOwned(name, data);
    }

    /**
     * 注册 Table 对象。
     */
    public void register(String name, Table table) {
        registry.register(name, table.toMapList());
    }

    /**
     * 注销虚拟表。
     */
    public void unregister(String name) {
        registry.unregister(name);
    }

    /**
     * 获取所有已注册的表名。
     */
    public Set<String> getTableNames() {
        return registry.getTableNames();
    }

    /**
     * 检查表是否存在。
     */
    public boolean hasTable(String name) {
        return registry.contains(name);
    }

    /**
     * 清空所有表。
     */
    public void clear() {
        registry.clear();
    }

    // ==================== 索引管理 ====================

    /**
     * 为指定表的指定列创建索引。
     * <p>
     * 索引可加速以下场景：
     * <ul>
     *   <li>WHERE column = value（等值查询）</li>
     *   <li>JOIN ON a.column = b.column（等值连接）</li>
     * </ul>
     *
     * @param tableName  表名
     * @param columnName 列名
     */
    public void createIndex(String tableName, String columnName) {
        VirtualTable table = registry.getTable(tableName);
        table.createIndex(columnName);
    }

    /**
     * 为指定表的多个列批量创建索引。
     *
     * @param tableName  表名
     * @param columnNames 列名数组
     */
    public void createIndex(String tableName, String... columnNames) {
        VirtualTable table = registry.getTable(tableName);
        for (String col : columnNames) {
            table.createIndex(col);
        }
    }

    /**
     * 检查指定表的指定列是否有索引。
     */
    public boolean hasIndex(String tableName, String columnName) {
        VirtualTable table = registry.getTable(tableName);
        return table.hasIndex(columnName);
    }

    // ==================== SQL 查询 ====================

    /**
     * 执行 SQL 查询，返回 List&lt;Map&lt;String, Object&gt;&gt;。
     *
     * @param sql SQL 查询语句（仅支持 SELECT）
     * @return 结果行列表
     */
    public List<Map<String, Object>> query(String sql) {
        SelectStmt stmt = astBuilder.parse(sql);
        return engine.execute(stmt);
    }

    /**
     * 执行 DML 语句（INSERT / UPDATE / DELETE），返回受影响行数。
     * <p>
     * 语义说明：
     * <ul>
     *   <li>INSERT：支持单行/多行 VALUES，支持显式列清单（缺省列置 null）；无列清单时按表列顺序绑定</li>
     *   <li>UPDATE：SET 中所有右侧表达式都基于修改前的行求值（同 SQL 语义），WHERE 过滤目标行</li>
     *   <li>DELETE：WHERE 为空时删除全表行</li>
     *   <li>增删改后同步表列集合与已创建的列索引</li>
     * </ul>
     *
     * @param sql INSERT / UPDATE / DELETE 语句
     * @return 插入/更新/删除的行数
     * @throws SqlException 语句不是 DML、表不存在或表达式求值失败
     */
    public int executeUpdate(String sql) {
        DmlStatement stmt = astBuilder.parseDml(sql);
        if (stmt instanceof InsertStmt) {
            return executeInsert((InsertStmt) stmt);
        }
        if (stmt instanceof UpdateStmt) {
            return executeUpdateStmt((UpdateStmt) stmt);
        }
        if (stmt instanceof DeleteStmt) {
            return executeDelete((DeleteStmt) stmt);
        }
        throw new SqlException("不支持的 DML 语句类型: " + stmt.getClass().getSimpleName());
    }

    private int executeInsert(InsertStmt stmt) {
        VirtualTable table = registry.getTable(stmt.getTableName());
        List<String> targetColumns;
        if (!stmt.getColumns().isEmpty()) {
            targetColumns = stmt.getColumns();
        } else {
            targetColumns = table.getColumnNames();
            if (targetColumns.isEmpty()) {
                throw new SqlException("表 " + stmt.getTableName()
                        + " 没有列定义（空表），INSERT 需显式指定列清单");
            }
        }
        if (stmt.getValueRows().isEmpty()) {
            throw new SqlException("INSERT 缺少 VALUES 行");
        }

        List<Map<String, Object>> newRows = new ArrayList<>();
        for (List<Expression> valueRow : stmt.getValueRows()) {
            if (valueRow.size() != targetColumns.size()) {
                throw new SqlException("INSERT 值数量(" + valueRow.size() + ")与列数量("
                        + targetColumns.size() + ")不匹配");
            }
            Map<String, Object> row = new LinkedHashMap<>();
            // 显式列清单未覆盖的现有列按 SQL 语义置 null
            for (String existing : table.getColumnNames()) {
                row.put(existing, null);
            }
            for (int i = 0; i < targetColumns.size(); i++) {
                Object val = engine.evaluate(valueRow.get(i), Collections.emptyMap());
                row.put(targetColumns.get(i), val);
            }
            newRows.add(row);
        }
        table.addRows(newRows);
        return newRows.size();
    }

    private int executeUpdateStmt(UpdateStmt stmt) {
        VirtualTable table = registry.getTable(stmt.getTableName());
        if (stmt.getAssignments().isEmpty()) {
            throw new SqlException("UPDATE 缺少 SET 赋值项");
        }
        List<Map<String, Object>> rows = table.getRows();
        Map<Integer, Map<String, Object>> updates = new LinkedHashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            if (stmt.getWhereClause() == null || engine.evaluateBool(stmt.getWhereClause(), row)) {
                Map<String, Object> values = new LinkedHashMap<>();
                // RHS 全部基于修改前的行求值，避免 SET a = b, b = a 受前一项影响
                for (UpdateStmt.Assignment assignment : stmt.getAssignments()) {
                    values.put(assignment.getColumn(), engine.evaluate(assignment.getValue(), row));
                }
                updates.put(i, values);
            }
        }
        return table.applyUpdates(updates);
    }

    private int executeDelete(DeleteStmt stmt) {
        VirtualTable table = registry.getTable(stmt.getTableName());
        List<Map<String, Object>> rows = table.getRows();
        List<Integer> toRemove = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            if (stmt.getWhereClause() == null || engine.evaluateBool(stmt.getWhereClause(), rows.get(i))) {
                toRemove.add(i);
            }
        }
        return table.removeRows(toRemove);
    }

    /**
     * 执行 SQL 查询并转换为 Bean 列表。
     *
     * @param sql       SQL 查询语句
     * @param beanClass 目标 Bean 类
     * @param <T>       Bean 类型
     * @return Bean 列表
     */
    public <T> List<T> queryAs(String sql, Class<T> beanClass) {
        List<Map<String, Object>> rows = query(sql);
        return BeanConverter.toBeans(rows, beanClass);
    }

    /**
     * 执行 SQL 查询，返回 Table 对象。
     */
    public Table queryTable(String sql) {
        List<Map<String, Object>> result = query(sql);
        return Table.fromMaps("result", result);
    }

    /**
     * 获取指定表的 Table 包装对象。
     */
    public Table getTable(String name) {
        VirtualTable vt = registry.getTable(name);
        return Table.fromVirtualTable(vt, name);
    }

    /**
     * 获取底层 TableRegistry（高级用法）。
     */
    public TableRegistry getRegistry() {
        return registry;
    }

    // ==================== 多段 SQL 管线 ====================

    /**
     * 单段声明：{@code as} 为阶段产出在本引擎里注册的表名（后续阶段可引用），{@code sql} 为该段 SELECT。
     * 顺序执行；最后一段的 SQL 结果作为返回值，前面每段的结果都已注册为同名内存表。
     * <p>
     * 替代 FT 侧在 LcPipeline / LcDatasetEngine / LcScriptEngine 重复实现的「
     * 多段 SQL + 中间表注册」语义。
     */
    public static final class Stage {
        private final String as;
        private final String sql;

        public Stage(String as, String sql) {
            this.as = as;
            this.sql = sql;
        }

        public String as() {
            return as;
        }

        public String sql() {
            return sql;
        }
    }

    /**
     * 执行多段 SQL 管线。
     *
     * @param stages 多段声明，每段 {@code {"as":"t1","sql":"..."}}; 最后一段执行结果即为返回值，
     *               前面的段按顺序执行并把结果以 {@code as} 名为表名注册到本引擎
     * @return 最后一段 SQL 的查询结果
     */
    public List<Map<String, Object>> pipeline(List<Stage> stages) {
        if (stages == null || stages.isEmpty()) {
            throw new SqlException("pipeline 至少要有一段声明");
        }
        List<Map<String, Object>> result = null;
        for (int i = 0; i < stages.size(); i++) {
            Stage stage = stages.get(i);
            if (stage == null || stage.sql() == null) {
                throw new SqlException("第 " + i + " 段缺少 sql");
            }
            result = query(stage.sql());
            if (stage.as() != null) {
                registry.register(stage.as(), result);
            }
        }
        // 循环里最后一次 query 的结果就是最后一段的产出，不再重跑：
        // NOW_MS 这类非确定性函数两次执行会漂移，白白多付一次执行成本
        return result;
    }

    /**
     * 取一行作为临时表（手工喂数据），再跑后续管线时该表仍可见。
     */
    public void stage(String as, List<Map<String, Object>> rows) {
        registry.register(as, rows);
    }

    /**
     * 取一段 SQL 跑出结果并以 {@code as} 为表名注册；便于「先 stage = 把派生表建好」再写后续 SQL 引用。
     */
    public void stage(String as, String sql) {
        registry.register(as, query(sql));
    }

    // ==================== Schema 推断（dry-run） ====================

    /**
     * 轻量级 schema 推断：解析 SELECT，输出每列的名称与推断类型，<b>不实际执行</b>。
     * 适合前端「数据集输出列」面板：不用跑一遍管线就能列清单。
     * <p>
     * 类型推断规则：
     * <ul>
     *   <li>列名直接照搬底层表（{@code String} 兜底，VirtualTable 列元数据里登记的类型优先）</li>
     *   <li>字面量 → 字面量自身的类型</li>
     *   <li>{@code CAST(... AS T)} → T</li>
     *   <li>聚合函数 → COUNT: {@code LONG}, SUM/AVG: {@code DECIMAL}, MAX/MIN: 同列</li>
     *   <li>算术表达式 → {@code DOUBLE}，比较/逻辑 → {@code BOOLEAN}</li>
     *   <li>其它函数沿用 {@link SqlFunctionRegistry} 元数据；都没有就 {@code UNKNOWN}</li>
     * </ul>
     */
    public List<ColumnDef> explain(String sql) {
        return explainStmt(astBuilder.parse(sql));
    }

    private List<ColumnDef> explainStmt(SelectStmt stmt) {
        // UNION：schema 按首分支输出，各分支列数须一致（不一致直接报错，不静默只看首分支）
        for (UnionBranch branch : stmt.getUnions()) {
            if (branch.getSelect().getSelectItems().size() != stmt.getSelectItems().size()) {
                throw new SqlException("UNION 两侧列数不一致: 首分支 " + stmt.getSelectItems().size()
                        + " 列，后续分支 " + branch.getSelect().getSelectItems().size() + " 列");
            }
        }
        List<ColumnDef> out = new ArrayList<>();
        VirtualTable main = stmt.getTableName() != null && registry.contains(stmt.getTableName())
                ? registry.getTable(stmt.getTableName()) : null;
        List<Expression> items = stmt.getSelectItems();
        if (items.size() == 1 && items.get(0) instanceof ColumnRef
                && "*".equals(((ColumnRef) items.get(0)).getColumn())) {
            // SELECT * 展开成表的列清单；派生表递归解释
            if (main != null) {
                for (String col : main.getColumnNames()) {
                    out.add(new ColumnDef(col, engine.explainType(new ColumnRef(col), main)));
                }
                return out;
            }
            if (stmt.getFromSubquery() != null) {
                return explainStmt(stmt.getFromSubquery());
            }
        }
        for (Expression item : items) {
            String name = engine.explainName(item);
            String type = engine.explainType(item, main);
            out.add(new ColumnDef(name, type));
        }
        return out;
    }

    /**
     * 单列 schema：{@code name} 为输出列名（含 AS 别名），{@code type} 为推断类型。
     */
    public static final class ColumnDef {
        private final String name;
        private final String type;

        public ColumnDef(String name, String type) {
            this.name = name;
            this.type = type;
        }

        public String name() {
            return name;
        }

        public String type() {
            return type;
        }

        @Override
        public String toString() {
            return name + " " + type;
        }
    }
}
