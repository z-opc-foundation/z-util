package com.zifang.util.bc.bytecode.decompile.core;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 默认包 class 反编译：内部类名不含 '/'，不应抛出 StringIndexOutOfBoundsException，
 * 也不应输出空的 package 声明。
 */
public class SrcCreatorDefaultPackageTest {

    @Test
    public void defaultPackageClassOmitsPackageDeclaration() {
        InputStream is = SrcCreatorDefaultPackageTest.class
                .getResourceAsStream("/DefaultPackageFixture.class");
        assertNotNull(is, "默认包夹具字节码未找到");
        ClassFile classFile = ByteCodeResolver.parseFromStream(is);

        String src = SrcCreator.createJavaFileSrc(classFile);

        assertFalse(src.contains("package "), "默认包不应有 package 声明: " + src);
        assertTrue(src.startsWith("public class DefaultPackageFixture"), "应直接以类声明开头: " + src);
        assertTrue(src.contains("public int value;"), "字段应保留: " + src);
        assertTrue(src.contains("public int getValue()"), "方法应保留: " + src);
    }
}
