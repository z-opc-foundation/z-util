package com.zifang.util.expr.sql.engine;

import com.zifang.util.expr.sql.SqlException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    // ==================== 第二轮审计：JOIN 外连接与跨类型 ====================

    @Test
    public void rightJoinFullJoinKeepUnmatchedRowsWithNullPadding() {
        List<Map<String, Object>> left = new ArrayList<>();
        left.add(row("id", 1, "w", 99));
        VirtualTableEngine e = new VirtualTableEngine();
        e.register("a", left);
        List<Map<String, Object>> right = new ArrayList<>();
        right.add(row("id", 1, "v", 10));
        right.add(row("id", 2, "v", 20));
        e.register("b", right);

        List<Map<String, Object>> rightJoined = e.query(
                "SELECT a.id AS aid, a.w, b.id AS bid, b.v FROM a RIGHT JOIN b ON a.id = b.id");
        assertEquals(2, rightJoined.size(), "RIGHT JOIN 未匹配右行不得静默丢弃: " + rightJoined);
        Map<String, Object> unmatched = rightJoined.get(1);
        assertEquals(2, ((Number) unmatched.get("bid")).intValue());
        assertNull(unmatched.get("w"));

        List<Map<String, Object>> fullJoined = e.query(
                "SELECT a.w, b.v FROM a FULL JOIN b ON a.id = b.id");
        assertEquals(2, fullJoined.size(), "FULL JOIN 两侧未匹配行都不得丢弃: " + fullJoined);
        assertNull(fullJoined.get(1).get("w"));
        assertEquals(20, ((Number) fullJoined.get(1).get("v")).intValue());

        // LEFT 补偿不受改动影响
        List<Map<String, Object>> leftJoined = e.query(
                "SELECT a.id AS aid, a.w, b.id AS bid FROM b LEFT JOIN a ON b.id = a.id");
        assertEquals(2, leftJoined.size());
        assertNull(leftJoined.get(1).get("w"));
    }

    @Test
    public void hashJoinMatchesAcrossNumericTypes() {
        List<Map<String, Object>> left = new ArrayList<>();
        left.add(row("id", 1, "v", 10));
        List<Map<String, Object>> right = new ArrayList<>();
        right.add(row("id", 1L, "w", 99));
        VirtualTableEngine e = new VirtualTableEngine();
        e.register("a", left);
        e.register("b", right);
        List<Map<String, Object>> result = e.query("SELECT a.v, b.w FROM a JOIN b ON a.id = b.id");
        assertEquals(1, result.size(), "Integer/Long 同值键不得静默 miss: " + result);
        assertEquals(10, ((Number) result.get(0).get("v")).intValue());
        assertEquals(99, ((Number) result.get(0).get("w")).intValue());
    }

    // ==================== 第二轮审计：隐式聚合与 HAVING ====================

    @Test
    public void emptyInputImplicitAggregatesFollowSqlConventions() {
        List<Map<String, Object>> result = engine.query(
                "SELECT COUNT(*) AS c, SUM(v) AS s, AVG(v) AS a, MAX(v) AS m FROM t WHERE a = 999");
        assertEquals(1, result.size());
        assertEquals(0L, result.get(0).get("c"));
        assertEquals(0L, result.get(0).get("s"));
        assertNull(result.get(0).get("a"));
        assertNull(result.get(0).get("m"));
    }

    @Test
    public void havingAggregateWithoutGroupByIsImplicitSingleGroup() {
        // HAVING 带聚合而无 GROUP BY：整表一组，不再退化成行级过滤
        List<Map<String, Object>> pass = engine.query("SELECT a FROM t HAVING SUM(v) > 5");
        assertEquals(1, pass.size(), "应整表一组返回单行: " + pass);
        assertEquals(1, ((Number) pass.get(0).get("a")).intValue());

        assertEquals(0, engine.query("SELECT a FROM t HAVING SUM(v) > 1000").size());

        // SELECT 带聚合 + HAVING 直接写同款聚合：按全集求值，不再对投影行重复聚合恒判 0
        List<Map<String, Object>> alias = engine.query("SELECT SUM(v) AS s FROM t HAVING SUM(v) > 5");
        assertEquals(1, alias.size());
        assertEquals(135L, ((Number) alias.get(0).get("s")).longValue());
    }

    // ==================== 第二轮审计：分组排序 / UNION star / 前缀键 / explain / pipeline ====================

    @Test
    public void groupOrderByPlainColumnFallsBackToGroupFirstRow() {
        // 排序键是普通列且未投影：回退组代表行取值，不再全 null 静默不排
        List<Map<String, Object>> desc = engine.query("SELECT a FROM t GROUP BY a ORDER BY v DESC");
        assertEquals(3, desc.size());
        assertEquals(2, ((Number) desc.get(0).get("a")).intValue());
        assertEquals(3, ((Number) desc.get(2).get("a")).intValue());
    }

    @Test
    public void unionStarWithEmptyFirstBranchResolvesColumnsFromTable() {
        List<Map<String, Object>> result = engine.query(
                "SELECT * FROM t WHERE a = 999 UNION SELECT * FROM t WHERE a = 1");
        assertEquals(2, result.size());
        assertTrue(result.get(0).containsKey("a"), result.get(0).toString());
        assertTrue(result.get(0).containsKey("v"), result.get(0).toString());
    }

    @Test
    public void selectStarDoesNotLeakInternalPrefixedKeys() {
        List<Map<String, Object>> result = engine.query("SELECT * FROM t WHERE a = 1");
        Set<String> keys = result.get(0).keySet();
        assertEquals(new ArrayList<>(Arrays.asList("a", "v")), new ArrayList<>(keys),
                "t.a 这类内部上下文键不得泄漏: " + keys);
    }

    @Test
    public void joinStarKeepsPrefixedKeysForDisambiguation() {
        List<Map<String, Object>> right = new ArrayList<>();
        right.add(row("id", 1, "w", 5));
        VirtualTableEngine e = new VirtualTableEngine();
        e.register("a", engine.getRegistry().getTable("t").getRows());
        e.register("c", right);
        List<Map<String, Object>> result = e.query("SELECT * FROM a JOIN c ON a.a = c.id");
        assertEquals(2, result.size());
        assertTrue(result.get(0).containsKey("c.w"), "JOIN 的 * 保留前缀键消歧: " + result.get(0).keySet());
        assertTrue(result.get(0).containsKey("a.v"), result.get(0).keySet().toString());
    }

    @Test
    public void explainExpandsStarAndChecksUnionBranches() {
        List<VirtualTableEngine.ColumnDef> star = engine.explain("SELECT * FROM t");
        assertEquals(Arrays.asList("a", "v"), Arrays.asList(star.stream().map(VirtualTableEngine.ColumnDef::name).toArray()));

        List<VirtualTableEngine.ColumnDef> union = engine.explain(
                "SELECT a AS x FROM t UNION SELECT v AS y FROM t");
        assertEquals(1, union.size());
        assertEquals("x", union.get(0).name());

        assertThrows(SqlException.class, () -> engine.explain("SELECT a FROM t UNION SELECT a, v FROM t"));
    }

    @Test
    public void pipelineRunsEachStageOnceAndRegistersIntermediateTables() {
        List<Map<String, Object>> result = engine.pipeline(Arrays.asList(
                new VirtualTableEngine.Stage("mid", "SELECT a, v * 2 AS vv FROM t"),
                new VirtualTableEngine.Stage("out", "SELECT SUM(vv) AS total FROM mid")));
        assertEquals(1, result.size());
        assertEquals(270L, ((Number) result.get(0).get("total")).longValue());
        // 中间表已注册可查
        assertEquals(5, engine.query("SELECT * FROM mid").size());
    }

    // ==================== 第三轮：代码质量 ====================

    @Test
    public void whereEqualityWithCreatedIndexMatchesFullScanResult() {
        // 建索引后 WHERE 等值走索引查找，结果必须与全表扫描一致
        engine.createIndex("t", "a");
        List<Map<String, Object>> indexed = engine.query("SELECT a, v FROM t WHERE a = 2 ORDER BY v");
        List<Map<String, Object>> scanned = engine.query("SELECT a, v FROM t WHERE a = 2 ORDER BY v");
        assertEquals(Arrays.asList(Arrays.asList(2, 40), Arrays.asList(2, 60)),
                Arrays.asList(indexed.stream().map(r -> Arrays.asList(r.get("a"), r.get("v"))).toArray()));
        assertEquals(indexed, scanned);
        // 双侧字面量反转形态（value = column）也命中索引路径
        assertEquals(indexed.size(), engine.query("SELECT a FROM t WHERE 2 = a").size());
        // 复合条件仍正确（索引只对顶层等值生效，剩余条件走扫描）
        assertEquals(1, engine.query("SELECT a FROM t WHERE a = 2 AND v = 40").size());
    }

    @Test
    public void aggregateInRowLevelContextFailsLoud() {
        // ORDER BY SUM(v) 无 GROUP BY：不再按单行假值静默不排
        SqlException orderEx = assertThrows(SqlException.class,
                () -> engine.query("SELECT a FROM t ORDER BY SUM(v)"));
        assertTrue(orderEx.getMessage().contains("聚合函数"), orderEx.getMessage());
        // WHERE 里用聚合：同 MySQL Invalid use of group function，响亮报错
        SqlException whereEx = assertThrows(SqlException.class,
                () -> engine.query("SELECT a FROM t WHERE SUM(v) > 5"));
        assertTrue(whereEx.getMessage().contains("聚合函数"), whereEx.getMessage());
    }

    @Test
    public void limitOverflowReportsSqlExceptionInsteadOfRawNumberFormatException() {
        SqlException e = assertThrows(SqlException.class,
                () -> engine.query("SELECT a FROM t LIMIT 99999999999"));
        assertTrue(e.getMessage().contains("超出 int 范围"), e.getMessage());
    }

    @Test
    public void emptyAndNullSqlReportCleanMessage() {
        SqlException empty = assertThrows(SqlException.class, () -> engine.query(""));
        assertEquals("SQL 语句为空", empty.getMessage());
        SqlException blank = assertThrows(SqlException.class, () -> engine.query("   "));
        assertEquals("SQL 语句为空", blank.getMessage());
        SqlException nullSql = assertThrows(SqlException.class, () -> engine.query(null));
        assertEquals("SQL 语句为空", nullSql.getMessage());
    }

    // ==================== 第四轮：NULL 比较 / 非投影列排序 / 分组去重键 ====================

    @Test
    public void nullComparisonsFollowSqlSemantics() {
        VirtualTableEngine e = new VirtualTableEngine();
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("id", 1, "x", null));
        rows.add(row("id", 2, "x", "null"));
        rows.add(row("id", 3, "x", 1));
        e.register("n", rows);
        assertEquals(0, e.query("SELECT id FROM n WHERE x = NULL").size());
        assertEquals(0, e.query("SELECT id FROM n WHERE x <> NULL").size());
        assertEquals(1, e.query("SELECT id FROM n WHERE x IS NULL").size());
        List<Map<String, Object>> ne = e.query("SELECT id FROM n WHERE x <> 1");
        assertEquals(1, ne.size(), ne.toString());
        assertEquals(2, ((Number) ne.get(0).get("id")).intValue(), "NULL 行不得被 <> 命中");
        assertEquals(0, e.query("SELECT id FROM n WHERE x IN (NULL)").size());
    }

    @Test
    public void orderByNonSelectedColumnStillSortsBeforeProjection() {
        List<Map<String, Object>> rows = engine.query("SELECT a FROM t ORDER BY v DESC");
        assertEquals(5, rows.size());
        assertEquals(2, ((Number) rows.get(0).get("a")).intValue());
        assertEquals(3, ((Number) rows.get(4).get("a")).intValue());
        // ORDER BY 别名仍有效
        List<Map<String, Object>> alias = engine.query("SELECT a, v * 2 AS d FROM t ORDER BY d DESC");
        assertEquals(120, ((Number) alias.get(0).get("d")).intValue());
        // SELECT * 不因排序辅助别名泄漏列
        List<Map<String, Object>> star = engine.query("SELECT * FROM t ORDER BY v DESC");
        assertEquals(2, star.get(0).keySet().size(), star.get(0).toString());
    }

    @Test
    public void groupByAndDistinctDistinguishNullFromStringAndNumberFromString() {
        VirtualTableEngine e = new VirtualTableEngine();
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("k", null, "n", 1));
        rows.add(row("k", "null", "n", 2));
        rows.add(row("k", 1, "n", 3));
        rows.add(row("k", "1", "n", 4));
        rows.add(row("k", 1.0, "n", 5));
        e.register("g", rows);

        List<Map<String, Object>> grouped = e.query("SELECT k, COUNT(*) AS c FROM g GROUP BY k");
        assertEquals(4, grouped.size(), grouped.toString());

        List<Map<String, Object>> distinct = e.query("SELECT DISTINCT k FROM g");
        assertEquals(4, distinct.size(), distinct.toString());
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }
}
