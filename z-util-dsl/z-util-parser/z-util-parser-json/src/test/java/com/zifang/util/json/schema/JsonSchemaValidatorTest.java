package com.zifang.util.json.schema;

import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.model.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class JsonSchemaValidatorTest {

    private static final String USER_SCHEMA = "{"
            + "\"type\":\"object\","
            + "\"required\":[\"id\",\"name\"],"
            + "\"additionalProperties\":false,"
            + "\"properties\":{"
            + "  \"id\":{\"type\":\"integer\",\"minimum\":1},"
            + "  \"name\":{\"type\":\"string\",\"minLength\":2,\"maxLength\":10},"
            + "  \"email\":{\"type\":\"string\",\"pattern\":\"^[^@]+@[^@]+$\"},"
            + "  \"role\":{\"type\":[\"string\",\"null\"],\"enum\":[\"admin\",\"user\",null]},"
            + "  \"score\":{\"type\":\"number\",\"minimum\":0,\"exclusiveMaximum\":100},"
            + "  \"tags\":{\"type\":\"array\",\"minItems\":1,\"maxItems\":3,"
            + "             \"items\":{\"type\":\"string\"}}"
            + "}}";

    @Test
    void validInstancePasses() {
        String json = "{\"id\":7,\"name\":\"alice\",\"email\":\"a@b\",\"role\":\"admin\","
                + "\"score\":99.5,\"tags\":[\"x\",\"y\"]}";
        SchemaValidationResult r = JsonSchemaValidator.validate(USER_SCHEMA, json);
        assertTrue(r.isValid(), r.firstMessage());
        assertTrue(r.getViolations().isEmpty());
        assertNull(r.firstMessage());
    }

    @Test
    void collectsMultipleViolationsWithPaths() {
        String json = "{\"id\":0,\"name\":\"a\",\"email\":\"bad\",\"role\":\"guest\","
                + "\"score\":100,\"tags\":[],\"extra\":true}";
        SchemaValidationResult r = JsonSchemaValidator.validate(USER_SCHEMA, json);
        assertFalse(r.isValid());
        Set<String> paths = new HashSet<>();
        for (SchemaViolation v : r.getViolations()) {
            paths.add(v.getPath() + "#" + v.getKeyword());
        }
        assertTrue(paths.contains("$.id#minimum"), paths.toString());
        assertTrue(paths.contains("$.name#minLength"), paths.toString());
        assertTrue(paths.contains("$.email#pattern"), paths.toString());
        assertTrue(paths.contains("$.role#enum"), paths.toString());
        assertTrue(paths.contains("$.score#exclusiveMaximum"), paths.toString());
        assertTrue(paths.contains("$.tags#minItems"), paths.toString());
        assertTrue(paths.contains("$.extra#additionalProperties"), paths.toString());
        assertNotNull(r.firstMessage());
    }

    @Test
    void missingRequiredFieldsAndTypeMismatch() {
        SchemaValidationResult r = JsonSchemaValidator.validate(USER_SCHEMA, "{}");
        Set<String> paths = new HashSet<>();
        for (SchemaViolation v : r.getViolations()) paths.add(v.getPath() + "#" + v.getKeyword());
        assertTrue(paths.contains("$.id#required"), paths.toString());
        assertTrue(paths.contains("$.name#required"), paths.toString());

        SchemaValidationResult typeErr = JsonSchemaValidator.validate(
                "{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"integer\"}}}",
                "{\"n\":\"12\"}");
        assertFalse(typeErr.isValid());
        assertEquals("type", typeErr.getViolations().get(0).getKeyword());
        assertEquals("$.n", typeErr.getViolations().get(0).getPath());
    }

    @Test
    void supportsNestedObjectsAdditionalSchemaArraysAndTuples() {
        String schema = "{"
                + "\"type\":\"object\","
                + "\"properties\":{"
                + "  \"user\":{\"type\":\"object\",\"required\":[\"name\"],"
                + "            \"properties\":{\"name\":{\"type\":\"string\"}}},"
                + "  \"extra\":{\"type\":\"object\",\"additionalProperties\":{\"type\":\"integer\"}},"
                + "  \"pair\":{\"type\":\"array\",\"items\":[{\"type\":\"string\"},{\"type\":\"boolean\"}]}"
                + "}}";
        SchemaValidationResult ok = JsonSchemaValidator.validate(schema,
                "{\"user\":{\"name\":\"n\"},\"extra\":{\"a\":1},\"pair\":[\"s\",true]}");
        assertTrue(ok.isValid(), ok.firstMessage());

        SchemaValidationResult bad = JsonSchemaValidator.validate(schema,
                "{\"user\":{},\"extra\":{\"a\":\"no\"},\"pair\":[1,true]}");
        Set<String> paths = new HashSet<>();
        for (SchemaViolation v : bad.getViolations()) paths.add(v.getPath());
        assertTrue(paths.contains("$.user.name"), paths.toString());
        assertTrue(paths.contains("$.extra.a"), paths.toString());
        assertTrue(paths.contains("$.pair[0]"), paths.toString());
    }

    @Test
    void handlesEnumsNumbersAndNullableTypes() {
        String schema = "{\"type\":[\"integer\",\"null\"],\"enum\":[1,2,null]}";
        assertTrue(JsonSchemaValidator.validate(schema, "1").isValid());
        assertTrue(JsonSchemaValidator.validate(schema, "2.0").isValid());
        assertTrue(JsonSchemaValidator.validate(schema, "null").isValid());
        assertFalse(JsonSchemaValidator.validate(schema, "3").isValid());
        assertFalse(JsonSchemaValidator.validate(schema, "\"1\"").isValid());

        SchemaValidationResult constFail = JsonSchemaValidator.validate(
                "{\"const\":\"v1\"}", "\"v2\"");
        assertFalse(constFail.isValid());
        assertEquals("const", constFail.getViolations().get(0).getKeyword());
    }

    @Test
    void acceptsJsonModelObjectsAndEmptySchema() {
        JsonObject obj = JsonUtil.parseObject("{\"a\":1}");
        assertTrue(JsonSchema.parse("{}").validate(obj).isValid());
        assertTrue(JsonSchema.parse("{\"type\":\"object\"}").validate(obj).isValid());
        assertFalse(JsonSchema.parse("{\"type\":\"array\"}").validate(obj).isValid());
    }

    @Test
    void rejectsMalformedSchemasAndInstances() {
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("[]"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("   "));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{\"type\":\"unknown\"}"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{\"type\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{\"pattern\":\"[\"}").validate("x"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{\"required\":\"id\"}").validate("{}"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{\"minLength\":-1}").validate("x"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{\"minimum\":\"1\"}").validate("1"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{\"additionalProperties\":1}").validate("{}"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{}").validateJson("{bad"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.parse("{}").validateJson(" "));
        assertThrows(IllegalArgumentException.class, () -> JsonSchemaValidator.validate((JsonSchema) null, "{}"));
        assertThrows(IllegalArgumentException.class, () -> JsonSchema.of(123));
    }

    @Test
    void validationResultOfNullListIsValid() {
        assertTrue(SchemaValidationResult.of(null).isValid());
        assertTrue(SchemaValidationResult.of(Arrays.asList()).isValid());
        SchemaValidationResult r = SchemaValidationResult.of(List.of(new SchemaViolation("$", "type", "x")));
        assertEquals("$ [type]: x", r.firstMessage());
        SchemaViolation v = new SchemaViolation("$", "type", "x");
        assertEquals(v, new SchemaViolation("$", "type", "x"));
        assertEquals(v.hashCode(), new SchemaViolation("$", "type", "x").hashCode());
    }
}
