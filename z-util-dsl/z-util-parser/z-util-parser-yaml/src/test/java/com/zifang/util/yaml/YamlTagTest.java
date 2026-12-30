package com.zifang.util.yaml;

import com.zifang.util.yaml.exception.YamlParseException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class YamlTagTest {

    @Test
    void coreScalarTagsCoerceValues() {
        Map<String, Object> root = (Map<String, Object>) YamlUtil.parse(
                "s: !!str 123\n"
                        + "i: !!int \"42\"\n"
                        + "f: !!float 3\n"
                        + "b: !!bool true\n"
                        + "n: !!null anything\n");
        assertEquals("123", root.get("s"));
        assertEquals(42, root.get("i"));
        assertEquals(3.0d, root.get("f"));
        assertEquals(Boolean.TRUE, root.get("b"));
        assertNull(root.get("n"));
    }

    @Test
    void taggedQuotedAndFlowValuesWork() {
        Object parsed = YamlUtil.parse(
                "s: !!str \"a: b\"\n"
                        + "list: !!seq [!!int 1, !!str 2, !custom hello]\n"
                        + "map: !!map {k: !!float 1.5}\n");
        Map<String, Object> root = (Map<String, Object>) parsed;
        assertEquals("a: b", root.get("s"));
        List<Object> list = (List<Object>) root.get("list");
        assertEquals(1, list.get(0));
        assertEquals("2", list.get(1));
        assertEquals("hello", list.get(2));
        Map<String, Object> map = (Map<String, Object>) root.get("map");
        assertEquals(1.5d, map.get("k"));
    }

    @Test
    void sequenceItemAndBlockScalarTagsWork() {
        Map<String, Object> root = (Map<String, Object>) YamlUtil.parse(
                "items:\n"
                        + "  - !!int 7\n"
                        + "  - !!str 8\n"
                        + "  - !env prod\n"
                        + "text: !!str |\n"
                        + "  line1\n"
                        + "  line2\n");
        List<Object> items = (List<Object>) root.get("items");
        assertEquals(7, items.get(0));
        assertEquals("8", items.get(1));
        assertEquals("prod", items.get(2));
        assertEquals("line1\nline2\n", root.get("text"));
    }

    @Test
    void tagOnBlockValueFollowedByChildBlock() {
        Map<String, Object> root = (Map<String, Object>) YamlUtil.parse(
                "seq: !!seq\n"
                        + "  - 1\n"
                        + "  - 2\n"
                        + "map: !!map\n"
                        + "  a: 1\n");
        assertEquals(2, ((List<?>) root.get("seq")).size());
        assertEquals(1, ((Map<?, ?>) root.get("map")).get("a"));
    }

    @Test
    void fullUriTagAndTaggedKeyWork() {
        Map<String, Object> root = (Map<String, Object>) YamlUtil.parse(
                "!!str 1: v\n"
                        + "x: !<tag:yaml.org,2002:str> 99\n"
                        + "y: !<custom:foo> bar\n");
        assertEquals("v", root.get("1"));
        assertEquals("99", root.get("x"));
        assertEquals("bar", root.get("y"));
    }

    @Test
    void invalidCoreTagValuesFailLoud() {
        assertThrows(YamlParseException.class, () -> YamlUtil.parse("a: !!int abc\n"));
        assertThrows(YamlParseException.class, () -> YamlUtil.parse("a: !!bool yes\n"));
        assertThrows(YamlParseException.class, () -> YamlUtil.parse("a: !!seq 1\n"));
        assertThrows(YamlParseException.class, () -> YamlUtil.parse("a: !!map [1]\n"));
    }

    @Test
    void floatSpecialValuesAreSupported() {
        Map<String, Object> root = (Map<String, Object>) YamlUtil.parse(
                "pos: !!float .inf\nneg: !!float -.inf\nnan: !!float .nan\n");
        assertEquals(Double.POSITIVE_INFINITY, root.get("pos"));
        assertEquals(Double.NEGATIVE_INFINITY, root.get("neg"));
        assertInstanceOf(Double.class, root.get("nan"));
    }
}
