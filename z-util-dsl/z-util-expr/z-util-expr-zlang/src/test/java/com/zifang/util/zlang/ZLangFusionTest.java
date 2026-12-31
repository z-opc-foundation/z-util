package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 三 DSL 融合：EL 表达式即 ZScript 原生表达式与 lambda，SQL 为内置 {@code query}，
 * OBJ 为内置 {@code shape}（槽位可直接写 ZScript lambda）。
 *
 * @author zifang
 */
public class ZLangFusionTest {

    private static final String SALES = "sales = ["
            + "{region: \"华东\", city: \"杭州\", amount: 120, qty: 3},"
            + "{region: \"华东\", city: \"上海\", amount: 80, qty: 2},"
            + "{region: \"华南\", city: \"深圳\", amount: 300, qty: 5},"
            + "{region: \"华北\", city: \"北京\", amount: 50, qty: 1}"
            + "]";

    @Test
    public void elExpressionsAreNativeZScript() {
        // EL: amount * 1.13 与首字母大写等表达式语义在 ZScript 里原生成立
        Object v = ZLang.create().eval(SALES + "\n"
                + "rows = filter(sales, r -> r.amount >= 100)\n"
                + "map(rows, r -> r.amount * 1.13)");
        List<?> out = (List<?>) v;
        assertEquals(2, out.size());
        assertEquals(135.6, ((Number) out.get(0)).doubleValue(), 1e-9);
        assertEquals(339.0, ((Number) out.get(1)).doubleValue(), 1e-9);
    }

    @Test
    public void queryBuiltinRunsSqlOverTables() {
        Object out = ZLang.create().eval(SALES + "\n"
                + "query(\"SELECT region, SUM(amount) AS total FROM sales GROUP BY region ORDER BY total DESC\","
                + " {sales: sales})");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out;
        assertEquals(3, rows.size());
        assertEquals("华南", rows.get(0).get("region"));
        assertEquals(300, rows.get(0).get("total"));
        assertEquals("华东", rows.get(1).get("region"));
        assertEquals(200, rows.get(1).get("total"));
    }

    @Test
    public void queryResultFlowsIntoScriptArithmetic() {
        // query 结果收敛进 ZScript 值模型：聚合值可直接参与运算
        Object total = ZLang.create().eval(SALES + "\n"
                + "rows = query(\"SELECT SUM(amount) AS total FROM sales\", {sales: sales})\n"
                + "rows[0].total + 1");
        assertEquals(551, total);
    }

