package com.zifang.util.zlang.shape;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.zifang.util.zlang.shape.Fixture.asRows;
import static com.zifang.util.zlang.shape.Fixture.map;
import static com.zifang.util.zlang.shape.Fixture.program;
import static com.zifang.util.zlang.shape.Fixture.row;
import static com.zifang.util.zlang.shape.Fixture.rows;
import static com.zifang.util.zlang.shape.Fixture.tables;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 全面审计缺陷回归（对象整形引擎）：
 * P1-5 keyBy 模板产出 null 时重复 key 仍须报错 /
 * P1-6 模板数据字段恰好叫 op（且非已知算子名）按字段处理，不误判为嵌套子程序 /
 * P2-8 TableSource.ofOwned 与普通 of 等价可用，from.sql 失败带包装信息。
 */
public class AuditFixTest {

    private final List<Map<String, Object>> sales = rows(
            row("region", "华东", "city", "杭州", "amount", 120),
            row("region", "华东", "city", "上海", "amount", 80),
            row("region", "华南", "city", "深圳", "amount", 300));

    // ==================== P1-5 keyBy 值为 null 时的重复 key ====================

    @Test
    public void keyByDetectsDuplicateEvenWhenPreviousTemplateValueIsNull() {
        List<Map<String, Object>> dup = rows(
                row("k", "a", "v", 1),
                row("k", "b", "v", 2),
                row("k", "a", "v", 3));
        ZShapeException e = assertThrows(ZShapeException.class,
                () -> run(map("op", "keyBy", "key", "k", "into", "${missing}"), dup));
        assertTrue(e.getMessage().contains("keyBy 的 key 重复"), e.getMessage());
    }

    @Test
    public void keyByKeepsNullValuesForDistinctKeys() {
        List<Map<String, Object>> unique = rows(
                row("k", "a", "v", 1),
                row("k", "b", "v", 2));
        Map<?, ?> out = (Map<?, ?>) run(map("op", "keyBy", "key", "k", "into", "${missing}"), unique);
        assertEquals(2, out.size());
        assertTrue(out.containsKey("a"));
        assertTrue(out.containsKey("b"));
        assertNull(out.get("a"));
        assertNull(out.get("b"));
    }

    // ==================== P1-6 模板数据字段叫 op ====================

    @Test
    public void templateObjectWithDataFieldNamedOpIsNotTreatedAsSubprogram() {
        List<Map<String, Object>> logs = rows(
                row("op", "INFO", "v", 1),
                row("op", "WARN", "v", 2));
        Object out = run(program(
                map("op", "from", "rows", logs),
                map("op", "map", "into", map("op", "${op}", "v", "${v}"))), null);
        List<Map<String, Object>> result = asRows(out);
        assertEquals(2, result.size());
        assertEquals("INFO", result.get(0).get("op"));
        assertEquals(2, result.get(1).get("v"));
    }

    @Test
    public void templateObjectWithKnownOpStillRunsAsNestedSubprogram() {
        Object out = run(program(
                map("op", "from", "rows", sales),
                map("op", "group", "by", "region", "items", "lines",
                        "agg", map("total", "SUM(amount)"),
                        "into", map("region", "${region}", "total", "${total}",
                                "lines", map("op", "map", "of", "lines",
                                        "into", map("city", "${city}"))))), null);
        List<Map<String, Object>> groups = asRows(out);
        assertEquals(2, groups.size());
        assertEquals(2, ((List<?>) groups.get(0).get("lines")).size());
    }

    @Test
    public void topLevelUnknownOpStillFailsLoud() {
        ZShapeException e = assertThrows(ZShapeException.class,
                () -> run(program(map("op", "nope")), sales));
        assertTrue(e.getMessage().contains("未知步骤"), e.getMessage());
    }

    // ==================== P2-8 TableSource.ofOwned 契约 ====================

    @Test
    public void ofOwnedSupportsFromTableAndFromSql() {
        TableSource source = TableSource.ofOwned(tables("sales", sales));
        ZShapeEngine engine = new ZShapeEngine(source);
        assertEquals(3, asRows(engine.shape(map("op", "from", "table", "SALES"))).size());
        List<Map<String, Object>> viaSql = asRows(engine.shape(map("op", "from", "sql",
                "SELECT city, amount FROM sales WHERE amount > 100 ORDER BY amount DESC")));
        assertEquals(2, viaSql.size());
        assertEquals("深圳", viaSql.get(0).get("city"));
        assertEquals("杭州", viaSql.get(1).get("city"));
    }

    @Test
    public void ofOwnedSqlFailureIsWrappedAsZShapeException() {
        TableSource source = TableSource.ofOwned(tables("sales", sales));
        ZShapeEngine engine = new ZShapeEngine(source);
        ZShapeException e = assertThrows(ZShapeException.class,
                () -> engine.shape(map("op", "from", "sql", "SELECT * FROM missing_table")));
        assertTrue(e.getMessage().contains("from.sql 执行失败"), e.getMessage());
    }

    // ==================== 第二轮审计：tree 环响亮报错 ====================

    @Test
    public void treeWithCyclicParentRefsFailsLoudInsteadOfVanishing() {
        List<Map<String, Object>> cyc = rows(
                row("id", 1, "parent", 2, "name", "a"),
                row("id", 2, "parent", 1, "name", "b"));
        ZShapeException e = assertThrows(ZShapeException.class,
                () -> run(program(
                        map("op", "from", "rows", cyc),
                        map("op", "tree", "id", "id", "parent", "parent")), null));
        assertTrue(e.getMessage().contains("成环"), e.getMessage());
        assertTrue(e.getMessage().contains("1"), e.getMessage());
    }

    @Test
    public void treeWithChainIntoCycleAlsoReportsUnreachableNodes() {
        // 3 → 2 → 1(根)，但 1 又指向 2 构成环：链上节点全部不可达
        List<Map<String, Object>> cyc = rows(
                row("id", 1, "parent", 2),
                row("id", 2, "parent", 1),
                row("id", 3, "parent", 2));
        ZShapeException e = assertThrows(ZShapeException.class,
                () -> run(program(
                        map("op", "from", "rows", cyc),
                        map("op", "tree", "id", "id", "parent", "parent")), null));
        assertTrue(e.getMessage().contains("3"), e.getMessage());
    }

    @Test
    public void treeWithOrphanAndSelfRootStillBuildsNormally() {
        List<Map<String, Object>> flat = rows(
                row("id", 1, "parent", 0),
                row("id", 2, "parent", 1),
                row("id", 9, "parent", 99));
        Object out = run(program(
                map("op", "from", "rows", flat),
                map("op", "tree", "id", "id", "parent", "parent")), null);
        List<Map<String, Object>> roots = asRows(out);
        // id=9 孤儿提根，正常建树不受环检测影响
        assertEquals(2, roots.size());
        Map<String, Object> root1 = ((Number) roots.get(0).get("id")).intValue() == 1 ? roots.get(0) : roots.get(1);
        assertEquals(1, ((List<?>) root1.get("children")).size());
    }

    private static Object run(Object program, Object value) {
        return new ZShapeEngine().shape(program, value);
    }
}
