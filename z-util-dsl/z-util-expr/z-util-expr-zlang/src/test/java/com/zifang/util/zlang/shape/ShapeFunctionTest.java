package com.zifang.util.zlang.shape;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.zifang.util.zlang.shape.Fixture.asRows;
import static com.zifang.util.zlang.shape.Fixture.map;
import static com.zifang.util.zlang.shape.Fixture.row;
import static com.zifang.util.zlang.shape.Fixture.rows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 函数型槽位：表达式字符串之外的第二种槽位形态 —— 直接把可调用对象放进表达式槽位与模板槽位。
 *
 * @author zifang
 */
public class ShapeFunctionTest {

    private final List<Map<String, Object>> sales = rows(
            row("region", "华东", "city", "杭州", "amount", 120, "qty", 3),
            row("region", "华东", "city", "上海", "amount", 80, "qty", 2),
            row("region", "华南", "city", "深圳", "amount", 300, "qty", 5),
            row("region", "华北", "city", "北京", "amount", 50, "qty", 1));

    private static ShapeFunction fn(java.util.function.Function<Object, Object> f) {
        return f::apply;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rowsOf(Object v) {
        return (List<Map<String, Object>>) v;
    }

    @Test
    public void functionSlotsInRowOperators() {
        List<Object> program = new ArrayList<>();
        program.add(map("op", "from", "rows", sales));
        program.add(map("op", "where", "expr", fn(r -> ((Number) ((Map<?, ?>) r).get("amount")).intValue() >= 100)));
        program.add(map("op", "select", "fields", map(
                "region", "region",
                "big", fn(r -> ((Number) ((Map<?, ?>) r).get("amount")).intValue() * 2))));
        program.add(map("op", "order", "by", map("expr", fn(r -> ((Map<?, ?>) r).get("big")), "dir", "desc")));
        Object out = new ZShapeEngine().shape(program);
        List<Map<String, Object>> rows = rowsOf(out);
        assertEquals(2, rows.size());
        assertEquals("华南", rows.get(0).get("region"));
        assertEquals(600, rows.get(0).get("big"));
        assertEquals("华东", rows.get(1).get("region"));
        assertEquals(240, rows.get(1).get("big"));
    }

    @Test
    public void functionSlotInSelectListKeepsPositionalLabel() {
        Object out = new ZShapeEngine().shape(map("op", "from", "rows", sales));
        out = new ZShapeEngine().shape(map("op", "select", "fields",
                java.util.Arrays.asList("region", fn(r -> ((Number) ((Map<?, ?>) r).get("qty")).intValue() + 1))), out);
        List<Map<String, Object>> rows = rowsOf(out);
        assertEquals(4, rows.size());
        assertEquals(4, rows.get(0).get("field1"));
        assertEquals(3, rows.get(1).get("field1"));
    }

    @Test
    public void functionSlotsInGroupAggAndInto() {
        Object out = new ZShapeEngine().shape(java.util.Arrays.asList(
                map("op", "from", "rows", sales),
                map("op", "group", "by", "region",
                        "agg", map(
                                "total", fn(rowsArg -> {
                                    long sum = 0;
                                    for (Object r : (List<?>) rowsArg) {
                                        sum += ((Number) ((Map<?, ?>) r).get("amount")).longValue();
                                    }
                                    return sum;
                                }),
                                "n", "COUNT(*)"),
                        "into", map("region", "${region}", "total", "${total}", "n", "${n}",
                                "doubled", fn(rowArg -> ((Number) ((Map<?, ?>) rowArg).get("total")).longValue() * 2)))));
        List<Map<String, Object>> rows = rowsOf(out);
        assertEquals(3, rows.size());
        Map<String, Object> east = rows.get(0);
        assertEquals("华东", east.get("region"));
        assertEquals(200L, east.get("total"));
        assertEquals(400L, east.get("doubled"));
        assertEquals(2L, east.get("n"));
    }

    @Test
    public void functionSlotsInKeyByTreeAndSet() {
        Object keyed = new ZShapeEngine().shape(java.util.Arrays.asList(
                map("op", "from", "rows", sales),
                map("op", "keyBy", "key", fn(r -> "k-" + ((Map<?, ?>) r).get("city")),
                        "into", map("city", "${city}"))));
        Map<?, ?> keyedMap = (Map<?, ?>) keyed;
        assertEquals(4, keyedMap.size());
        assertEquals("杭州", ((Map<?, ?>) keyedMap.get("k-杭州")).get("city"));
        assertNull(keyedMap.get("k-华中"));

        List<Map<String, Object>> flat = rows(
                row("id", 1, "parent", 0), row("id", 2, "parent", 1), row("id", 3, "parent", 1));
        Object forest = new ZShapeEngine().shape(java.util.Arrays.asList(
                map("op", "from", "rows", flat),
                map("op", "tree", "id", fn(r -> ((Map<?, ?>) r).get("id")),
                        "parent", fn(r -> ((Map<?, ?>) r).get("parent")))));
        List<Map<String, Object>> roots = rowsOf(forest);
        assertEquals(1, roots.size());
        assertEquals(2, ((List<?>) roots.get(0).get("children")).size());

        Object set = new ZShapeEngine().shape(java.util.Arrays.asList(
                map("op", "from", "rows", sales),
                map("op", "set", "path", "double", "expr", fn(r -> ((Number) ((Map<?, ?>) r).get("amount")).intValue() * 2)),
                map("op", "set", "path", "tag", "value", fn(r -> "T-" + ((Map<?, ?>) r).get("region")))));
        List<Map<String, Object>> setRows = rowsOf(set);
        assertEquals(240, setRows.get(0).get("double"));
        assertEquals("T-华东", setRows.get(0).get("tag"));
    }

    @Test
    public void resolverMapsHostCallables() {
        Map<String, Object> registry = new LinkedHashMap<>();
        registry.put("double", (java.util.function.Function<Object, Object>) r ->
                ((Number) ((Map<?, ?>) r).get("amount")).intValue() * 2);
        ZShapeEngine engine = new ZShapeEngine(TableSource.none(), v -> v instanceof java.util.function.Function
                ? ((java.util.function.Function<Object, Object>) v)::apply : null);
        Object out = engine.shape(java.util.Arrays.asList(
                map("op", "from", "rows", sales),
                map("op", "select", "fields", map("region", "region", "d", registry.get("double")))));
        List<Map<String, Object>> rows = rowsOf(out);
        assertEquals(240, rows.get(0).get("d"));
        assertEquals(600, rows.get(2).get("d"));
    }

    @Test
    public void functionSlotsInPivotMapAndNestedTemplate() {
        Object pivot = new ZShapeEngine().shape(java.util.Arrays.asList(
                map("op", "from", "rows", sales),
                map("op", "pivot", "by", "region", "on", fn(r -> ((Map<?, ?>) r).get("city")),
                        "agg", "SUM", "value", fn(rowsArg -> {
                            long sum = 0;
                            for (Object r : (List<?>) rowsArg) {
                                sum += ((Number) ((Map<?, ?>) r).get("amount")).longValue();
                            }
                            return sum;
                        }))));
        List<Map<String, Object>> pivoted = rowsOf(pivot);
        assertEquals(3, pivoted.size());
        assertEquals(120L, pivoted.get(0).get("杭州"));

        Map<String, Object> lineTemplate = map("city", fn(r -> ((Map<?, ?>) r).get("city")),
                "amount", "${amount}");
        Map<String, Object> nestedMap = map("op", "map", "of", "lines", "into", lineTemplate);
        Map<String, Object> groupInto = map("region", "${region}", "lines", nestedMap);
        Object mapped = new ZShapeEngine().shape(java.util.Arrays.asList(
                map("op", "from", "rows", sales),
                map("op", "group", "by", "region", "items", "lines", "into", groupInto)));
        List<Map<String, Object>> grouped = rowsOf(mapped);
        Map<?, ?> eastLines = (Map<?, ?>) grouped.get(0);
        List<?> lines = (List<?>) eastLines.get("lines");
        assertEquals(2, lines.size());
        assertEquals("杭州", ((Map<?, ?>) lines.get(0)).get("city"));
        assertEquals(120, ((Map<?, ?>) lines.get(0)).get("amount"));
    }

    @Test
    public void plainExprSlotsStillWorkWithoutResolver() {
        // 默认构造（无 resolver）行为不变：表达式字符串照旧求值，非函数槽位原样走原路径
        Object out = new ZShapeEngine().shape(java.util.Arrays.asList(
                map("op", "from", "rows", sales),
                map("op", "select", "fields", map("region", "region", "tax", "amount * 1.1"))));
        List<Map<String, Object>> rows = rowsOf(out);
        assertEquals(132.0, ((Number) rows.get(0).get("tax")).doubleValue(), 1e-9);
        assertEquals(4, asRows(out).size());
    }
}
