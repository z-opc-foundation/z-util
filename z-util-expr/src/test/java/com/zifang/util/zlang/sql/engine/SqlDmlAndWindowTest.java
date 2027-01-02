package com.zifang.util.zlang.sql.engine;

import com.zifang.util.zlang.sql.SqlException;
import com.zifang.util.zlang.sql.engine.ast.AliasedExpr;
import com.zifang.util.zlang.sql.engine.ast.DeleteStmt;
import com.zifang.util.zlang.sql.engine.ast.InsertStmt;
import com.zifang.util.zlang.sql.engine.ast.SelectStmt;
import com.zifang.util.zlang.sql.engine.ast.UpdateStmt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 隐式别名、聚合窗口函数与虚拟表 DML（INSERT / UPDATE / DELETE）测试。
 */
public class SqlDmlAndWindowTest {

    private VirtualTableEngine engine;
    private SqlAstBuilder builder;

    @BeforeEach
    public void setUp() {
        engine = new VirtualTableEngine();
        builder = new SqlAstBuilder();

        List<Map<String, Object>> sales = new ArrayList<>();
        sales.add(row("id", 1, "dept", "A", "name", "alice", "amount", 10));
        sales.add(row("id", 2, "dept", "A", "name", "bob", "amount", 20));
        sales.add(row("id", 3, "dept", "A", "name", "carol", "amount", 20));
        sales.add(row("id", 4, "dept", "B", "name", "dave", "amount", 5));
        sales.add(row("id", 5, "dept", "B", "name", "eve", "amount", 15));
        engine.register("sales", sales);

        List<Map<String, Object>> users = new ArrayList<>();
        users.add(row("id", 1, "name", "Alice", "age", 30, "dept", "eng"));
        users.add(row("id", 2, "name", "Bob", "age", 25, "dept", "sales"));
        users.add(row("id", 3, "name", "Charlie", "age", 35, "dept", "eng"));
        engine.register("users", users);
    }

    // ==================== 隐式别名 ====================

    @Test
    public void implicitAliasInSelectItem() {
        SelectStmt stmt = builder.parse("SELECT name username, age + 1 next_age FROM users");
        assertEquals(2, stmt.getSelectItems().size());
        assertTrue(stmt.getSelectItems().get(0) instanceof AliasedExpr);
        assertEquals("username", ((AliasedExpr) stmt.getSelectItems().get(0)).getAlias());
        assertEquals("next_age", ((AliasedExpr) stmt.getSelectItems().get(1)).getAlias());

        List<Map<String, Object>> result = engine.query("SELECT name username, age + 1 next_age FROM users WHERE id = 1");
        assertEquals(1, result.size());
        assertEquals("Alice", result.get(0).get("username"));
        assertEquals(31.0, result.get(0).get("next_age"));
    }

    @Test
    public void implicitAliasForFunctionAndCaseStillParsesClauses() {
        List<Map<String, Object>> result = engine.query(
                "SELECT COUNT(*) cnt, SUM(age) total FROM users WHERE age > 0");
        assertEquals(1, result.size());
        assertEquals(3L, ((Number) result.get(0).get("cnt")).longValue());
        assertEquals(90.0, ((Number) result.get(0).get("total")).doubleValue());
    }

    // ==================== 聚合窗口函数 ====================

