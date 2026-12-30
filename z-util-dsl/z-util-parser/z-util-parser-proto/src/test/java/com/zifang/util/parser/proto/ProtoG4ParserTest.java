package com.zifang.util.parser.proto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ProtoG4Parser 烟雾测试：验证 G4 DSL 路径能正确产出 ProtoDocument。
 */
public class ProtoG4ParserTest {

    private final ProtoG4Parser parser = new ProtoG4Parser();

    @Test
    public void testSyntaxAndPackage() {
        ProtoDocument doc = parser.parse("syntax = \"proto3\";\npackage example;\n");
        assertNotNull(doc);
        assertEquals("proto3", doc.getSyntax());
        assertEquals("example", doc.getPackageName());
    }

    @Test
    public void testMessageWithFields() {
        ProtoDocument doc = parser.parse(
                "message User {\n" +
                        "  int32 id = 1;\n" +
                        "  string name = 2;\n" +
                        "}"
        );
        assertEquals(1, doc.getMessages().size());
        assertEquals("User", doc.getMessages().get(0).getName());
        assertEquals(2, doc.getMessages().get(0).getFields().size());
    }

    @Test
    public void testService() {
        ProtoDocument doc = parser.parse(
                "service S {\n" +
                        "  rpc Get(Request) returns (Response);\n" +
                        "}"
        );
        assertEquals(1, doc.getServices().size());
        assertEquals("S", doc.getServices().get(0).getName());
        assertEquals("Get", doc.getServices().get(0).getRpcs().get(0).getName());
    }

    @Test
    public void testImport() {
        ProtoDocument doc = parser.parse("import \"foo.proto\";\n");
        assertEquals(1, doc.getImports().size());
        assertEquals("foo.proto", doc.getImports().get(0));
    }
    @Test
    public void testPackageImportsOptionsAndFieldOptions() {
        ProtoDocument doc = parser.parse("""
                syntax = "proto3";
                package com.example.api;
                import "google/protobuf/timestamp.proto";
                import public "common.proto";
                import weak "legacy.proto";
                option java_package = "com.example.gen";
                option (my.file_option) = { enabled: true, note: "a;b" };
                message Record {
                  option deprecated = true;
                  reserved 2, 15, 9 to 11;
                  reserved "old_name", "legacy";
                  extensions 100 to 199;
                  string id = 1 [deprecated = true, json_name = "recordId"];
                  optional int32 count = 3;
                }
                """);
        assertEquals("proto3", doc.getSyntax());
        assertEquals("com.example.api", doc.getPackageName());
        assertEquals(3, doc.getImports().size());
        assertEquals("google/protobuf/timestamp.proto", doc.getImports().get(0));
        assertEquals("common.proto", doc.getImports().get(1));
        assertEquals("legacy.proto", doc.getImports().get(2));

        assertEquals(1, doc.getMessages().size());
        ProtoMessage msg = doc.getMessages().get(0);
        assertEquals("Record", msg.getName());
        assertEquals(2, msg.getFields().size());
        ProtoField id = msg.getFields().get(0);
        assertEquals("string", id.getType());
        assertEquals("id", id.getName());
        assertEquals(1, id.getTag());
        assertFalse(id.isRepeated());
        ProtoField count = msg.getFields().get(1);
        assertEquals("int32", count.getType());
        assertEquals("count", count.getName());
        assertEquals(3, count.getTag());
        assertFalse(count.isRepeated());
    }

