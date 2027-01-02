package com.zifang.util.yaml;

import com.zifang.util.yaml.core.YamlBinder;
import com.zifang.util.yaml.core.YamlBlockParser;
import com.zifang.util.yaml.core.YamlEmitter;
import com.zifang.util.yaml.exception.YamlParseException;

/**
 * YAML 解析器，将 YAML 字符串解析为 Java 对象（YamlMap/YamlArray/标量），
 * 或绑定到目标类型 / 序列化为 YAML 文本。全自研引擎（YamlCore），
 * 零第三方依赖。
 */
public class YamlParser {

    /**
     * 将 YAML 字符串解析为通用对象。
     *
     * @param yamlStr YAML 字符串
     * @return 解析后的对象；空白输入返回 null
     * 空白输入返回 null；开头 UTF-8 BOM 自动剥离；输入含多个文档时抛
     * {@link YamlParseException}（多文档请用 {@link #parseAll}，单文档静默丢弃其余文档属数据丢失）。
     * @throws YamlParseException 如果 YAML 格式非法
     */
    public Object parse(String yamlStr) {
        yamlStr = stripBom(yamlStr);
        if (yamlStr == null || yamlStr.trim().isEmpty()) {
            return null;
        }
        try {
            return YamlBlockParser.parseDocument(yamlStr);
        } catch (YamlParseException e) {
            throw new YamlParseException("Failed to parse YAML: " + e.getMessage(), e);
        }
    }

    private static String stripBom(String s) {
        if (s != null && !s.isEmpty() && s.charAt(0) == (char) 0xFEFF) {
            return s.substring(1);
        }
        return s;
    }

    /**
     * 将 YAML 字符串按文档分隔符（{@code ---}）解析为多个通用对象。
     *
     * @param yamlStr YAML 字符串（可含多个文档）
     * @return 文档解析结果列表；空白输入返回空列表
     * @throws YamlParseException 如果任一 YAML 文档格式非法
     */
    public java.util.List<Object> parseAll(String yamlStr) {
        yamlStr = stripBom(yamlStr);
        if (yamlStr == null || yamlStr.trim().isEmpty()) {
            return new java.util.ArrayList<>();
        }
        try {
            return YamlBlockParser.parseAllDocuments(yamlStr);
        } catch (YamlParseException e) {
            throw new YamlParseException("Failed to parse YAML documents: " + e.getMessage(), e);
        }
    }

    /**
     * 将 YAML 字符串解析为指定类型。
     *
     * @param yamlStr YAML 字符串
     * @param clazz   目标类型
     * @param <T>     泛型类型
     * @return 解析后的对象；空白输入返回 null
     * @throws YamlParseException 如果 YAML 格式非法或无法绑定到目标类型
     */
    public <T> T parse(String yamlStr, Class<T> clazz) {
        if (yamlStr == null || yamlStr.trim().isEmpty()) {
            return null;
        }
        try {
            return YamlBinder.bind(YamlBlockParser.parseDocument(yamlStr), clazz);
        } catch (YamlParseException e) {
            throw new YamlParseException("Failed to parse YAML to " + clazz.getName() + ": " + e.getMessage(), e);
        }
    }

    /**
     * 将对象序列化为 YAML 字符串。
     *
     * @param obj 待序列化的对象
     * @return YAML 字符串
     */
    public String toYaml(Object obj) {
        return YamlEmitter.dump(obj);
    }

    /**
     * 将对象序列化为格式化的 YAML 字符串（与 {@link #toYaml(Object)} 同为块缩进风格）。
     *
     * @param obj 待序列化的对象
     * @return YAML 字符串
     */
    public String toPrettyYaml(Object obj) {
        return YamlEmitter.dump(obj);
    }
}
