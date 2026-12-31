package com.zifang.util.expr.sql.engine;

import com.zifang.util.expr.sql.SqlException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 全面审计缺陷回归（z-util-expr-sql）：
 * P0-1 UNION / UNION ALL 与尾部多余 token 拒绝 /
 * P0-2 GROUP BY 后按未起别名的聚合表达式 ORDER BY /
 * P1-4 HAVING 中的聚合调用不泄漏进输出行 /
 * P2-8 registerOwned 独占行注册契约。
 */
public class AuditFixTest {

    private VirtualTableEngine engine;

    @BeforeEach
    public void setUp() {
        engine = new VirtualTableEngine();
        List<Map<String, Object>> t = new ArrayList<>();
        t.add(row("a", 1, "v", 10));
        t.add(row("a", 1, "v", 20));
        t.add(row("a", 2, "v", 40));
        t.add(row("a", 2, "v", 60));
        t.add(row("a", 3, "v", 5));
        engine.register("t", t);
    }

    // ==================== P0-1 UNION ====================

    @Test
    public void unionCombinesBothBranchesAndDeduplicates() {
        List<Map<String, Object>> result = engine.query(
                "SELECT a FROM t WHERE a = 1 UNION SELECT a FROM t WHERE a = 2");
        assertEquals(2, result.size());
        assertEquals(1, ((Number) result.get(0).get("a")).intValue());
        assertEquals(2, ((Number) result.get(1).get("a")).intValue());
    }

    @Test
    public void unionAllKeepsDuplicates() {
        List<Map<String, Object>> result = engine.query(
                "SELECT a FROM t WHERE a = 1 UNION ALL SELECT a FROM t WHERE a = 1");
        assertEquals(4, result.size());
    }

    @Test
    public void unionDeduplicatesAcrossBranches() {
        List<Map<String, Object>> result = engine.query(
                "SELECT a FROM t WHERE a = 1 UNION SELECT a FROM t WHERE a = 2");
        assertEquals(2, result.size());
    }

    @Test
    public void unionOuterOrderByAndLimitApplyToCombinedRows() {
        List<Map<String, Object>> result = engine.query(
                "SELECT a FROM t WHERE a = 1 UNION SELECT a FROM t WHERE a = 3 ORDER BY a DESC LIMIT 1");
        assertEquals(1, result.size());
        assertEquals(3, ((Number) result.get(0).get("a")).intValue());
    }

    @Test
    public void unionAlignsColumnsByPositionUsingFirstBranchNames() {
        List<Map<String, Object>> result = engine.query(
                "SELECT a AS x FROM t WHERE a = 3 UNION ALL SELECT v AS y FROM t WHERE v = 10");
        assertEquals(2, result.size());
        assertTrue(result.get(0).containsKey("x"));
        assertTrue(result.get(1).containsKey("x"));
        assertEquals(3, ((Number) result.get(0).get("x")).intValue());
        assertEquals(10, ((Number) result.get(1).get("x")).intValue());
    }

    @Test
    public void unionWithMismatchedColumnCountFailsLoud() {
        SqlException e = assertThrows(SqlException.class,
                () -> engine.query("SELECT a, v FROM t UNION SELECT a FROM t"));
        assertTrue(e.getMessage().contains("列数不一致"), e.getMessage());
    }

    @Test
    public void trailingInvalidTokensRejected() {
        // 注意 FROM t garbage 里的 garbage 是合法表别名；真正多余的是子句之后的残留 token
        SqlException e = assertThrows(SqlException.class,
                () -> engine.query("SELECT a FROM t WHERE a = 1 garbage"));
        assertTrue(e.getMessage().contains("多余内容"), e.getMessage());
    }

    @Test
    public void multipleStatementsRejected() {
        SqlException e = assertThrows(SqlException.class,
                () -> engine.query("SELECT a FROM t; SELECT a FROM t"));
        assertTrue(e.getMessage().contains("多余内容"), e.getMessage());
    }

    @Test
    public void trailingTokensAfterLimitRejected() {
        SqlException e = assertThrows(SqlException.class,
                () -> engine.query("SELECT a FROM t LIMIT 1 extra"));
        assertTrue(e.getMessage().contains("多余内容"), e.getMessage());
    }

    @Test
    public void dmlWithTrailingTokensRejected() {
        assertThrows(SqlException.class,
                () -> engine.executeUpdate("DELETE FROM t garbage"));
    }

    // ==================== P0-2 GROUP BY 后按聚合表达式排序 ====================

    @Test
    public void orderByAggregateExpressionWithoutAliasActuallySorts() {
        List<Map<String, Object>> desc = engine.query(
                "SELECT a, SUM(v) AS s FROM t GROUP BY a ORDER BY SUM(v) DESC");
        assertEquals(3, desc.size());
        assertEquals(2, ((Number) desc.get(0).get("a")).intValue()); // 100
        assertEquals(1, ((Number) desc.get(1).get("a")).intValue()); // 30
        assertEquals(3, ((Number) desc.get(2).get("a")).intValue()); // 5

        List<Map<String, Object>> asc = engine.query(
                "SELECT a, SUM(v) AS s FROM t GROUP BY a ORDER BY SUM(v) ASC");
        assertEquals(3, ((Number) asc.get(0).get("a")).intValue());
        assertEquals(1, ((Number) asc.get(1).get("a")).intValue());
        assertEquals(2, ((Number) asc.get(2).get("a")).intValue());
    }

