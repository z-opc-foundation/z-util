package com.zifang.util.bc.bytecode.model.attribute;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 现代类属性 round-trip：InnerClasses / BootstrapMethods / RuntimeVisibleAnnotations /
 * NestMembers 的解析不应破坏流、且能从 fixture 字节里读出至少一条记录。
 */
public class ModernAttributesTest {

    private static ClassFile parse() throws Exception {
        try (InputStream is = ModernAttributesTest.class.getResourceAsStream("/testclass/ModernClassFixture.class")) {
            assertNotNull( is, "ModernClassFixture.class 资源未找到");
            return ByteCodeResolver.parseFromStream(is);
        }
    }

    @Test
    public void innerClassesParsedWithoutDesync() throws Exception {
        ClassFile cf = parse();
        boolean saw = false;
        for (AbstractAttribute a : cf.getAttributes()) {
            if (a instanceof InnerClassesAttribute) {
                InnerClassesAttribute ic = (InnerClassesAttribute) a;
                assertTrue( ic.getEntries().size() >= 1, "InnerClasses 至少 1 条");
                saw = true;
            }
        }
        assertTrue( saw, "ModernClassFixture 应挂 InnerClasses 属性");
    }

    @Test
    public void bootstrapMethodsParsedWithoutDesync() throws Exception {
        ClassFile cf = parse();
        boolean saw = false;
        for (AbstractAttribute a : cf.getAttributes()) {
            if (a instanceof BootstrapMethodsAttribute) {
                BootstrapMethodsAttribute bm = (BootstrapMethodsAttribute) a;
                assertTrue( bm.getEntries().size() >= 1, "bootstrapMethods 至少 1 条");
                saw = true;
            }
        }
        assertTrue( saw, "lambda 字段应挂 BootstrapMethods");
    }

    @Test
    public void runtimeVisibleAnnotationsParsedWithoutDesync() throws Exception {
        ClassFile cf = parse();
        boolean saw = false;
        for (AbstractAttribute a : cf.getAttributes()) {
            if (a instanceof RuntimeVisibleAnnotationsAttribute) {
                RuntimeVisibleAnnotationsAttribute ra = (RuntimeVisibleAnnotationsAttribute) a;
                assertNotNull( ra.getRawBody(), "rawBody 应被消费");
                saw = true;
            }
        }
        assertTrue( saw, "@Deprecated 应挂 RuntimeVisibleAnnotations");
    }

    @Test
    public void codeAttributesIncludeStackMapTable() throws Exception {
        ClassFile cf = parse();
        boolean saw = false;
        for (com.zifang.util.bc.bytecode.model.method.MethodInfo mi : cf.methodInfo.getMethods()) {
            com.zifang.util.bc.bytecode.model.attribute.Code code = findCode(mi);
            if (code == null) {
                continue;
            }
            for (AbstractAttribute a : code.getAttributes()) {
                if (a instanceof StackMapTableAttribute) {
                    assertNotNull( ((StackMapTableAttribute) a).getFrames(), "StackMapTable 帧表应被解析");
                    saw = true;
                }
            }
        }
        assertTrue( saw, "Code 属性应挂 StackMapTable");
    }

    private static com.zifang.util.bc.bytecode.model.attribute.Code findCode(com.zifang.util.bc.bytecode.model.method.MethodInfo mi) {
        for (AbstractAttribute a : mi.getAttributes()) {
            if (a instanceof com.zifang.util.bc.bytecode.model.attribute.Code) {
                return (com.zifang.util.bc.bytecode.model.attribute.Code) a;
            }
        }
        return null;
    }
}