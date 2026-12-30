package com.zifang.util.yaml;

import com.zifang.util.yaml.exception.YamlParseException;
import com.zifang.util.yaml.model.YamlArray;
import com.zifang.util.yaml.model.YamlMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 自研 YAML 解析器锚点/别名/合并键支持测试。 */
public class YamlAnchorTest {

    private final YamlParser parser = new YamlParser();

    @Test
    public void mapAnchorAliasAndShallowMerge() {
        YamlMap root = (YamlMap) parser.parse("""
                defaults: &defaults
                  host: localhost
                  port: 8080
                service:
                  <<: *defaults
                  port: 9090
                copy: *defaults
                """);
        YamlMap defaults = root.getMap("defaults");
        assertEquals("localhost", defaults.get("host"));
        assertEquals(8080, defaults.get("port"));
        YamlMap service = root.getMap("service");
        assertEquals("localhost", service.get("host"));
        assertEquals(9090, service.get("port"));
        assertFalse(service.containsKey("<<"));
        YamlMap copy = root.getMap("copy");
        assertEquals(defaults, copy);
    }

    @Test
    public void mergeListPriorityAndExplicitOverride() {
        YamlMap root = (YamlMap) parser.parse("""
                a: &a {x: 1, y: 2}
                b: &b {y: 20, z: 3}
                merged:
                  <<: [*a, *b]
                  z: 30
                """);
        YamlMap merged = root.getMap("merged");
        assertEquals(1, merged.get("x"));
        assertEquals(2, merged.get("y"), "先列出的合并源优先");
        assertEquals(30, merged.get("z"), "显式键覆盖合并值");
    }

    @Test
    public void explicitKeyBeforeMergeKeepsExplicitValue() {
        YamlMap root = (YamlMap) parser.parse("""
                base: &base
                  port: 80
                  host: local
                svc:
                  port: 443
                  <<: *base
                """);
        YamlMap svc = root.getMap("svc");
        assertEquals(443, svc.get("port"));
        assertEquals("local", svc.get("host"));
    }

    @Test
    public void anchorOnScalarBlockScalarAndFlowCollection() {
        YamlMap root = (YamlMap) parser.parse("""
                num: &n 42
                same: *n
                text: &t |
                  line1
                  line2
                textCopy: *t
                flow: {inner: &inner {k: v}, duplicate: *inner}
                """);
        assertEquals(42, root.get("same"));
        assertEquals("line1\nline2\n", root.get("textCopy"));
        YamlMap flow = root.getMap("flow");
        assertEquals("v", flow.getMap("inner").get("k"));
        assertEquals(flow.getMap("inner"), flow.getMap("duplicate"));
    }

    @Test
    public void anchorsInBlockAndFlowSequences() {
        YamlMap root = (YamlMap) parser.parse("""
                first:
                  - &item
                    name: one
                    tags: &tags [a, b]
                  - *item
                second:
                  - &scalar hello
                  - *scalar
                third: [*tags, *tags]
                """);
        YamlArray first = root.getArray("first");
        assertEquals(2, first.size());
        assertEquals("one", first.getMap(0).get("name"));
        assertEquals(first.getMap(0), first.getMap(1));
        YamlArray second = root.getArray("second");
        assertEquals("hello", second.get(0));
        assertEquals("hello", second.get(1));
        YamlArray third = root.getArray("third");
        assertEquals(2, third.size());
        assertEquals("a", third.getArray(0).get(0));
        assertEquals("b", third.getArray(1).get(1));
    }

    @Test
    public void nestedAnchorsAndMergeSourceAlias() {
        YamlMap root = (YamlMap) parser.parse("""
                base: &base
                  child: &child
                    value: 7
                aliasChild: *child
                parent:
                  <<: *base
                  extra: true
                """);
        assertEquals(7, root.getMap("aliasChild").get("value"));
        YamlMap parent = root.getMap("parent");
        assertEquals(7, parent.getMap("child").get("value"));
        assertEquals(Boolean.TRUE, parent.get("extra"));
    }

    @Test
    public void undefinedAliasAndInvalidMergeFailLoudly() {
        YamlParseException missing = assertThrows(YamlParseException.class,
                () -> parser.parse("a: *missing"));
        assertTrue(missing.getMessage().contains("未定义的 YAML 别名"), missing.getMessage());
        assertTrue(missing.getMessage().contains("missing"), missing.getMessage());

        YamlParseException missingFlow = assertThrows(YamlParseException.class,
                () -> parser.parse("a: [*missing]"));
        assertTrue(missingFlow.getMessage().contains("未定义的 YAML 别名"), missingFlow.getMessage());

        YamlParseException badMerge = assertThrows(YamlParseException.class,
                () -> parser.parse("a: &a 1\nb:\n  <<: *a"));
        assertTrue(badMerge.getMessage().contains("合并键"), badMerge.getMessage());

        YamlParseException badFlowMerge = assertThrows(YamlParseException.class,
                () -> parser.parse("b: {<<: [1, 2]}"));
        assertTrue(badFlowMerge.getMessage().contains("合并键"), badFlowMerge.getMessage());
    }

    @Test
    public void anchorWithNullValueCanBeAliased() {
        YamlMap root = (YamlMap) parser.parse("""
                empty: &e
                copy: *e
                after: 1
                """);
        assertTrue(root.containsKey("empty"));
        assertNull(root.get("empty"));
        assertTrue(root.containsKey("copy"));
        assertNull(root.get("copy"));
        assertEquals(1, root.get("after"));
    }
}