    @Test
    public void orderByAggregateExpressionDoesNotLeakColumnsIntoRows() {
        List<Map<String, Object>> rows = engine.query(
                "SELECT a, SUM(v) AS s FROM t GROUP BY a ORDER BY SUM(v) DESC");
        assertEquals(2, rows.get(0).size());
        assertTrue(rows.get(0).containsKey("a"));
        assertTrue(rows.get(0).containsKey("s"));
        assertTrue(!rows.get(0).containsKey("SUM(v)"), rows.get(0).toString());
    }

    @Test
    public void orderByAliasStillWorksAfterGroupBy() {
        List<Map<String, Object>> rows = engine.query(
                "SELECT a, SUM(v) AS s FROM t GROUP BY a ORDER BY s DESC");
        assertEquals(2, ((Number) rows.get(0).get("a")).intValue());
        assertEquals(3, ((Number) rows.get(2).get("a")).intValue());
    }

    // ==================== P1-4 HAVING 不污染输出行 ====================

    @Test
    public void havingAggregateCallNotWrittenIntoOutputRow() {
        List<Map<String, Object>> rows = engine.query(
                "SELECT a, COUNT(*) AS n FROM t GROUP BY a HAVING COUNT(*) > 1");
        assertEquals(2, rows.size());
        for (Map<String, Object> row : rows) {
            assertEquals(2, row.size(), row.toString());
            assertTrue(row.containsKey("a"));
            assertTrue(row.containsKey("n"));
            assertTrue(!row.containsKey("COUNT(*)"), row.toString());
        }
    }

    @Test
    public void havingWithOnlyAggregateCallStillReturnsDeclaredColumns() {
        List<Map<String, Object>> rows = engine.query(
                "SELECT a FROM t GROUP BY a HAVING SUM(v) > 50");
        assertEquals(1, rows.size());
        assertEquals(2, ((Number) rows.get(0).get("a")).intValue());
        assertEquals(1, rows.get(0).size(), rows.get(0).toString());
    }

    // ==================== P2-8 registerOwned 契约 ====================

    @Test
    public void registerCopiesCallerRowsWhileRegisterOwnedTakesThemOver() {
        List<Map<String, Object>> copied = new ArrayList<>();
        copied.add(row("id", 1));
        VirtualTableEngine e1 = new VirtualTableEngine();
        e1.register("t", copied);
        assertNotSame(copied.get(0), e1.getRegistry().getTable("t").getRows().get(0));

        List<Map<String, Object>> owned = new ArrayList<>();
        owned.add(row("id", 2));
        VirtualTableEngine e2 = new VirtualTableEngine();
        e2.registerOwned("t", owned);
        assertSame(owned.get(0), e2.getRegistry().getTable("t").getRows().get(0));
        assertEquals(2, ((Number) e2.query("SELECT id FROM t").get(0).get("id")).intValue());
    }

    @Test
    public void registerOwnedIsCaseInsensitiveAndSupportsDml() {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("id", 1, "name", "a"));
        VirtualTableEngine e = new VirtualTableEngine();
        e.registerOwned("MyTable", rows);
        assertEquals(1, e.query("SELECT * FROM mytable").size());
        e.executeUpdate("INSERT INTO mytable VALUES (2, 'b')");
        assertEquals(2, e.query("SELECT * FROM mytable").size());
        e.executeUpdate("UPDATE mytable SET name = 'z' WHERE id = 1");
        assertEquals("z", e.query("SELECT name FROM mytable WHERE id = 1").get(0).get("name"));
    }

    // ==================== P2-8 词法器按线程复用不串输入 ====================

    @Test
    public void parserReuseAcrossManyStatementsDoesNotLeakState() {
        VirtualTableEngine e = new VirtualTableEngine();
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("id", 1, "amount", 5));
        e.register("t2", rows);
        // 同一线程反复建解析器与复用解析器必须等价：不同 SQL 交替解析不串 token
        for (int i = 1; i <= 60; i++) {
            List<Map<String, Object>> r = e.query("SELECT id, amount FROM t2 WHERE id = 1");
            assertEquals(1, r.size(), "第 " + i + " 次查询结果异常");
            assertEquals(5, ((Number) r.get(0).get("amount")).intValue());
            SqlAstBuilder b = new SqlAstBuilder();
            assertEquals(1, b.parse("SELECT id FROM t2").getSelectItems().size());
            assertEquals(1, b.parse("SELECT id FROM t2 WHERE id = 1").getSelectItems().size());
        }
    }

    @Test
    public void concurrentQueriesOnDistinctEnginesAreIsolated() throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            List<java.util.concurrent.Callable<AssertionError>> tasks = new ArrayList<>();
            for (int t = 0; t < 8; t++) {
                final int base = t * 1000;
                tasks.add(() -> {
                    VirtualTableEngine e = new VirtualTableEngine();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    rows.add(row("v", base + 1));
                    rows.add(row("v", base + 2));
                    e.register("tc", rows);
                    for (int i = 1; i <= 100; i++) {
                        List<Map<String, Object>> r = e.query("SELECT SUM(v) AS s FROM tc");
                        int s = ((Number) r.get(0).get("s")).intValue();
                        if (s != base * 2 + 3) {
                            return new AssertionError("并发串值: 期望 " + (base * 2 + 3) + " 实际 " + s);
                        }
                    }
                    return null;
                });
            }
            for (java.util.concurrent.Future<AssertionError> f : pool.invokeAll(tasks)) {
                AssertionError err = f.get();
                if (err != null) {
                    throw err;
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }
}
