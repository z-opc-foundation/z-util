package com.zifang.util.bc.bytecode.decompile.core;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 解析 → 源码生成 全链路集成测试。
 * <p>
 * 夹具 {@link testclass.DecompileFixture} 覆盖对象数组 / 基本类型数组 /
 * 泛型字段 / 静态块 / 构造方法，验证反编译输出的关键结构。
 */
public class SrcCreatorFixtureTest {

    private static String decompileFixture() {
        InputStream is = SrcCreatorFixtureTest.class.getResourceAsStream("/testclass/DecompileFixture.class");
        assertNotNull( is, "夹具字节码资源未找到：/testclass/DecompileFixture.class");
        ClassFile classFile = ByteCodeResolver.parseFromStream(is);
        return SrcCreator.createJavaFileSrc(classFile);
    }

    @Test
    public void packageAndClassDeclaration() {
        String src = decompileFixture();
        assertTrue(src.startsWith("package testclass;"));
        assertTrue(src.contains("public class DecompileFixture"));
    }

    @Test
    public void scalarFieldDeclarations() {
        String src = decompileFixture();
        assertTrue( src.contains("public String name;"), "应包含 String 字段: " + src);
        assertTrue( src.contains("public long big;"), "应包含 long 字段: " + src);
        assertTrue( src.contains("public double dbl;"), "应包含 double 字段: " + src);
        assertTrue( src.contains("public boolean flag;"), "应包含 boolean 字段: " + src);
        assertTrue( src.contains("public List<String> list;"), "应包含泛型 List<String> 字段: " + src);
    }

    @Test
    public void arrayFieldDeclarationsKeepDimensions() {
        String src = decompileFixture();
        assertTrue( src.contains("public String[] names;"), "对象数组应为 String[]: " + src);
        assertTrue( src.contains("public int[] nums;"), "基本类型数组应为 int[]: " + src);
    }

    @Test
    public void staticInitializerBlock() {
        String src = decompileFixture();
        assertTrue(src.contains("static {"));
        assertTrue( src.contains("counter = 7;"), "静态块应包含 counter = 7;: " + src);
    }

    @Test
    public void constructorWithNameAssignment() {
        String src = decompileFixture();
        assertTrue(src.contains("DecompileFixture()"));
        assertTrue( src.contains("this.name = \"abc\";"), "构造方法应有字段赋值: " + src);
    }

    @Test
    public void methodSignatureWithParams() {
        String src = decompileFixture();
        assertTrue( src.contains("int add(int, int)"), "方法签名应为 int add(int, int): " + src);
    }
}