    @Test
    public void shapeBuiltinWithElStringSlots() {
        Object out = ZLang.create().eval(SALES + "\n"
                + "shape({op: \"from\", rows: sales})");
        assertEquals(4, ((List<?>) out).size());

        Object shaped = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"where\", expr: \"amount >= 100\"},"
                + "  {op: \"select\", fields: {region: \"region\", tax: \"amount * 1.13\"}},"
                + "  {op: \"order\", by: \"tax desc\"}"
                + "])");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) shaped;
        assertEquals(2, rows.size());
        assertEquals("华南", rows.get(0).get("region"));
        assertEquals(339.0, ((Number) rows.get(0).get("tax")).doubleValue(), 1e-9);
        assertEquals("华东", rows.get(1).get("region"));
        assertEquals(135.6, ((Number) rows.get(1).get("tax")).doubleValue(), 1e-9);
    }

    @Test
    public void shapeBuiltinWithZScriptLambdaSlots() {
        Object out = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"where\", expr: r -> r.qty >= 2},"
                + "  {op: \"select\", fields: {region: \"region\", big: r -> r.amount * 2}},"
                + "  {op: \"order\", by: {expr: r -> r.big, dir: \"desc\"}}"
                + "])");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out;
        assertEquals(3, rows.size());
        assertEquals("华南", rows.get(0).get("region"));
        assertEquals(600, rows.get(0).get("big"));
        assertEquals("华东", rows.get(1).get("region"));
        assertEquals(240, rows.get(1).get("big"));
        assertEquals("华东", rows.get(2).get("region"));
        assertEquals(160, rows.get(2).get("big"));
    }

    @Test
    public void shapeLambdaStaysVisibleToClosureScope() {
        // 槽位 lambda 捕获脚本词法作用域（闭包语义），可引用脚本变量
        Object out = ZLang.create().eval(SALES + "\n"
                + "prefix = \"R-\"\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"select\", fields: {tag: r -> prefix + r.region}}"
                + "])");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out;
        assertEquals("R-华东", rows.get(0).get("tag"));
    }

    @Test
    public void shapeGroupFoldAndFunctionAggregate() {
        Object out = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"group\", by: \"region\","
                + "   items: \"lines\","
                + "   agg: {total: \"SUM(amount)\", n: \"COUNT(*)\", custom: rows -> len(rows) * 10},"
                + "   into: {region: '${region}', total: '${total}', n: '${n}',"
                + "          custom: '${custom}', lines: '${lines}'}"
                + "  },"
                + "  {op: \"order\", by: \"total desc\"}"
                + "])");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out;
        assertEquals(3, rows.size());
        assertEquals("华南", rows.get(0).get("region"));
        assertEquals(300, rows.get(0).get("total"));
        assertEquals(1, rows.get(0).get("n"));
        assertEquals(10, rows.get(0).get("custom"));
        assertEquals("华东", rows.get(1).get("region"));
        assertEquals(200, rows.get(1).get("total"));
        assertEquals(20, rows.get(1).get("custom"));
        assertEquals(2, ((List<?>) rows.get(1).get("lines")).size());
    }

    @Test
    public void shapeTemplateSlotsTakeLambdas() {
        Object out = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"map\", into: {region: r -> r.region, amount: '${amount}', double: r -> r.amount * 2}}"
                + "])");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out;
        assertEquals(4, rows.size());
        assertEquals("华东", rows.get(0).get("region"));
        assertEquals(120, rows.get(0).get("amount"));
        assertEquals(240, rows.get(0).get("double"));
    }

    @Test
    public void shapeFromTableAndSqlWithTablesArgument() {
        Object tableOut = ZLang.create().eval(SALES + "\n"
                + "shape([{op: \"from\", table: \"sales\"}, {op: \"limit\", n: 2}], null, {sales: sales})");
        assertEquals(2, ((List<?>) tableOut).size());

        Object sqlOut = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", sql: \"SELECT region, amount FROM sales WHERE amount >= 100\"},"
                + "  {op: \"select\", fields: {region: \"region\", double: \"amount * 2\"}}"
                + "], null, {sales: sales})");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) sqlOut;
        assertEquals(2, rows.size());
        assertEquals(240, ((Number) rows.get(0).get("double")).intValue());
    }

    @Test
    public void shapeFoldsAndPivotsWithLambdas() {
        Object fold = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"fold\", agg: {total: \"SUM(amount)\", rows: rs -> len(rs)}}"
                + "])");
        Map<String, Object> folded = (Map<String, Object>) fold;
        assertEquals(550, folded.get("total"));
        assertEquals(4, folded.get("rows"));

        Object pivot = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"pivot\", by: \"region\", on: r -> r.city, agg: \"SUM\", value: \"amount\"}"
                + "])");
        List<Map<String, Object>> pivoted = (List<Map<String, Object>>) pivot;
        assertEquals(3, pivoted.size());
        assertEquals(120, ((Map<?, ?>) pivoted.get(0)).get("杭州"));
        assertEquals(80, ((Map<?, ?>) pivoted.get(0)).get("上海"));
    }

    @Test
    public void shapeKeyByTreeSetWithLambdas() {
        Object keyed = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"keyBy\", key: r -> r.city, into: {name: '${city}'}}"
                + "])");
        Map<?, ?> keyedMap = (Map<?, ?>) keyed;
        assertEquals(4, keyedMap.size());
        assertEquals("深圳", ((Map<?, ?>) keyedMap.get("深圳")).get("name"));

        Object tree = ZLang.create().eval(""
                + "flat = [{id: 1, parent: 0}, {id: 2, parent: 1}, {id: 3, parent: 1}]"
                + "\nshape(["
                + "  {op: \"from\", rows: flat},"
                + "  {op: \"tree\", id: r -> r.id, parent: r -> r.parent}"
                + "])");
        List<Map<String, Object>> roots = (List<Map<String, Object>>) tree;
        assertEquals(1, roots.size());
        assertEquals(2, ((List<?>) roots.get(0).get("children")).size());

        Object set = ZLang.create().eval(SALES + "\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"set\", path: \"double\", expr: r -> r.amount * 2},"
                + "  {op: \"set\", path: \"tag\", value: r -> \"T-\" + r.region}"
                + "])");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) set;
        assertEquals(240, rows.get(0).get("double"));
        assertEquals("T-华东", rows.get(0).get("tag"));
    }

    @Test
    public void shapeErrorsCarryLineAndCode() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval(SALES + "\n"
                        + "shape([{op: \"from\", rows: sales}, {op: \"nope\"}])"));
        assertEquals("E_RUNTIME", e.code());
        assertTrue(e.getMessage().contains("shape 执行失败"), e.getMessage());
        assertTrue(e.getMessage().contains("未知步骤"), e.getMessage());
        assertEquals(2, e.line());

        assertThrows(ZLangException.class, () -> ZLang.create().eval("shape()"));
        assertThrows(ZLangException.class, () -> ZLang.create().eval("query()"));
        ZLangException badSql = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("query(\"SELECT * FROM missing\")"));
        assertTrue(badSql.getMessage().contains("query 执行失败"), badSql.getMessage());
    }

    @Test
    public void queryAndShapeArePureCalculationUnderCaps() {
        // 与 map/filter 同类：纯计算内置，不受 caps 门禁拦截
        Object v = ZLang.create().eval("caps []\n"
                + "rows = query(\"SELECT SUM(amount) AS total FROM sales\", {sales: [{amount: 1}, {amount: 2}]})\n"
                + "shape([{op: \"from\", rows: rows}, {op: \"select\", fields: {v: \"total + 1\"}}])[0].v");
        assertEquals(4, v);
        // 与 map/filter 同类：纯计算内置，不受 caps 门禁拦截
        assertEquals("list", ZLang.create().eval("caps []\n"
                + "type(shape([{op: \"from\", rows: [{a: 1}]}]))"));
    }

    @Test
    public void shapeHandlesNullSpecAndMissingTables() {
        assertEquals(1, ZLang.create().eval("shape(null, 1)"));
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("shape({op: \"from\", table: \"x\"})"));
        assertTrue(e.getMessage().contains("未绑定 TableSource"), e.getMessage());
    }
}
