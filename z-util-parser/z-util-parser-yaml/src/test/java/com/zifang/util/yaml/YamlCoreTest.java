package com.zifang.util.yaml;

import com.zifang.util.yaml.model.YamlArray;
import com.zifang.util.yaml.exception.YamlParseException;
import com.zifang.util.yaml.model.YamlMap;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 自研 YAML 引擎（yaml.core）专项测试：缩进块、行内集合、块标量、
 * 引号转义、注释、文档分隔、类型判定、往返一致性与 Bean 绑定。
 */
public class YamlCoreTest {

    private final YamlParser parser = new YamlParser();

    // ---------- 结构 ----------

    @Test
    public void nestedSequenceInMap() {
        Object result = parser.parse("matrix:\n  - - 1\n    - 2\n  - - 3\n    - 4");
        YamlMap root = (YamlMap) result;
        YamlArray matrix = root.getArray("matrix");
        assertEquals(2, matrix.size());
        assertEquals(1, ((YamlArray) matrix.get(0)).get(0));
        assertEquals(4, ((YamlArray) matrix.get(1)).get(1));
    }

    @Test
    public void flowCollections() {
        Object result = parser.parse("map: {a: 1, b: two}\nlist: [x, 2, true]");
        YamlMap root = (YamlMap) result;
        YamlMap map = root.getMap("map");
        assertEquals(1, map.get("a"));
        assertEquals("two", map.get("b"));
        YamlArray list = root.getArray("list");
        assertEquals("x", list.get(0));
        assertEquals(2, list.get(1));
        assertEquals(Boolean.TRUE, list.get(2));
    }

    @Test
    public void literalBlockScalar() {
        Object result = parser.parse("script: |\n  line one\n  line two\nafter: 1");
        YamlMap root = (YamlMap) result;
        assertEquals("line one\nline two\n", root.get("script"));
        assertEquals(1, root.get("after"));
    }

    @Test
    public void literalBlockStripAndFolded() {
        Object result = parser.parse("a: |-\n  x\n  y\nb: >-\n  p\n  q");
        YamlMap root = (YamlMap) result;
        assertEquals("x\ny", root.get("a"));
        assertEquals("p q", root.get("b"));
    }

    @Test
    public void quotedStringsAndEscapes() {
        Object result = parser.parse("double: \"line\\nbreak\"\nsingle: 'it''s'\nplain: not:number");
        YamlMap root = (YamlMap) result;
        assertEquals("line\nbreak", root.get("double"));
        assertEquals("it's", root.get("single"));
        // 无空格冒号是 plain 标量的一部分
        assertEquals("not:number", root.get("plain"));
    }

    @Test
    public void trailingComments() {
        Object result = parser.parse("# 整行注释\nname: test # 行尾注释\nurl: http://a#b");
        YamlMap root = (YamlMap) result;
        assertEquals("test", root.get("name"));
        assertEquals("http://a#b", root.get("url"));
    }

    @Test
    public void multiDocumentInputFailsLoudOnSingleDocEntry() {
        // 2027-01-01 口径变更：多文档喂给单文档 parse() 从「静默丢第二篇」改为响亮报错
        // （静默丢弃 = 调用方以为全文已解析的数据丢失事故）
        YamlParseException e = assertThrows(YamlParseException.class,
                () -> parser.parse("first: 1\n---\nsecond: 2"));
        assertTrue(e.getMessage().contains("多个 YAML 文档"), e.getMessage());
        assertTrue(e.getMessage().contains("parseAll"), e.getMessage());
        // 多文档走 parseAll 两篇都拿得到
        java.util.List<Object> docs = parser.parseAll("first: 1\n---\nsecond: 2");
        assertEquals(2, docs.size());
        assertEquals(1, ((YamlMap) docs.get(0)).get("first"));
        assertEquals(2, ((YamlMap) docs.get(1)).get("second"));
    }

    @Test
    public void leadingDocumentMarker() {
        Object result = parser.parse("---\nname: doc");
        YamlMap root = (YamlMap) result;
        assertEquals("doc", root.get("name"));
    }

    @Test
    public void emptyCollections() {
        Object result = parser.parse("m: {}\nl: []");
        YamlMap root = (YamlMap) result;
        assertTrue(root.getMap("m").isEmpty());
        assertTrue(root.getArray("l").isEmpty());
    }

