package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 对象整形能力原生化：15 个整形算子 + 聚合以 ZLang 内置函数/方法式调用直接可用，
 * 语义与 {@code shape(spec)} 共用同一 ZShapeEngine。
 */
public class ZLangShapingNativeTest {

    private static final String SALES = "sales = ["
            + "{region: \"华东\", city: \"杭州\", amount: 120, qty: 3},"
            + "{region: \"华东\", city: \"上海\", amount: 80, qty: 2},"
            + "{region: \"华南\", city: \"深圳\", amount: 300, qty: 5},"
            + "{region: \"华北\", city: \"北京\", amount: 50, qty: 1}"
            + "]";

    @Test
    public void selectWhereOrderLimitChainInMethodStyle() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "sales.where(r -> r.amount >= 80).order(\"amount desc\").limit(2).select([\"region\", \"amount\"])");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) v;
        assertEquals(2, rows.size());
        assertEquals("华南", rows.get(0).get("region"));
        assertEquals(300, rows.get(0).get("amount"));
        assertEquals("华东", rows.get(1).get("region"));
        assertEquals(120, rows.get(1).get("amount"));
        assertEquals(2, rows.get(0).keySet().size());
    }

    @Test
    public void selectMapFieldsWithClosures() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "select(sales, {city: \"city\", doubled: r -> r.amount * 2})");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) v;
        assertEquals(4, rows.size());
        assertEquals("杭州", rows.get(0).get("city"));
        assertEquals(240, rows.get(0).get("doubled"));
    }

    @Test
    public void orderMultipleKeysAndLimitOffset() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "order(sales, \"region asc\", \"amount desc\").select([\"region\", \"amount\"])");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) v;
        assertEquals("华东", rows.get(0).get("region"));
        assertEquals(120, rows.get(0).get("amount"));
        assertEquals("华东", rows.get(1).get("region"));
        assertEquals(80, rows.get(1).get("amount"));
        Object sliced = ZLang.create().eval(SALES + "\n"
                + "limit(sales, 2, 1).select([\"city\"])");
        List<Map<String, Object>> s = (List<Map<String, Object>>) sliced;
        assertEquals(2, s.size());
        assertEquals("上海", s.get(0).get("city"));
        assertEquals("深圳", s.get(1).get("city"));
    }

    @Test
    public void oneReturnsRowOrNull() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "[one(sales, 2).city, one(sales, 99), one(sales).city]");
        List<?> out = (List<?>) v;
        assertEquals("深圳", out.get(0));
        assertNull(out.get(1));
        assertEquals("杭州", out.get(2));
    }

    @Test
    public void groupWithExprAggregatesAndMapMode() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "g = sales.group(\"region\", {total: \"SUM(amount)\", cnt: \"COUNT(*)\", top: \"MAX(amount)\"})\n"
                + "g");
        List<Map<String, Object>> groups = (List<Map<String, Object>>) v;
        assertEquals(3, groups.size());
        assertEquals("华东", groups.get(0).get("region"));
        assertEquals(200, groups.get(0).get("total"));
        assertEquals(2, groups.get(0).get("cnt"));
        assertEquals(120, groups.get(0).get("top"));
        assertEquals("华南", groups.get(1).get("region"));
        assertEquals(300, groups.get(1).get("total"));

        Object keyed = ZLang.create().eval(SALES + "\n"
                + "g = sales.group(\"region\", {total: \"SUM(amount)\"}, {\"items\": \"lines\", \"as\": \"map\"})\n"
                + "[g[\"华东\"].total, len(g[\"华东\"].lines), len(g)]");
        assertEquals(List.of(200, 2, 3), keyed);
    }

    @Test
    public void groupWithClosureAggregate() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "g = group(sales, \"region\", {firstCity: lines -> lines[0].city, n: lines -> len(lines)})\n"
                + "g");
        List<Map<String, Object>> groups = (List<Map<String, Object>>) v;
        assertEquals("杭州", groups.get(0).get("firstCity"));
        assertEquals(2, groups.get(0).get("n"));
        assertEquals("深圳", groups.get(1).get("firstCity"));
    }

    @Test
    public void groupWithClosureByAndInto() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "group(sales, r -> r.region, {total: \"SUM(amount)\"}, {into: {k: '${group0}', t: '${total}'}})"); 
        List<Map<String, Object>> groups = (List<Map<String, Object>>) v;
        assertEquals("华东", groups.get(0).get("k"));
        assertEquals(200, groups.get(0).get("t"));
    }

    @Test
    public void foldAggregatesWholeTable() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "fold(sales, {total: \"SUM(amount)\", max: \"MAX(amount)\", min: \"MIN(amount)\", n: \"COUNT(*)\"})");
        @SuppressWarnings("unchecked")
        Map<String, Object> out = (Map<String, Object>) v;
        assertEquals(550, out.get("total"));
        assertEquals(300, out.get("max"));
        assertEquals(50, out.get("min"));
        assertEquals(4, out.get("n"));
    }

    @Test
    public void keyByCreatesKeyedObject() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "m = keyBy(sales, \"city\")\n"
                + "[m[\"杭州\"].amount, m[\"北京\"].region, len(m)]");
        assertEquals(List.of(120, "华北", 4), v);
    }

    @Test
    public void treeBuildsNestedForest() {
        Object v = ZLang.create().eval(
                "rows = ["
                        + "{id: 1, parent: 0, name: \"root\"},"
                        + "{id: 2, parent: 1, name: \"a\"},"
                        + "{id: 3, parent: 1, name: \"b\"},"
                        + "{id: 4, parent: 2, name: \"a1\"}"
                        + "]\n"
                        + "t = tree(rows, \"id\", \"parent\")\n"
                        + "[len(t), t[0].name, len(t[0].children), t[0].children[0].children[0].name]");
        assertEquals(List.of(1, "root", 2, "a1"), v);
    }

    @Test
    public void pivotAndUnpivotRoundTrip() {
        Object v = ZLang.create().eval(
                "rows = ["
                        + "{region: \"e\", month: \"1\", amount: 10},"
                        + "{region: \"e\", month: \"2\", amount: 20},"
                        + "{region: \"e\", month: \"1\", amount: 5},"
                        + "{region: \"w\", month: \"1\", amount: 7}"
                        + "]\n"
                        + "wide = pivot(rows, \"region\", \"month\", \"amount\")\n"
                        + "longRows = unpivot(wide, {cols: [\"1\", \"2\"], \"as\": {name: \"metric\", value: \"val\"}})\n"
                        + "[wide, longRows]");
        List<?> pair = (List<?>) v;
        List<Map<String, Object>> wide = (List<Map<String, Object>>) pair.get(0);
        assertEquals(2, wide.size());
        assertEquals(15, wide.get(0).get("1"));
        assertEquals(20, wide.get(0).get("2"));
        assertEquals(7, wide.get(1).get("1"));
        assertNull(wide.get(1).get("2"));

        List<Map<String, Object>> longRows = (List<Map<String, Object>>) pair.get(1);
        assertEquals(4, longRows.size());
        assertEquals("1", longRows.get(0).get("metric"));
        assertEquals(15, longRows.get(0).get("val"));
    }

    @Test
    public void getAndSetAreImmutablePathOps() {
        Object v = ZLang.create().eval(
                "obj = {a: {b: 1}}\n"
                        + "updated = set(obj, \"a.c\", 2)\n"
                        + "computed = set(obj, \"a.b\", x -> x.a.b + 10)\n"
                        + "[get(obj, \"a.b\"), get(updated, \"a.c\"), obj.a[\"c\"], get(computed, \"a.b\"), obj.a.b]");
        List<?> out = (List<?>) v;
        assertEquals(1, out.get(0));
        assertEquals(2, out.get(1));
        assertNull(out.get(2));
        assertEquals(11, out.get(3));
        assertEquals(1, out.get(4));

        Object templateSet = ZLang.create().eval(
                "row = {name: \"z\", score: 3}\n"
                        + "set(row, \"label\", '${name}:${score}').label");
        assertEquals("z:3", templateSet);
    }

    @Test
    public void getSupportsDotPathAndListIndex() {
        Object v = ZLang.create().eval(
                "data = {items: [{name: \"x\"}, {name: \"y\"}]}\n"
                        + "[get(data, \"items.1.name\"), data.get(\"items.0.name\")]");
        assertEquals(List.of("y", "x"), v);
    }

    @Test
    public void aggregateBuiltinsMatchShapeSemantics() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "[sum(sales, \"amount\"), avg(sales, \"amount\"), count(sales), count(sales, \"city\"),"
                + " count_distinct(sales, \"region\"), first(sales, \"city\"), last(sales, \"city\")]");
        assertEquals(List.of(550, 137.5, 4, 4, 3, "杭州", "北京"), v);
    }

    @Test
    public void aggregateBuiltinsWorkOnScalarListsAndIgnoreNulls() {
        Object v = ZLang.create().eval(
                "[sum([1, 2, 3]), sum([1, 2.5]), avg([2, 4]), avg([]), count([1, 2, 3]),"
                + " sum([1, 2, 2, 3], null, true), count_distinct([1, 1.0, 2]),"
                + " first([]), last([]), sum([{v: 1}, {v: null}, {v: 2}], \"v\")]");
        List<?> out = (List<?>) v;
        assertEquals(6, out.get(0));
        assertEquals(3.5, ((Number) out.get(1)).doubleValue(), 1e-9);
        assertEquals(3.0, ((Number) out.get(2)).doubleValue(), 1e-9);
        assertNull(out.get(3));
        assertEquals(3, out.get(4));
        assertEquals(6, out.get(5));
        assertEquals(2, out.get(6));
        assertNull(out.get(7));
        assertNull(out.get(8));
        assertEquals(3, out.get(9));
    }

    @Test
    public void aggregateWithClosureSelectorAndDistinct() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "[sum(sales, r -> r.amount), first(sales, r -> r.amount > 100 ? r.city : null),"
                + " distinct([3, 1, 3, 2, 1]), distinct(sales, \"region\"),"
                + " count(sales, r -> r.amount > 60 ? r.city : null)]");
        List<?> out = (List<?>) v;
        assertEquals(550, out.get(0));
        assertEquals("杭州", out.get(1));
        assertEquals(List.of(3, 1, 2), out.get(2));
        assertEquals(List.of("华东", "华南", "华北"), out.get(3));
        assertEquals(3, out.get(4));
    }

    @Test
    public void sumRejectsNonNumericColumn() {
        ZLangException ex = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("sum([{v: \"x\"}], \"v\")"));
        assertEquals("E_TYPE", ex.code());
        assertTrue(ex.rawMessage().contains("聚合只接受数值列"), ex.rawMessage());
    }

    @Test
    public void nativeOpsComposeWithShapeAndQuery() {
        Object v = ZLang.create().eval(SALES + "\n"
                + "rows = where(sales, r -> r.region == \"华东\")\n"
                        + "shaped = shape({op: \"order\", by: \"amount desc\"}, rows)\n"
                        + "total = sum(shaped, \"amount\")\n"
                        + "sql = query(\"SELECT SUM(amount) AS t FROM sales\", {sales: shaped})\n"
                        + "[str(shaped[0].city), total, sql[0].t]");
        assertEquals(List.of("杭州", 200, 200), v);
    }
}
