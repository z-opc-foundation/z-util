package com.zifang.util.bc.bytecode.decompile.core;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1 反编译缺陷回归：泛型签名、构造器签名、基本类型参数、字符串转义、方法调用。
 */
public class SrcCreatorAuditTest {

    private static String decompileFixture() {
        InputStream is = SrcCreatorAuditTest.class
                .getResourceAsStream("/testclass/AuditDecompileFixture.class");
        assertNotNull(is, "夹具字节码资源未找到");
        ClassFile classFile = ByteCodeResolver.parseFromStream(is);
        return SrcCreator.createJavaFileSrc(classFile);
    }

    @Test
    public void renderNestedGenericAndWildcardSignatures() {
        assertEquals("Map<String, List<Integer>>",
                SignatureRenderer.renderFieldType(
                        "Ljava/util/Map<Ljava/lang/String;Ljava/util/List<Ljava/lang/Integer;>;>;",
                        "Map"));
        assertEquals("List<String>[]",
                SignatureRenderer.renderReturnType(
                        "[Ljava/util/List<Ljava/lang/String;>;",
                        "[Ljava/util/List<Ljava/lang/String;>;"));
        assertEquals("List<? extends Number>",
                SignatureRenderer.renderFieldType(
                        "Ljava/util/List<+Ljava/lang/Number;>;", "List"));
    }

    @Test
    public void constructorHasNoReturnType() {
        String src = decompileFixture();
        assertTrue(src.contains("AuditDecompileFixture()"), "构造器不应带返回类型: " + src);
        assertFalse(src.contains("void AuditDecompileFixture()"), "构造器不应生成 void: " + src);
    }

    @Test
    public void genericMethodKeepsPrimitiveParameters() {
        String src = decompileFixture();
        assertTrue(src.contains("passthrough(int, T)"), "泛型方法不应丢失 int 参数: " + src);
        assertTrue(src.contains("firstOf(int, List<T>, T)"), "泛型与基本类型混合参数应完整: " + src);
    }

    @Test
    public void stringLiteralIsEscaped() {
        String src = decompileFixture();
        assertTrue(src.contains("return \"a\\nb\\\"c\\\\d\\t\";"),
                "字符串常量应转义换行/引号/反斜杠/制表符: " + src);
    }

    @Test
    public void invokeInterfaceKeepsReceiverAndArguments() {
        String src = decompileFixture();
        assertTrue(src.contains("xs.size()"), "invokeinterface 调用应保留接收者: " + src);
    }
}