    @Test
    public void testRepeatedMapQualifiedAndNestedTypes() {
        ProtoDocument doc = parser.parse("""
                syntax = "proto3";
                package p;
                message Outer {
                  repeated string tags = 1;
                  map<string, int32> labels = 2;
                  map<string, p.Outer> children = 3;
                  .p.Outer.Nested nested = 4;
                  optional bool flag = 5;
                  required int64 legacy = 6;
                  message Nested {
                    bytes payload = 1;
                  }
                  enum Kind {
                    UNKNOWN = 0;
                    FIRST = 1 [deprecated = true];
                  }
                }
                """);
        ProtoMessage outer = doc.getMessages().get(0);
        assertEquals(6, outer.getFields().size());
        assertTrue(outer.getFields().get(0).isRepeated());
        assertEquals("string", outer.getFields().get(0).getType());
        assertEquals("map<string, int32>", outer.getFields().get(1).getType());
        assertEquals("labels", outer.getFields().get(1).getName());
        assertEquals("map<string, p.Outer>", outer.getFields().get(2).getType());
        assertEquals("children", outer.getFields().get(2).getName());
        assertEquals(3, outer.getFields().get(2).getTag());
        assertEquals(".p.Outer.Nested", outer.getFields().get(3).getType());
        assertEquals("nested", outer.getFields().get(3).getName());
        assertEquals("bool", outer.getFields().get(4).getType());
        assertEquals("legacy", outer.getFields().get(5).getName());
        assertEquals(6, outer.getFields().get(5).getTag());

        assertEquals(1, outer.getMessages().size());
        assertEquals("Nested", outer.getMessages().get(0).getName());
        assertEquals(1, outer.getMessages().get(0).getFields().size());
        assertEquals("payload", outer.getMessages().get(0).getFields().get(0).getName());

        assertEquals(1, outer.getEnums().size());
        ProtoEnum kind = outer.getEnums().get(0);
        assertEquals("Kind", kind.getName());
        assertEquals(0, kind.getValue("UNKNOWN"));
        assertEquals(1, kind.getValue("FIRST"));
    }

    @Test
    public void testOneofAndTopLevelEnum() {
        ProtoDocument doc = parser.parse("""
                syntax = "proto3";
                enum Status {
                  STATUS_UNKNOWN = 0;
                  STATUS_OK = 1;
                }
                message Resp {
                  oneof body {
                    option (custom_option).x = 1;
                    string text = 1;
                    pkg.Binary binary = 2;
                  }
                  Status status = 3;
                }
                """);
        assertEquals(2, doc.getMessages().size());
        ProtoMessage wrapper = doc.getMessages().get(0);
        assertEquals("Status_enum_wrapper", wrapper.getName());
        assertEquals(1, wrapper.getEnums().size());
        assertEquals("Status", wrapper.getEnums().get(0).getName());
        assertEquals(1, wrapper.getEnums().get(0).getValue("STATUS_OK"));

        ProtoMessage resp = doc.getMessages().get(1);
        assertEquals(3, resp.getFields().size());
        assertEquals("text", resp.getFields().get(0).getName());
        assertEquals("pkg.Binary", resp.getFields().get(1).getType());
        assertEquals("status", resp.getFields().get(2).getName());
    }

    @Test
    public void testServiceRpcStreamQualifiedTypesAndOptions() {
        ProtoDocument doc = parser.parse("""
                syntax = "proto3";
                package svc;
                message Req {}
                message Resp {}
                service Api {
                  option deprecated = true;
                  rpc Unary(Req) returns (Resp) {
                    option (google.api.http) = { get: "/v1/unary" };
                  }
                  rpc Streaming(stream svc.Req) returns (stream svc.Resp);
                  rpc WithDot(.pkg.Req) returns (.pkg.Resp) {}
                }
                """);
        assertEquals(1, doc.getServices().size());
        ProtoService api = doc.getServices().get(0);
        assertEquals("Api", api.getName());
        assertEquals(3, api.getRpcs().size());

        ProtoRpc unary = api.getRpcs().get(0);
        assertEquals("Unary", unary.getName());
        assertEquals("Req", unary.getInputType());
        assertEquals("Resp", unary.getOutputType());

        ProtoRpc streaming = api.getRpcs().get(1);
        assertEquals("Streaming", streaming.getName());
        assertEquals("svc.Req", streaming.getInputType());
        assertEquals("svc.Resp", streaming.getOutputType());

        ProtoRpc withDot = api.getRpcs().get(2);
        assertEquals("WithDot", withDot.getName());
        assertEquals(".pkg.Req", withDot.getInputType());
        assertEquals(".pkg.Resp", withDot.getOutputType());
    }

    @Test
    public void testNegativeEnumValueAndTrailingSemicolonDeclarations() {
        ProtoDocument doc = parser.parse("""
                syntax = "proto3";
                message M {
                  enum E {
                    ZERO = 0;
                    NEG = -1;
                  }
                  ;
                }
                """);
        ProtoMessage m = doc.getMessages().get(0);
        assertEquals(1, m.getEnums().size());
        assertEquals(-1, m.getEnums().get(0).getValue("NEG"));
        assertTrue(m.getFields().isEmpty());
    }

}
