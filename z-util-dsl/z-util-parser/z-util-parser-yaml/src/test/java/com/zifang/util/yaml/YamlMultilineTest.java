package com.zifang.util.yaml;

import com.zifang.util.yaml.exception.YamlParseException;
import com.zifang.util.yaml.model.YamlArray;
import com.zifang.util.yaml.model.YamlMap;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 多行标量 / 多行流式集合 / 多文档解析测试。 */
public class YamlMultilineTest {

    private final YamlParser parser = new YamlParser();

    @Test
    public void multilinePlainScalarInMappingAndSequence() {
        YamlMap root = (YamlMap) parser.parse("""
                desc: first line
                  second line
                  third line
                key: 42
                items:
                  - one
                    two
                  - three
                """);
        assertEquals("first line second line third line", root.get("desc"));
        assertEquals(42, root.get("key"));
        YamlArray items = root.getArray("items");
        assertEquals("one two", items.get(0));
        assertEquals("three", items.get(1));
    }

    @Test
    public void multilineFlowCollections() {
        YamlMap root = (YamlMap) parser.parse("""
                map: {
                  a: 1,
                  b: [x,
                    y]
                }
                list: [
                  "one, two",
                  three
                ]
                """);
        YamlMap map = root.getMap("map");
        assertEquals(1, map.get("a"));
        assertEquals("x", map.getArray("b").get(0));
        assertEquals("y", map.getArray("b").get(1));
        YamlArray list = root.getArray("list");
        assertEquals("one, two", list.get(0));
        assertEquals("three", list.get(1));
    }

    @Test
    public void unterminatedFlowFailsLoudly() {
        assertThrows(YamlParseException.class, () -> parser.parse("map: {a: 1\nnext: 2"));
    }

    @Test
    public void parseAllReturnsEachDocument() {
        List<Object> docs = parser.parseAll("""
                ---
                a: 1
                ---
                - x
                - y
                ---
                # 纯注释文档
                ---
                scalar
                ...
                """);
        assertEquals(3, docs.size());
        assertEquals(1, ((YamlMap) docs.get(0)).get("a"));
        assertEquals("y", ((YamlArray) docs.get(1)).get(1));
        assertEquals("scalar", docs.get(2));
    }

    @Test
    public void parseAllEmptyAndSingleDocument() {
        assertTrue(parser.parseAll("  ").isEmpty());
        List<Object> one = parser.parseAll("name: zifang");
        assertEquals(1, one.size());
        assertEquals("zifang", ((YamlMap) one.get(0)).get("name"));
        assertEquals(1, YamlUtil.parseAll("k: v").size());
    }

    @Test
    public void blockScalarKeepsBlankAndHashLines() {
        YamlMap root = (YamlMap) parser.parse("""
                script: |
                  line1

                  # not a comment
                  line3
                after: 1
                """);
        assertEquals("line1\n\n# not a comment\nline3\n", root.get("script"));
        assertEquals(1, root.get("after"));
    }

    @Test
    public void blockScalarChompingKeepAndStrip() {
        YamlMap root = (YamlMap) parser.parse("""
                keep: |+
                  x

                strip: |-
                  y
                """);
        assertEquals("x\n\n", root.get("keep"));
        assertEquals("y", root.get("strip"));
    }

    @Test
    public void indentedDocMarkerInsideBlockScalarIsContent() {
        YamlMap root = (YamlMap) parser.parse("script: |\n  ---\n  echo hi\nafter: 1");
        assertEquals("---\necho hi\n", root.get("script"));
        assertEquals(1, root.get("after"));
    }
}
