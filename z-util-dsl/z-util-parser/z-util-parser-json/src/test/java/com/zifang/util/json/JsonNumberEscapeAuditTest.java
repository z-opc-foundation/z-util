package com.zifang.util.json;

import com.zifang.util.json.exception.JsonParseException;
import com.zifang.util.json.model.JsonObject;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数字与转义口径审计回归：
 * 超出 long 的整数与上溢/下溢指数保精度回落 BigDecimal（数字不再退化成字符串）；
 * 非法/截断的反斜杠 u 转义响亮报错（不再静默透传）；
 * UTF-8 BOM 自动剥离；未配对代理项与控制字符写出时转义，保证往返无损；
 * NaN/Infinity 拒绝写出（写出去就是非法 JSON）。
 */
public class JsonNumberEscapeAuditTest {

    @Test
    public void hugeIntegerRoundTripsAsNumber() {
        JsonObject o = (JsonObject) JsonUtil.parse("{\"v\":123456789012345678901234567890}");
        Object v = o.get("v");
        assertEquals(BigDecimal.class, v.getClass(), "超出 long 的整数不得退化为字符串");
        assertEquals(new BigDecimal("123456789012345678901234567890"), v);
        String out = JsonUtil.toJson(o);
        assertTrue(out.contains("\"v\": 123456789012345678901234567890")
                || out.contains("\"v\":123456789012345678901234567890"), out);
        JsonObject back = (JsonObject) JsonUtil.parse(out);
        assertEquals(v, back.get("v"));
    }

    @Test
    public void exponentOverflowRoundTripsExactly() {
        JsonObject o = (JsonObject) JsonUtil.parse("{\"v\":1e400}");
        assertEquals(new BigDecimal("1e400"), o.get("v"), "上溢到 Infinity 是非法 JSON 值");
        String out = JsonUtil.toJson(o);
        JsonObject back = (JsonObject) JsonUtil.parse(out);
        assertEquals(0, new BigDecimal("1e400").compareTo((BigDecimal) back.get("v")));
    }

    @Test
    public void exponentUnderflowStaysExact() {
        JsonObject o = (JsonObject) JsonUtil.parse("{\"v\":1e-400}");
        assertEquals(BigDecimal.class, o.get("v").getClass(), "非零字面量被 Double 抹成 0.0 也算丢精度");
        assertEquals(0, new BigDecimal("1e-400").compareTo((BigDecimal) o.get("v")));
    }

    @Test
    public void normalNumbersKeepExistingTypes() {
        JsonObject o = (JsonObject) JsonUtil.parse("{\"i\":123,\"l\":12345678901,\"d\":1.5}");
        assertEquals(Integer.class, o.get("i").getClass());
        assertEquals(Long.class, o.get("l").getClass());
        assertEquals(Double.class, o.get("d").getClass());
    }

    @Test
    public void invalidUnicodeEscapeFailsLoud() {
        JsonParseException e = assertThrows(JsonParseException.class,
                () -> JsonUtil.parse("{\"v\":\"\\uZZZZ\"}"));
        assertTrue(e.getMessage().contains("Invalid"), e.getMessage());
        JsonParseException truncated = assertThrows(JsonParseException.class,
                () -> JsonUtil.parse("{\"v\":\"\\u12\"}"));
        assertTrue(truncated.getMessage().contains("Truncated"), truncated.getMessage());
    }

    @Test
    public void validUnicodeEscapesAndSurrogatePairsStillWork() {
        JsonObject o = (JsonObject) JsonUtil.parse("{\"v\":\"\\u4F60\\uD83D\\uDE00\"}");
        assertEquals("你\uD83D\uDE00", o.get("v"));
    }

    @Test
    public void bomIsStrippedInsteadOfConfusingError() {
        JsonObject o = (JsonObject) JsonUtil.parse("﻿{\"a\":1}");
        assertEquals(1, o.get("a"));
    }

    @Test
    public void loneSurrogateSurvivesRoundTrip() {
        JsonObject o = (JsonObject) JsonUtil.parse("{\"v\":\"\\uD800\"}");
        String v = (String) o.get("v");
        assertEquals(1, v.length());
        assertEquals(0xD800, v.charAt(0), "孤高代理项必须原样保留，不得静默替换");
        String out = JsonUtil.toJson(o);
        assertTrue(out.toLowerCase().contains("\\ud800"), "写出必须转义成 backslash-u 形式: " + out);
        JsonObject back = (JsonObject) JsonUtil.parse(out);
        assertEquals(v, back.get("v"));
    }

    @Test
    public void controlCharsAreEscapedOnWrite() {
        JsonObject o = new JsonObject();
        o.put("v", "a\u0001b");
        String out = o.toString();
        assertTrue(out.contains("\\u0001"), "控制字符裸写出去就是非法 JSON: " + out);
        JsonObject back = (JsonObject) JsonUtil.parse(out);
        assertEquals("a\u0001b", back.get("v"));
    }

    @Test
    public void nonFiniteNumbersAreRejectedOnWrite() {
        assertThrows(IllegalArgumentException.class, () -> JsonUtil.toJson(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> JsonUtil.toJson(Double.NaN));
        JsonObject o = new JsonObject();
        o.put("v", Float.NEGATIVE_INFINITY);
        assertThrows(IllegalArgumentException.class, o::toString);
    }
}
