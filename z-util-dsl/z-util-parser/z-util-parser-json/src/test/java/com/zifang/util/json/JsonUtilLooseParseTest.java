package com.zifang.util.json;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonUtilLooseParseTest {

    @Test
    void parseArrayMapsWrapsScalars() {
        List<Map<String, Object>> list = JsonUtil.parseArrayMaps("[\"A\",{\"k\":1},{\"code\":\"B\"}]");
        assertEquals(3, list.size());
        assertEquals("A", list.get(0).get("_value"));
        assertEquals(1, list.get(1).get("k"));
        assertEquals("B", list.get(2).get("code"));
    }

    @Test
    void parseObjectMapAndBlankInputs() {
        Map<String, Object> m = JsonUtil.parseObjectMap("{\"a\":1}");
        assertEquals(1, m.get("a"));
        assertTrue(JsonUtil.parseObjectMap("  ").isEmpty());
        assertTrue(JsonUtil.parseRawList(null).isEmpty());
        assertTrue(JsonUtil.parseArrayMaps("").isEmpty());
    }

    @Test
    void wrongTopLevelTypeFailsFastWithPreview() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> JsonUtil.parseRawList("{\"a\":1}"));
        assertTrue(e.getMessage().contains("数组"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> JsonUtil.parseObjectMap("[1]"));
        assertThrows(IllegalStateException.class, () -> JsonUtil.parseRawList("not-json"));
    }

    @Test
    void stringListFlexibleSupportsThreeShapes() {
        assertEquals(List.of("A", "1", "B"),
                JsonUtil.stringListFlexible("[\"A\",{\"code\":\"A\"},{\"B\":1},{\"name\":\"B\"}]"));
        assertEquals("1234567890", JsonUtil.preview("1234567890"));
        assertEquals("…(共 205 字符)", JsonUtil.preview("x".repeat(200) + "xxxxx").substring(200));
    }
}
