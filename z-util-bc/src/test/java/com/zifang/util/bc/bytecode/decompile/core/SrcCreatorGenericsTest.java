package com.zifang.util.bc.bytecode.decompile.core;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.model.attribute.AbstractAttribute;
import com.zifang.util.bc.bytecode.model.attribute.ExceptionsAttribute;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Signature（字段/方法泛型签名）与 Exceptions（throws 列表）属性 → 源码形态 round-trip。
 */
public class SrcCreatorGenericsTest {

    private static String decompile() {
        InputStream is = SrcCreatorGenericsTest.class.getResourceAsStream("/testclass/GenericsFixture.class");
        assertNotNull( is, "夹具字节码资源未找到");
        ClassFile classFile = ByteCodeResolver.parseFromStream(is);
        return SrcCreator.createJavaFileSrc(classFile);
    }

    @Test
    public void genericFieldMapRendersWithArguments() {
        String src = decompile();
        assertTrue( src.contains("public Map<String, Integer> counters;"), "泛型 Map<String,Integer> 字段: " + src);
    }

    @Test
    public void genericListFieldRendersWithArguments() {
        String src = decompile();
        assertTrue( src.contains("public List<String> names;"), "List<String> 字段: " + src);
    }

    @Test
    public void throwsClauseRenderedFromExceptionsAttribute() {
        InputStream is = SrcCreatorGenericsTest.class.getResourceAsStream("/testclass/GenericsFixture.class");
        assertNotNull( is, "夹具字节码资源未找到");
        ClassFile classFile = ByteCodeResolver.parseFromStream(is);

        // 排错：safeDiv 上应该挂着 ExceptionsAttribute（不应为空）
        boolean saw = false;
        for (MethodInfo mi : classFile.methodInfo.getMethods()) {
            for (AbstractAttribute a : mi.getAttributes()) {
                if (a instanceof ExceptionsAttribute) {
                    ExceptionsAttribute e = (ExceptionsAttribute) a;
                    assertSame(1, e.getExceptionClassNames().size(),
                            "expected one entry in safeDiv's Exceptions attribute");
                    assertEquals("java.lang.ArithmeticException", e.getExceptionClassNames().get(0));
                    saw = true;
                }
            }
        }
        assertTrue( saw, "safeDiv 应含 ExceptionsAttribute");

        String src = SrcCreator.createJavaFileSrc(classFile);
        assertTrue( src.contains("throws java.lang.ArithmeticException"), "应含 throws 子句: " + src);
        assertTrue(
                src.contains("int safeDiv(int, int) throws java.lang.ArithmeticException"), "throws 应在 int safeDiv 方法上: " + src);
    }
}