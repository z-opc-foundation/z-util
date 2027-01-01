package com.zifang.util.monitor.exporter;

import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.model.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JsonExporter JSON 字符串转义测试。
 */
public class JsonExporterEscapeTest {

    @Test
    public void escapesQuotesBackslashesAndControlChars() {
        String raw = "a\"b\\c\n\r\t\b\f\u0001\u007f";
        String escaped = JsonExporter.escapeJson(raw);
        assertEquals("a\\\"b\\\\c\\n\\r\\t\\b\\f\\u0001\\u007f", escaped);
        assertFalse(escaped.contains("\u0001"));
        assertFalse(escaped.contains("\u007f"));
    }

    @Test
    public void escapedValueIsValidJson() {
        String raw = "line1\n\"quoted\"\u0001";
        String json = "{\"v\":\"" + JsonExporter.escapeJson(raw) + "\"}";
        JsonObject obj = JsonUtil.parseObject(json);
        assertEquals(raw, obj.getString("v"));
    }

    @Test
    public void nullBecomesEmpty() {
        assertTrue(JsonExporter.escapeJson(null).isEmpty());
    }
}
