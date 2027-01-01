package com.zifang.util.yaml;

import com.zifang.util.yaml.model.YamlMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * YAML 映射 key 转义回归：含冒号、井号、换行与 typed 文本的 key 往返不丢不错。
 */
public class YamlKeyEscapingTest {

    private final YamlParser parser = new YamlParser();

    @Test
    public void mappingKeysWithSpecialCharactersRoundTrip() {
        YamlMap map = new YamlMap();
        map.put("a: b", 1);
        map.put("x#y", 2);
        map.put("line\nbreak", 3);
        map.put("123", 4);
        map.put("true", 5);

        String yaml = parser.toYaml(map);
        YamlMap back = (YamlMap) parser.parse(yaml);
        assertEquals(1, back.get("a: b"), yaml);
        assertEquals(2, back.get("x#y"), yaml);
        assertEquals(3, back.get("line\nbreak"), yaml);
        assertEquals(4, back.get("123"), yaml);
        assertEquals(5, back.get("true"), yaml);
    }
}
