package com.zifang.util.json.schema;

import com.zifang.util.json.JsonUtil;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 轻量 JSON Schema 校验器（纯 JDK、零第三方依赖），覆盖跨仓 API 契约、配置文件与脚本入参常用约束。
 */
public final class JsonSchemaValidator {

    private static final Set<String> TYPES = new HashSet<>(Arrays.asList(
            "object", "array", "string", "number", "integer", "boolean", "null"));

    private JsonSchemaValidator() {
    }

    public static SchemaValidationResult validate(JsonSchema schema, Object instance) {
        if (schema == null) {
            throw new IllegalArgumentException("schema must not be null");
        }
        List<SchemaViolation> violations = new ArrayList<>();
        validateNode(schema.root(), JsonUtil.toPlainValue(instance), "$", violations);
        return SchemaValidationResult.of(violations);
    }

    public static SchemaValidationResult validate(String schemaJson, String instanceJson) {
        return validate(JsonSchema.parse(schemaJson), parseInstance(instanceJson));
    }

    public static SchemaValidationResult validateJson(JsonSchema schema, String instanceJson) {
        return validate(schema, parseInstance(instanceJson));
    }

    private static Object parseInstance(String instanceJson) {
        if (instanceJson == null || instanceJson.trim().isEmpty()) {
            throw new IllegalArgumentException("instance JSON must not be blank");
        }
        try {
            return JsonUtil.toPlainValue(JsonUtil.parse(instanceJson));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid instance JSON: " + e.getMessage(), e);
        }
    }

    /** 构造 schema 时即校验关键字结构，避免非法 schema 拖到某个实例类型上才暴露。 */
    static void validateSchema(Map<?, ?> schema) {
        if (schema.containsKey("type")) {
            parseTypes(schema.get("type"));
        }
        if (schema.containsKey("enum")) {
            asList(schema.get("enum"), "enum", "$");
        }
        if (schema.containsKey("minLength")) {
            nonNegativeInt(schema.get("minLength"), "minLength", "$");
        }
        if (schema.containsKey("maxLength")) {
            nonNegativeInt(schema.get("maxLength"), "maxLength", "$");
        }
        if (schema.containsKey("minItems")) {
            nonNegativeInt(schema.get("minItems"), "minItems", "$");
        }
        if (schema.containsKey("maxItems")) {
            nonNegativeInt(schema.get("maxItems"), "maxItems", "$");
        }
        for (String kw : new String[]{"minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum"}) {
            if (schema.containsKey(kw)) {
                requireNumber(schema.get(kw), kw, "$");
            }
        }
        if (schema.containsKey("pattern")) {
            Object p = schema.get("pattern");
            if (!(p instanceof String)) {
                throw new IllegalArgumentException("schema pattern at $ must be a string");
            }
            try {
                Pattern.compile((String) p);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("invalid pattern at $: " + p, e);
            }
        }
        if (schema.containsKey("required")) {
            for (Object req : asList(schema.get("required"), "required", "$")) {
                if (!(req instanceof String)) {
                    throw new IllegalArgumentException("required entries at $ must be strings");
                }
            }
        }
        if (schema.containsKey("properties")) {
            Object p = schema.get("properties");
            if (!(p instanceof Map)) {
                throw new IllegalArgumentException("schema properties at $ must be an object");
            }
            for (Map.Entry<?, ?> e : ((Map<?, ?>) p).entrySet()) {
                if (!(e.getValue() instanceof Map)) {
                    throw new IllegalArgumentException(
                            "schema properties." + e.getKey() + " must be an object");
                }
                validateSchema((Map<?, ?>) e.getValue());
            }
        }
        if (schema.containsKey("additionalProperties")) {
            Object extra = schema.get("additionalProperties");
            if (extra instanceof Map) {
                validateSchema((Map<?, ?>) extra);
            } else if (!(extra instanceof Boolean)) {
                throw new IllegalArgumentException(
                        "additionalProperties at $ must be boolean or object");
            }
        }
        if (schema.containsKey("items")) {
            Object items = schema.get("items");
            if (items instanceof Map) {
                validateSchema((Map<?, ?>) items);
            } else if (items instanceof List) {
                for (Object item : (List<?>) items) {
                    if (!(item instanceof Map)) {
                        throw new IllegalArgumentException("items tuple entries must be objects");
                    }
                    validateSchema((Map<?, ?>) item);
                }
            } else {
                throw new IllegalArgumentException("items at $ must be object or array");
            }
        }
    }

