package com.zifang.util.serialize.formats.json;

import com.zifang.util.serialize.annotation.FieldType;
import com.zifang.util.serialize.annotation.ZField;
import com.zifang.util.serialize.annotation.ZMessage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审计回归：Map 键按声明类型还原、Set 反序列化保持 Set 语义、
 * 嵌套消息的 IOException 直接传播而不被包成裸 RuntimeException。
 */
public class JsonTranscoderAuditTest {

    @ZMessage(id = 700, name = "audit.JsonNested")
    public static class Nested {
        @ZField(id = 1, type = FieldType.LENGTH_DELIMITED)
        public String label;

        public Nested() {
        }
    }

    @ZMessage(id = 701, name = "audit.JsonCollections")
    public static class Payload {
        @ZField(id = 1, type = FieldType.LENGTH_DELIMITED)
        public Set<String> roles;

        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public SortedSet<String> sorted;

        @ZField(id = 3, type = FieldType.LENGTH_DELIMITED)
        public Map<Integer, String> levelNames;

        @ZField(id = 4, type = FieldType.LENGTH_DELIMITED)
        public Map<Long, Integer> counters;

        @ZField(id = 5, type = FieldType.LENGTH_DELIMITED)
        public Nested nested;

        @ZField(id = 6, type = FieldType.LENGTH_DELIMITED)
        public List<Nested> children;

        public Payload() {
        }
    }

    @Test
    public void setAndTypedMapKeysRoundTrip() throws IOException {
        Payload m = new Payload();
        m.roles = new java.util.LinkedHashSet<>(List.of("admin", "ops"));
        m.sorted = new TreeSet<>(List.of("a", "b"));
        m.levelNames = new LinkedHashMap<>();
        m.levelNames.put(1, "low");
        m.levelNames.put(2, "high");
        m.counters = new LinkedHashMap<>();
        m.counters.put(10L, 42);

        Payload back = JsonTranscoder.fromJson(JsonTranscoder.toCompactJson(m), Payload.class);

        assertInstanceOf(Set.class, back.roles);
        assertEquals(m.roles, back.roles);
        assertInstanceOf(SortedSet.class, back.sorted);
        assertEquals(m.sorted, back.sorted);
        assertEquals("low", back.levelNames.get(1), "Map key 应还原为 Integer 而非 String");
        assertEquals("high", back.levelNames.get(2));
        assertEquals(Integer.valueOf(42), back.counters.get(10L), "Map key 应还原为 Long");
    }

    @Test
    public void nestedMessageIOExceptionPropagatesAsIOException() {
        // 嵌套消息节点不是对象：decodeFrom 抛 IOException，不得被包成裸 RuntimeException
        assertThrows(IOException.class, () -> JsonTranscoder.fromJson(
                "{\"5\":\"not-an-object\"}", Payload.class));
    }

    @Test
    public void nestedCollectionIOExceptionPropagatesAsIOException() {
        assertThrows(IOException.class, () -> JsonTranscoder.fromJson(
                "{\"6\":[\"not-an-object\"]}", Payload.class));
    }

    @Test
    public void nestedMessageStillRoundTrips() throws IOException {
        Payload m = new Payload();
        Nested n = new Nested();
        n.label = "hello";
        m.nested = n;
        Nested child = new Nested();
        child.label = "child";
        m.children = List.of(child);

        Payload back = JsonTranscoder.fromJson(JsonTranscoder.toCompactJson(m), Payload.class);
        assertEquals("hello", back.nested.label);
        assertEquals(1, back.children.size());
        assertEquals("child", back.children.get(0).label);
        assertTrue(JsonTranscoder.toCompactJson(back).contains("\"label\""));
    }
}