    @Test
    public void windowAggregatesWithoutOrderAggregateWholePartition() {
        List<Map<String, Object>> r = engine.query(
                "SELECT name, SUM(amount) OVER (PARTITION BY dept) AS dept_sum, "
                        + "COUNT(*) OVER (PARTITION BY dept) AS dept_cnt, "
                        + "AVG(amount) OVER (PARTITION BY dept) AS dept_avg, "
                        + "MAX(amount) OVER (PARTITION BY dept) AS dept_max, "
                        + "MIN(amount) OVER (PARTITION BY dept) AS dept_min "
                        + "FROM sales ORDER BY id");
        assertEquals(5, r.size());
        // dept A: 10,20,20 -> sum 50 count 3 avg 16.6666666667 max 20 min 10
        assertEquals(50.0, ((Number) r.get(0).get("dept_sum")).doubleValue());
        assertEquals(3L, ((Number) r.get(0).get("dept_cnt")).longValue());
        assertEquals(16.6666666667, ((Number) r.get(0).get("dept_avg")).doubleValue(), 1e-9);
        assertEquals(20, ((Number) r.get(0).get("dept_max")).intValue());
        assertEquals(10, ((Number) r.get(0).get("dept_min")).intValue());
        // dept B: 5,15
        assertEquals(20.0, ((Number) r.get(3).get("dept_sum")).doubleValue());
        assertEquals(2L, ((Number) r.get(3).get("dept_cnt")).longValue());
        assertEquals(15, ((Number) r.get(4).get("dept_max")).intValue());
        assertEquals(5, ((Number) r.get(4).get("dept_min")).intValue());
    }

    @Test
    public void windowAggregatesWithOrderAreCumulativeAndPeersShareValue() {
        List<Map<String, Object>> r = engine.query(
                "SELECT id, SUM(amount) OVER (PARTITION BY dept ORDER BY amount) AS running, "
                        + "COUNT(*) OVER (PARTITION BY dept ORDER BY amount) AS running_cnt "
                        + "FROM sales ORDER BY id");
        // dept A 按 amount 排序：id1(10), id2(20), id3(20)；id2/id3 是 peers
        // id1: sum 10 cnt 1；id2/id3: sum 10+20+20=50 cnt 3
        assertEquals(10.0, ((Number) r.get(0).get("running")).doubleValue());
        assertEquals(1L, ((Number) r.get(0).get("running_cnt")).longValue());
        assertEquals(50.0, ((Number) r.get(1).get("running")).doubleValue());
        assertEquals(3L, ((Number) r.get(1).get("running_cnt")).longValue());
        assertEquals(50.0, ((Number) r.get(2).get("running")).doubleValue());
        assertEquals(3L, ((Number) r.get(2).get("running_cnt")).longValue());
        // dept B: id4(5) -> 5；id5(15) -> 20
        assertEquals(5.0, ((Number) r.get(3).get("running")).doubleValue());
        assertEquals(20.0, ((Number) r.get(4).get("running")).doubleValue());
        assertEquals(2L, ((Number) r.get(4).get("running_cnt")).longValue());
    }

    @Test
    public void nestedWindowExpressionIsEvaluated() {
        List<Map<String, Object>> r = engine.query(
                "SELECT name, SUM(amount) OVER (PARTITION BY dept) * 100 / COUNT(*) OVER (PARTITION BY dept) AS pct "
                        + "FROM sales ORDER BY id");
        assertEquals(5, r.size());
        // alice 属于 dept A：50 * 100 / 3 = 1666.666...
        assertEquals("alice", r.get(0).get("name"));
        assertEquals(1666.6666666667, ((Number) r.get(0).get("pct")).doubleValue(), 1e-6);
        // dave 属于 dept B：20 * 100 / 2 = 1000
        assertEquals(1000.0, ((Number) r.get(3).get("pct")).doubleValue(), 1e-9);
    }

    @Test
    public void windowInWhereIsRejected() {
        SqlException ex = assertThrows(SqlException.class, () ->
                engine.query("SELECT name FROM sales WHERE ROW_NUMBER() OVER (ORDER BY id) = 1"));
        assertTrue(ex.getMessage().contains("仅支持在 SELECT 列表中使用"), ex.getMessage());
    }

    @Test
    public void unsupportedWindowFunctionReportsSupportedSet() {
        SqlException ex = assertThrows(SqlException.class, () ->
                engine.query("SELECT STDDEV(amount) OVER (PARTITION BY dept) AS s FROM sales"));
        assertTrue(ex.getMessage().contains("不支持的窗口函数"), ex.getMessage());
        assertTrue(ex.getMessage().contains("SUM"), ex.getMessage());
    }

    // ==================== DML 解析 ====================

