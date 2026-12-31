package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 全面审计缺陷回归（z-util-expr-zlang）：
 * P0-3 shape 槽位 lambda 收到的行数据（from.sql 的 AVG 等 BigDecimal）必须先收敛进值模型，
 *      否则 r.a == 15 判 false、r.a * 2 抛「运算符 * 不支持 BigDecimal 与 int」；
 * P2-8 槽位 lambda 超过 1 参时提前报错并点明上限提示。
 */
public class AuditFixTest {

    private static final String ROWS = "rows = ["
            + "{g: \"a\", v: 10}, {g: \"a\", v: 20},"
            + "{g: \"b\", v: 50}"
            + "]";

    @Test
    public void shapeLambdaReceivesAdaptedBigDecimalFromFromSql() {
        Object out = ZLang.create().eval(ROWS + "\n"
                + "shape(["
                + "  {op: \"from\", sql: \"SELECT g, AVG(v) AS avg_v FROM rows GROUP BY g\"},"
                + "  {op: \"where\", expr: r -> r.avg_v == 15},"
                + "  {op: \"select\", fields: {g: \"g\", doubled: r -> r.avg_v * 2}}"
                + "], null, {rows: rows})");
        List<Map<String, Object>> result = (List<Map<String, Object>>) out;
        assertEquals(1, result.size());
        assertEquals("a", result.get(0).get("g"));
        assertEquals(30, result.get(0).get("doubled"));
    }

    @Test
    public void shapeLambdaHandlesFractionalAvgFromFromSql() {
        Object out = ZLang.create().eval(""
                + "rows = [{g: \"b\", v: 7}, {g: \"b\", v: 8}]\n"
                + "shape(["
                + "  {op: \"from\", sql: \"SELECT g, AVG(v) AS avg_v FROM rows GROUP BY g\"},"
                + "  {op: \"select\", fields: {twice: r -> r.avg_v * 2, isHalf: r -> r.avg_v == 7.5}}"
                + "], null, {rows: rows})");
        List<Map<String, Object>> result = (List<Map<String, Object>>) out;
        assertEquals(1, result.size());
        assertEquals(15.0, ((Number) result.get(0).get("twice")).doubleValue(), 1e-9);
        assertEquals(Boolean.TRUE, result.get(0).get("isHalf"));
    }

    @Test
    public void shapeGroupAggLambdaReceivesAdaptedRows() {
        // 组内行数组同样经 adapt：from.sql 的 AVG 列（BigDecimal）交给 agg lambda 后可直接算术
        Object out = ZLang.create().eval(""
                + "sales = [{region: \"华东\", g: \"a\", amount: 10}, {region: \"华东\", g: \"a\", amount: 20}]\n"
                + "shape(["
                + "  {op: \"from\", sql: \"SELECT region, g, AVG(amount) AS avg_v FROM sales GROUP BY region, g\"},"
                + "  {op: \"group\", by: \"region\", agg: {total: rs -> reduce(rs, (acc, r) -> acc + r.avg_v * 2, 0)},"
                + "   into: {region: '${region}', total: '${total}'}}"
                + "], null, {sales: sales})");
        List<Map<String, Object>> result = (List<Map<String, Object>>) out;
        assertEquals(1, result.size());
        // avg_v = 15（BigDecimal 经 adapt 收为数值）→ double = 30
        assertEquals(30, ((Number) result.get(0).get("total")).intValue());
    }

    @Test
    public void slotLambdaWithTwoParamsFailsWithArityHint() {
        ZLangException e = assertThrows(ZLangException.class, () -> ZLang.create().eval(""
                + "sales = [{amount: 1}, {amount: 2}]\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"select\", fields: {v: (r, i) -> r.amount}}"
                + "])"));
        assertEquals("E_ARG_COUNT", e.code());
        assertTrue(e.getMessage().contains("期望 2 个参数，实际 1 个"), e.getMessage());
        assertTrue(e.getMessage().contains("槽位 lambda 最多 1 参"), e.getMessage());
    }

    @Test
    public void zeroArgSlotLambdaStillWorks() {
        Object out = ZLang.create().eval(""
                + "sales = [{amount: 1}, {amount: 2}]\n"
                + "shape(["
                + "  {op: \"from\", rows: sales},"
                + "  {op: \"select\", fields: {v: () -> 42}}"
                + "])");
        List<Map<String, Object>> result = (List<Map<String, Object>>) out;
        assertEquals(2, result.size());
        assertEquals(42, result.get(0).get("v"));
    }
}
