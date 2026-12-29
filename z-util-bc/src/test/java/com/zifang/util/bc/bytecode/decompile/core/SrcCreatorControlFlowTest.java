package com.zifang.util.bc.bytecode.decompile.core;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * try/catch 反编译：exception_table 整段覆盖 0..codeLength 时套上 try { ... }
 * catch (Type e) { ... } 框架。catch 体放注释占位，未展开字节码 handler。
 */
public class SrcCreatorControlFlowTest {

    private static String decompile() {
        InputStream is = SrcCreatorControlFlowTest.class
                .getResourceAsStream("/testclass/ControlFlowFixture.class");
        assertNotNull( is, "夹具字节码资源未找到");
        ClassFile classFile = ByteCodeResolver.parseFromStream(is);
        return SrcCreator.createJavaFileSrc(classFile);
    }

    @Test
    public void singleTryCatchEmitted() {
        String src = decompile();
        assertTrue( src.contains("try {"), "单 try 应被识别: " + src);
        assertTrue(
                src.contains("catch (java.lang.NumberFormatException"), "NumberFormatException 应作为 catch 类型: " + src);
        assertTrue( src.contains("int safeParse(") && src.contains("String"), "safeParse 方法应保留签名: " + src);
    }

    @Test
    public void multipleCatchesEmitted() {
        String src = decompile();
        assertTrue( src.contains("catch (java.lang.NullPointerException"), "NPE catch: " + src);
        assertTrue( src.contains("catch (java.lang.RuntimeException"), "RuntimeException catch: " + src);
    }

    @Test
    public void finallyEmittedAsThrowableCatch() {
        String src = decompile();
        assertTrue(
                src.contains("catch (java.lang.Throwable"), "finally 经 catch_type=0 渲染成 Throwable: " + src);
    }
}