    @Test
    public void parseDmlStatements() {
        InsertStmt ins = builder.parseInsert(
                "INSERT INTO users (id, name, age, dept) VALUES (4, 'Dan', 40, 'hr'), (5, 'Eli', 22, 'eng');");
        assertEquals("users", ins.getTableName());
        assertEquals(Arrays.asList("id", "name", "age", "dept"), ins.getColumns());
        assertEquals(2, ins.getValueRows().size());

        UpdateStmt upd = builder.parseUpdate("UPDATE users SET age = age + 1, dept = 'ops' WHERE id = 1");
        assertEquals("users", upd.getTableName());
        assertEquals(2, upd.getAssignments().size());
        assertEquals("age", upd.getAssignments().get(0).getColumn());
        assertNotNull(upd.getWhereClause());

        DeleteStmt del = builder.parseDelete("DELETE FROM users WHERE age < 18");
        assertEquals("users", del.getTableName());
        assertNotNull(del.getWhereClause());
    }

    // ==================== INSERT ====================

    @Test
    public void insertWithColumnsAndMultipleRows() {
        int affected = engine.executeUpdate(
                "INSERT INTO users (id, name, age, dept) VALUES (4, 'Dan', 40, 'hr'), (5, 'Eli', 22, 'eng')");
        assertEquals(2, affected);
        assertEquals(5, engine.query("SELECT * FROM users").size());
        Map<String, Object> dan = engine.query("SELECT name, age, dept FROM users WHERE id = 4").get(0);
        assertEquals("Dan", dan.get("name"));
        assertEquals(40, ((Number) dan.get("age")).intValue());
        assertEquals("hr", dan.get("dept"));
    }

    @Test
    public void insertWithoutColumnsBindsByTableColumnOrder() {
        int affected = engine.executeUpdate("INSERT INTO users VALUES (4, 'Dan', 40, 'hr')");
        assertEquals(1, affected);
        Map<String, Object> row = engine.query("SELECT id, name, age, dept FROM users WHERE name = 'Dan'").get(0);
        assertEquals(4, ((Number) row.get("id")).intValue());
        assertEquals(40, ((Number) row.get("age")).intValue());
        assertEquals("hr", row.get("dept"));
    }

    @Test
    public void insertSubsetColumnsFillsMissingWithNull() {
        engine.executeUpdate("INSERT INTO users (id, name) VALUES (4, 'Dan')");
        Map<String, Object> row = engine.query("SELECT id, name, age, dept FROM users WHERE id = 4").get(0);
        assertEquals("Dan", row.get("name"));
        assertTrue(row.containsKey("age"));
        assertNull(row.get("age"));
        assertNull(row.get("dept"));
    }

    @Test
    public void insertIntoEmptyTableWithExplicitColumns() {
        engine.register("empty", new ArrayList<>());
        engine.executeUpdate("INSERT INTO empty (k, v) VALUES ('a', 1)");
        assertEquals(1, engine.query("SELECT k, v FROM empty").size());
        assertEquals("a", engine.query("SELECT k FROM empty").get(0).get("k"));
    }

    @Test
    public void insertIntoEmptyTableWithoutColumnsFailsLoud() {
        engine.register("empty", new ArrayList<>());
        SqlException ex = assertThrows(SqlException.class, () ->
                engine.executeUpdate("INSERT INTO empty VALUES (1, 2)"));
        assertTrue(ex.getMessage().contains("显式指定列"), ex.getMessage());
    }

    @Test
    public void insertCountMismatchFailsLoud() {
        SqlException ex = assertThrows(SqlException.class, () ->
                engine.executeUpdate("INSERT INTO users (id, name) VALUES (4, 'Dan', 'extra')"));
        assertTrue(ex.getMessage().contains("不匹配"), ex.getMessage());
    }

    // ==================== UPDATE ====================

    @Test
    public void updateWithWhereAndExpression() {
        int affected = engine.executeUpdate("UPDATE users SET age = age + 1, dept = 'ops' WHERE id = 1");
        assertEquals(1, affected);
        Map<String, Object> row = engine.query("SELECT age, dept FROM users WHERE id = 1").get(0);
        assertEquals(31.0, ((Number) row.get("age")).doubleValue());
        assertEquals("ops", row.get("dept"));
        // 未命中行不变
        assertEquals("sales", engine.query("SELECT dept FROM users WHERE id = 2").get(0).get("dept"));
    }