    // ---------- 类型 ----------

    @Test
    public void numberTypes() {
        assertEquals(Integer.valueOf(42), parser.parse("42"));
        assertEquals(Long.valueOf(9999999999L), parser.parse("9999999999"));
        assertEquals(Double.valueOf(-3.5), parser.parse("-3.5"));
        assertEquals(Integer.valueOf(255), parser.parse("0xff"));
        assertNull(parser.parse("~"));
        assertEquals("~literal", parser.parse("'~literal'"));
    }

    @Test
    public void typedStringsStayTypedOnDump() {
        // 字符串内容长得像标量时，dump 必须加引号，否则读回变类型
        YamlMap map = new YamlMap();
        map.put("version", "1.0");
        map.put("flag", "true");
        String yaml = parser.toYaml(map);
        assertTrue(yaml.contains("\"1.0\"") || yaml.contains("'1.0'"));
        assertTrue(yaml.contains("\"true\"") || yaml.contains("'true'"));

        YamlMap round = (YamlMap) parser.parse(yaml);
        assertEquals("1.0", round.get("version"));
        assertEquals("true", round.get("flag"));
    }

    // ---------- 往返 ----------

    @Test
    public void roundtripStability() {
        String yaml = "name: zifang\nscores:\n  - 90\n  - 85\nmeta:\n  tags:\n    - a\n    - b\n  depth: 3";
        YamlMap parsed = (YamlMap) parser.parse(yaml);
        String dumped = parser.toYaml(parsed);
        YamlMap reparsed = (YamlMap) parser.parse(dumped);
        assertEquals(parsed, reparsed);
    }

    @Test
    public void plainJavaCollectionsDump() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("list", java.util.Arrays.asList("a", "b"));
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("k", 1);
        root.put("map", inner);
        String yaml = parser.toYaml(root);
        YamlMap back = (YamlMap) parser.parse(yaml);
        assertEquals("a", back.getArray("list").get(0));
        assertEquals(1, back.getMap("map").get("k"));
    }

    // ---------- Bean 绑定 ----------

    public static class Server {
        private String host;
        private int port;
        private boolean ssl;
        private List<String> tags;
        private Disk disk;

        public String getHost() { return host; }
        public void setHost(String host) { this.host = host; }
        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public boolean isSsl() { return ssl; }
        public void setSsl(boolean ssl) { this.ssl = ssl; }
        public List<String> getTags() { return tags; }
        public void setTags(List<String> tags) { this.tags = tags; }
        public Disk getDisk() { return disk; }
        public void setDisk(Disk disk) { this.disk = disk; }
    }

    public static class Disk {
        private String type;
        private long size;

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public long getSize() { return size; }
        public void setSize(long size) { this.size = size; }
    }

    private static final String SERVER_YAML =
            "host: db.local\nport: \"5432\"\nssl: true\ntags:\n  - primary\n  - hot\ndisk:\n  type: ssd\n  size: 512\nunknown: skipped";

    @Test
    public void beanBindingWithCoercion() {
        Server server = parser.parse(SERVER_YAML, Server.class);
        assertEquals("db.local", server.getHost());
        assertEquals(5432, server.getPort());
        assertTrue(server.isSsl());
        assertEquals(2, server.getTags().size());
        assertEquals("hot", server.getTags().get(1));
        assertEquals("ssd", server.getDisk().getType());
        assertEquals(512L, server.getDisk().getSize());
    }

    @Test
    public void beanDumpAndRoundtrip() {
        Server server = parser.parse(SERVER_YAML, Server.class);
        String yaml = parser.toYaml(server);
        assertTrue(yaml.contains("host: db.local"));
        Server back = parser.parse(yaml, Server.class);
        assertEquals(server.getHost(), back.getHost());
        assertEquals(server.getPort(), back.getPort());
        assertTrue(back.isSsl());
        assertEquals(512L, back.getDisk().getSize());
    }

    @Test
    public void mapCastYamlMap() {
        // YamlMap 实现了 Map 接口，parse(yaml, Map.class) 直接可用
        Map<String, Object> map = parser.parse("a: 1", Map.class);
        assertEquals(1, map.get("a"));
    }
}
