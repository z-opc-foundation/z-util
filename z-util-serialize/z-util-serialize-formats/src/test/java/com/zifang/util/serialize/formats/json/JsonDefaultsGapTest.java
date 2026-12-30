package com.zifang.util.serialize.formats.json;

import com.zifang.util.serialize.annotation.FieldType;
import com.zifang.util.serialize.annotation.ZField;
import com.zifang.util.serialize.annotation.ZMessage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JSON 解码在缺省字段上应用 defaultValue，并保留显式字段值。
 */
public class JsonDefaultsGapTest {

    public enum Color { RED, GREEN, BLUE }

    @ZMessage(id = 540, name = "test.JsonChild")
    public static class JsonChild {
        @ZField(id = 1, type = FieldType.VARINT, defaultValue = "10")
        public int x;

        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED, defaultValue = "nested")
        public String label;

        @ZField(id = 3, type = FieldType.VARINT, defaultValue = "5")
        public int count;

        public JsonChild() {}
    }

    @ZMessage(id = 541, name = "test.JsonDefaults")
    public static class JsonDefaults {
        @ZField(id = 1, type = FieldType.VARINT)
        public int id;

        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED, defaultValue = "fallback")
        public String name;

        @ZField(id = 3, type = FieldType.VARINT, defaultValue = "true")
        public boolean active;

        @ZField(id = 4, type = FieldType.LENGTH_DELIMITED, defaultValue = "GREEN")
        public Color color;

        @ZField(id = 5, type = FieldType.LENGTH_DELIMITED, defaultValue = "[1,2]")
        public java.util.List<Integer> nums;

        @ZField(id = 6, type = FieldType.LENGTH_DELIMITED, defaultValue = "{k:3}")
        public Map<String, Integer> attrs;

        @ZField(id = 7, type = FieldType.LENGTH_DELIMITED, defaultValue = "{1:9}")
        public JsonChild child;

        public JsonDefaults() {}
    }

    @ZMessage(id = 542, name = "test.BadJsonDefault")
    public static class BadJsonDefault {
        @ZField(id = 1, type = FieldType.VARINT, defaultValue = "oops")
        public int bad;

        public BadJsonDefault() {}
    }

    @Test
    public void appliesDefaultsForAbsentJsonFields() throws IOException {
        JsonDefaults m = JsonTranscoder.fromJson("{}", JsonDefaults.class);
        assertEquals(0, m.id);
        assertEquals("fallback", m.name);
        assertTrue(m.active);
        assertEquals(Color.GREEN, m.color);
        assertEquals(Arrays.asList(1, 2), m.nums);
        assertEquals(Integer.valueOf(3), m.attrs.get("k"));
        assertNotNull(m.child);
        assertEquals(9, m.child.x);
        assertEquals("nested", m.child.label);
        assertEquals(5, m.child.count);
    }

    @Test
    public void explicitJsonFieldsOverrideDefaults() throws IOException {
        String json = "{\"1\":7,\"2\":\"explicit\",\"3\":false,\"4\":\"BLUE\","
                + "\"5\":[9],\"6\":{\"z\":8},\"7\":{\"1\":2,\"2\":\"given\"}}";
        JsonDefaults m = JsonTranscoder.fromJson(json, JsonDefaults.class);
        assertEquals(7, m.id);
        assertEquals("explicit", m.name);
        assertFalse(m.active);
        assertEquals(Color.BLUE, m.color);
        assertEquals(Arrays.asList(9), m.nums);
        assertEquals(Integer.valueOf(8), m.attrs.get("z"));
        assertEquals(1, m.attrs.size());
        assertEquals(2, m.child.x);
        assertEquals("given", m.child.label);
        assertEquals(5, m.child.count);
    }

    @Test
    public void invalidJsonDefaultValueThrowsIOException() {
        assertThrows(IOException.class, () -> JsonTranscoder.fromJson("{}", BadJsonDefault.class));
    }
}