    private static void validateNode(Object schemaNode, Object value, String path,
                                     List<SchemaViolation> out) {
        Map<?, ?> schema = asSchema(schemaNode, path);

        Object type = schema.get("type");
        if (type != null) {
            List<String> allowed = parseTypes(type);
            if (!matchesAnyType(value, allowed)) {
                out.add(new SchemaViolation(path, "type",
                        "类型不匹配: 期望 " + String.join("|", allowed) + "，实际 " + actualType(value)));
                return;
            }
        }

        if (schema.containsKey("enum")) {
            List<?> values = asList(schema.get("enum"), "enum", path);
            boolean matched = false;
            for (Object candidate : values) {
                if (jsonEquals(value, candidate)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                out.add(new SchemaViolation(path, "enum", "值不在枚举范围内: " + value));
            }
        }
        if (schema.containsKey("const") && !jsonEquals(value, schema.get("const"))) {
            out.add(new SchemaViolation(path, "const", "值必须等于常量: " + schema.get("const")));
        }

        if (value == null) {
            return;
        }
        if (value instanceof String) {
            validateString(schema, (String) value, path, out);
        } else if (value instanceof Number) {
            validateNumber(schema, (Number) value, path, out);
        } else if (value instanceof Map) {
            validateObject(schema, (Map<?, ?>) value, path, out);
        } else if (value instanceof List) {
            validateArray(schema, (List<?>) value, path, out);
        }
    }

    private static void validateString(Map<?, ?> schema, String value, String path,
                                       List<SchemaViolation> out) {
        int length = value.codePointCount(0, value.length());
        if (schema.containsKey("minLength")) {
            int min = nonNegativeInt(schema.get("minLength"), "minLength", path);
            if (length < min) {
                out.add(new SchemaViolation(path, "minLength",
                        "字符串长度 " + length + " 小于最小值 " + min));
            }
        }
        if (schema.containsKey("maxLength")) {
            int max = nonNegativeInt(schema.get("maxLength"), "maxLength", path);
            if (length > max) {
                out.add(new SchemaViolation(path, "maxLength",
                        "字符串长度 " + length + " 大于最大值 " + max));
            }
        }
        if (schema.containsKey("pattern")) {
            Object p = schema.get("pattern");
            if (!(p instanceof String)) {
                throw new IllegalArgumentException("schema pattern at " + path + " must be a string");
            }
            Pattern pattern;
            try {
                pattern = Pattern.compile((String) p);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("invalid pattern at " + path + ": " + p, e);
            }
            if (!pattern.matcher(value).find()) {
                out.add(new SchemaViolation(path, "pattern", "字符串不匹配模式: " + p));
            }
        }
    }

    private static void validateNumber(Map<?, ?> schema, Number value, String path,
                                       List<SchemaViolation> out) {
        if (schema.containsKey("minimum")) {
            Number min = requireNumber(schema.get("minimum"), "minimum", path);
            if (compareNumbers(value, min) < 0) {
                out.add(new SchemaViolation(path, "minimum", "数值 " + value + " 小于最小值 " + min));
            }
        }
        if (schema.containsKey("maximum")) {
            Number max = requireNumber(schema.get("maximum"), "maximum", path);
            if (compareNumbers(value, max) > 0) {
                out.add(new SchemaViolation(path, "maximum", "数值 " + value + " 大于最大值 " + max));
            }
        }
        if (schema.containsKey("exclusiveMinimum")) {
            Number min = requireNumber(schema.get("exclusiveMinimum"), "exclusiveMinimum", path);
            if (compareNumbers(value, min) <= 0) {
                out.add(new SchemaViolation(path, "exclusiveMinimum",
                        "数值 " + value + " 必须大于 " + min));
            }
        }
        if (schema.containsKey("exclusiveMaximum")) {
            Number max = requireNumber(schema.get("exclusiveMaximum"), "exclusiveMaximum", path);
            if (compareNumbers(value, max) >= 0) {
                out.add(new SchemaViolation(path, "exclusiveMaximum",
                        "数值 " + value + " 必须小于 " + max));
            }
        }
    }

    private static void validateObject(Map<?, ?> schema, Map<?, ?> value, String path,
                                       List<SchemaViolation> out) {
        Map<String, Object> properties = new LinkedHashMap<>();
        if (schema.containsKey("properties")) {
            Object p = schema.get("properties");
            if (!(p instanceof Map)) {
                throw new IllegalArgumentException("schema properties at " + path + " must be an object");
            }
            for (Map.Entry<?, ?> e : ((Map<?, ?>) p).entrySet()) {
                properties.put(String.valueOf(e.getKey()), e.getValue());
            }
        }
        if (schema.containsKey("required")) {
            for (Object req : asList(schema.get("required"), "required", path)) {
                if (!(req instanceof String)) {
                    throw new IllegalArgumentException("required entries at " + path + " must be strings");
                }
                if (!value.containsKey(req)) {
                    out.add(new SchemaViolation(childPath(path, (String) req), "required",
                            "缺少必填字段: " + req));
                }
            }
        }
        for (Map.Entry<?, ?> e : value.entrySet()) {
            String key = String.valueOf(e.getKey());
            String child = childPath(path, key);
            if (properties.containsKey(key)) {
                validateNode(properties.get(key), e.getValue(), child, out);
                continue;
            }
            Object extra = schema.get("additionalProperties");
            if (extra instanceof Boolean) {
                if (!((Boolean) extra)) {
                    out.add(new SchemaViolation(child, "additionalProperties",
                            "不允许的附加字段: " + key));
                }
            } else if (extra instanceof Map) {
                validateNode(extra, e.getValue(), child, out);
            } else if (extra != null) {
                throw new IllegalArgumentException(
                        "additionalProperties at " + path + " must be boolean or object");
            }
        }
    }

    private static void validateArray(Map<?, ?> schema, List<?> value, String path,
                                      List<SchemaViolation> out) {
        if (schema.containsKey("minItems")) {
            int min = nonNegativeInt(schema.get("minItems"), "minItems", path);
            if (value.size() < min) {
                out.add(new SchemaViolation(path, "minItems",
                        "数组长度 " + value.size() + " 小于最小值 " + min));
            }
        }
        if (schema.containsKey("maxItems")) {
            int max = nonNegativeInt(schema.get("maxItems"), "maxItems", path);
            if (value.size() > max) {
                out.add(new SchemaViolation(path, "maxItems",
                        "数组长度 " + value.size() + " 大于最大值 " + max));
            }
        }
        if (schema.containsKey("items")) {
            Object items = schema.get("items");
            if (items instanceof Map) {
                for (int i = 0; i < value.size(); i++) {
                    validateNode(items, value.get(i), path + "[" + i + "]", out);
                }
            } else if (items instanceof List) {
                List<?> tuple = (List<?>) items;
                for (int i = 0; i < Math.min(tuple.size(), value.size()); i++) {
                    validateNode(tuple.get(i), value.get(i), path + "[" + i + "]", out);
                }
            } else {
                throw new IllegalArgumentException("items at " + path + " must be object or array");
            }
        }
    }

    private static Map<?, ?> asSchema(Object node, String path) {
        Object plain = JsonUtil.toPlainValue(node);
        if (!(plain instanceof Map)) {
            throw new IllegalArgumentException("schema node at " + path + " must be an object");
        }
        return (Map<?, ?>) plain;
    }

    private static List<String> parseTypes(Object type) {
        if (type instanceof String) {
            validateTypeName((String) type);
            return Arrays.asList((String) type);
        }
        if (type instanceof List) {
            List<String> result = new ArrayList<>();
            for (Object t : (List<?>) type) {
                if (!(t instanceof String)) {
                    throw new IllegalArgumentException("schema type entries must be strings");
                }
                validateTypeName((String) t);
                result.add((String) t);
            }
            if (result.isEmpty()) {
                throw new IllegalArgumentException("schema type array must not be empty");
            }
            return result;
        }
        throw new IllegalArgumentException("schema type must be string or array");
    }

    private static void validateTypeName(String name) {
        if (!TYPES.contains(name)) {
            throw new IllegalArgumentException("Unknown JSON Schema type: " + name);
        }
    }

    private static boolean matchesAnyType(Object value, List<String> types) {
        for (String t : types) {
            if (matchesType(value, t)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesType(Object value, String type) {
        switch (type) {
            case "null":
                return value == null;
            case "object":
                return value instanceof Map;
            case "array":
                return value instanceof List;
            case "string":
                return value instanceof String;
            case "boolean":
                return value instanceof Boolean;
            case "number":
                return value instanceof Number;
            case "integer":
                return value instanceof Number && isInteger((Number) value);
            default:
                return false;
        }
    }

    private static boolean isInteger(Number n) {
        if (n instanceof Byte || n instanceof Short || n instanceof Integer
                || n instanceof Long || n instanceof BigInteger) {
            return true;
        }
        if (n instanceof BigDecimal) {
            return ((BigDecimal) n).stripTrailingZeros().scale() <= 0;
        }
        double d = n.doubleValue();
        return !Double.isNaN(d) && !Double.isInfinite(d) && d == Math.rint(d);
    }

    private static String actualType(Object value) {
        if (value == null) return "null";
        if (value instanceof Map) return "object";
        if (value instanceof List) return "array";
        if (value instanceof String) return "string";
        if (value instanceof Boolean) return "boolean";
        if (value instanceof Number) return isInteger((Number) value) ? "integer" : "number";
        return value.getClass().getSimpleName();
    }

    private static List<?> asList(Object value, String keyword, String path) {
        if (!(value instanceof List)) {
            throw new IllegalArgumentException("schema " + keyword + " at " + path + " must be an array");
        }
        return (List<?>) value;
    }

    private static Number requireNumber(Object value, String keyword, String path) {
        if (!(value instanceof Number)) {
            throw new IllegalArgumentException("schema " + keyword + " at " + path + " must be a number");
        }
        return (Number) value;
    }

    private static int nonNegativeInt(Object value, String keyword, String path) {
        if (!(value instanceof Number) || !isInteger((Number) value)) {
            throw new IllegalArgumentException("schema " + keyword + " at " + path + " must be an integer");
        }
        long v = ((Number) value).longValue();
        if (v < 0 || v > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("schema " + keyword + " at " + path + " is out of range");
        }
        return (int) v;
    }

    private static int compareNumbers(Number a, Number b) {
        try {
            return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()));
        } catch (NumberFormatException e) {
            return Double.compare(a.doubleValue(), b.doubleValue());
        }
    }

    private static boolean jsonEquals(Object a, Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a instanceof Number && b instanceof Number) {
            return compareNumbers((Number) a, (Number) b) == 0;
        }
        if (a instanceof Map && b instanceof Map) {
            Map<?, ?> ma = (Map<?, ?>) a;
            Map<?, ?> mb = (Map<?, ?>) b;
            if (ma.size() != mb.size()) return false;
            Iterator<? extends Map.Entry<?, ?>> it = ma.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<?, ?> e = it.next();
                if (!mb.containsKey(e.getKey()) || !jsonEquals(e.getValue(), mb.get(e.getKey()))) {
                    return false;
                }
            }
            return true;
        }
        if (a instanceof List && b instanceof List) {
            List<?> la = (List<?>) a;
            List<?> lb = (List<?>) b;
            if (la.size() != lb.size()) return false;
            for (int i = 0; i < la.size(); i++) {
                if (!jsonEquals(la.get(i), lb.get(i))) return false;
            }
            return true;
        }
        return Objects.equals(a, b);
    }

    private static String childPath(String path, String key) {
        return path + "." + key;
    }
}