    @Test
    public void updateAllRowsWithoutWhereAndSwapUsesOldRowValues() {
        engine.register("pair", Arrays.asList(row("a", 1, "b", 2)));
        int affected = engine.executeUpdate("UPDATE pair SET a = b, b = a");
        assertEquals(1, affected);
        Map<String, Object> row = engine.query("SELECT a, b FROM pair").get(0);
        assertEquals(2, ((Number) row.get("a")).intValue());
        assertEquals(1, ((Number) row.get("b")).intValue());
    }

    // ==================== DELETE ====================

    @Test
    public void deleteWithWhereAndWithout() {
        assertEquals(1, engine.executeUpdate("DELETE FROM users WHERE id = 2"));
        assertEquals(2, engine.query("SELECT * FROM users").size());
        assertTrue(engine.query("SELECT * FROM users WHERE id = 2").isEmpty());

        assertEquals(2, engine.executeUpdate("DELETE FROM users"));
        assertEquals(0, engine.query("SELECT * FROM users").size());
    }

    // ==================== 索引同步 ====================

    @Test
    public void dmlMaintainsIndexes() {
        engine.createIndex("users", "id");
        engine.createIndex("users", "dept");

        // INSERT 新行并可通过索引查到
        engine.executeUpdate("INSERT INTO users (id, name, age, dept) VALUES (4, 'Dan', 40, 'hr')");
        List<Map<String, Object>> inserted = engine.query("SELECT name FROM users WHERE id = 4");
        assertEquals(1, inserted.size());
        assertEquals("Dan", inserted.get(0).get("name"));

        // UPDATE 索引列后旧索引不再命中、新索引命中
        engine.executeUpdate("UPDATE users SET id = 40 WHERE id = 4");
        assertTrue(engine.query("SELECT name FROM users WHERE id = 4").isEmpty());
        assertEquals("Dan", engine.query("SELECT name FROM users WHERE id = 40").get(0).get("name"));
        assertEquals(1, engine.query("SELECT name FROM users WHERE dept = 'hr'").size());

        // DELETE 后索引不再命中
        engine.executeUpdate("DELETE FROM users WHERE id = 40");
        assertTrue(engine.query("SELECT name FROM users WHERE id = 40").isEmpty());
        assertTrue(engine.query("SELECT name FROM users WHERE dept = 'hr'").isEmpty());
    }

    @Test
    public void dmlDoesNotMutateCallerBackedRows() {
        List<Map<String, Object>> data = new ArrayList<>();
        data.add(row("id", 1, "name", "Alice"));
        engine.register("t", data);
        engine.executeUpdate("UPDATE t SET name = 'Changed' WHERE id = 1");
        engine.executeUpdate("INSERT INTO t (id, name) VALUES (2, 'Bob')");
        assertEquals("Alice", data.get(0).get("name"));
        assertEquals(1, data.size());
    }

    // ==================== 入口错误 ====================

    @Test
    public void executeUpdateRejectsSelectAndQueryRejectsDml() {
        SqlException selectEx = assertThrows(SqlException.class, () ->
                engine.executeUpdate("SELECT * FROM users"));
        assertTrue(selectEx.getMessage().contains("INSERT / UPDATE / DELETE"), selectEx.getMessage());

        assertThrows(SqlException.class, () -> engine.query("INSERT INTO users (id) VALUES (1)"));

        SqlException missingTable = assertThrows(SqlException.class, () ->
                engine.executeUpdate("DELETE FROM nope WHERE id = 1"));
        assertTrue(missingTable.getMessage().contains("表不存在"), missingTable.getMessage());
    }

    @Test
    public void selectSemicolonSupported() {
        List<Map<String, Object>> r = engine.query("SELECT COUNT(*) AS c FROM users;");
        assertEquals(1, r.size());
        assertEquals(3L, ((Number) r.get(0).get("c")).longValue());
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i].toString(), kv[i + 1]);
        }
        return m;
    }
}
