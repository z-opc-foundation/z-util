package com.zifang.util.json.schema;

import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.model.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON Schema 子集（draft-07 语义）的不可变载体，可从 JSON 文本或 Map 构造。
 *
 * <p>只包含结构/参数校验关键字：type、required、properties、additionalProperties、
 * items、enum、const、minLength/maxLength、pattern、minimum/maximum、
 * exclusiveMinimum/exclusiveMaximum、minItems/maxItems。不处理远程 $ref、format、
 * 组合关键字；title/description/$schema 等注解关键字被忽略。</p>
 */
public final class JsonSchema {

    private final Map<String, Object> root;

    private JsonSchema(Map<String, Object> root) {
        this.root = Collections.unmodifiableMap(root);
    }

    /** 从 JSON 文本解析 schema（必须是对象）。 */
    public static JsonSchema parse(String schemaJson) {
        if (schemaJson == null || schemaJson.trim().isEmpty()) {
            throw new IllegalArgumentException("schema JSON must not be blank");
        }
        Object parsed;
        try {
            parsed = JsonUtil.parse(schemaJson);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid schema JSON: " + e.getMessage(), e);
        }
        if (!(parsed instanceof JsonObject)) {
            throw new IllegalArgumentException("schema root must be a JSON object");
        }
        return of(JsonUtil.toPlainValue(parsed));
    }

    /** 从 Map/JsonObject 构造 schema。 */
    public static JsonSchema of(Object schema) {
        Object plain = JsonUtil.toPlainValue(schema);
        if (!(plain instanceof Map)) {
            throw new IllegalArgumentException("schema root must be an object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) plain);
        JsonSchemaValidator.validateSchema(copy);
        return new JsonSchema(copy);
    }

    /** 校验实例（Map/List/标量或 JsonObject/JsonArray）。 */
    public SchemaValidationResult validate(Object instance) {
        return JsonSchemaValidator.validate(this, instance);
    }

    /** 校验 JSON 文本实例。 */
    public SchemaValidationResult validateJson(String instanceJson) {
        return JsonSchemaValidator.validateJson(this, instanceJson);
    }

    Map<String, Object> root() {
        return root;
    }
}
