package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.FieldType;
import com.zifang.util.serialize.annotation.ZField;
import com.zifang.util.serialize.annotation.ZMessage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审计回归：泛型实参为嵌套泛型/通配符时不再 ClassCastException；
 * 原始 List/Map 字段被识别为集合/Map 字段且能正常写出，不再按标量类型失败。
 */
public class SchemaRegistryAuditTest {

    @ZMessage(id = 702, name = "audit.NestedGenerics")
    public static class NestedGenerics {
        @ZField(id = 1, type = FieldType.LENGTH_DELIMITED)
        public List<List<String>> matrix;

        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public Map<String, List<Integer>> grouped;

        @ZField(id = 3, type = FieldType.LENGTH_DELIMITED)
        public List<? extends Number> wild;

        public NestedGenerics() {
        }
    }

    @ZMessage(id = 703, name = "audit.RawCollections")
    public static class RawCollections {
        @SuppressWarnings("rawtypes")
        @ZField(id = 1, type = FieldType.LENGTH_DELIMITED)
        public List tags;

        @SuppressWarnings("rawtypes")
        @ZField(id = 2, type = FieldType.VARINT)
        public List numbers;

        @SuppressWarnings("rawtypes")
        @ZField(id = 3, type = FieldType.LENGTH_DELIMITED)
        public Map attrs;

        public RawCollections() {
        }
    }

    @Test
    public void nestedGenericTypeArgumentsDoNotThrowClassCast() {
        SchemaRegistry.invalidate();
        SchemaRegistry.SchemaDescriptor schema = SchemaRegistry.get(NestedGenerics.class);

        SchemaRegistry.FieldDescriptor matrix = schema.getFieldsByName().get("matrix");
        assertTrue(matrix.isCollection());
        assertEquals(List.class, matrix.getElementType());

        SchemaRegistry.FieldDescriptor grouped = schema.getFieldsByName().get("grouped");
        assertTrue(grouped.isMap());
        assertEquals(String.class, grouped.getKeyType());
        assertEquals(List.class, grouped.getElementType());

        SchemaRegistry.FieldDescriptor wild = schema.getFieldsByName().get("wild");
        assertTrue(wild.isCollection());
        assertEquals(Number.class, wild.getElementType());
    }

    @Test
    public void rawListAndMapFieldsAreRecognizedAsCollections() {
        SchemaRegistry.invalidate();
        SchemaRegistry.SchemaDescriptor schema = SchemaRegistry.get(RawCollections.class);

        SchemaRegistry.FieldDescriptor tags = schema.getFieldsByName().get("tags");
        assertTrue(tags.isCollection(), "原始 List 必须被识别为集合字段");
        assertNull(tags.getElementType(), "原始类型没有泛型元素类型");

        SchemaRegistry.FieldDescriptor numbers = schema.getFieldsByName().get("numbers");
        assertTrue(numbers.isCollection());

        SchemaRegistry.FieldDescriptor attrs = schema.getFieldsByName().get("attrs");
        assertTrue(attrs.isMap(), "原始 Map 必须被识别为 Map 字段");
        assertNull(attrs.getElementType());
    }

    @Test
    public void rawListFieldCanBeSerialized() throws IOException {
        RawCollections msg = new RawCollections();
        List<Object> tags = new ArrayList<>();
        tags.add("a");
        tags.add("b");
        msg.tags = tags;
        List<Object> numbers = new ArrayList<>();
        numbers.add(1);
        numbers.add(2);
        msg.numbers = numbers;
        Map<Object, Object> attrs = new LinkedHashMap<>();
        attrs.put("k", "v");
        msg.attrs = attrs;

        byte[] bytes = ZSerializer.INSTANCE.toBytes(msg);
        assertNotNull(bytes);
        assertTrue(bytes.length > 0, "原始 List/Map 字段应能写出字节");
    }
}
