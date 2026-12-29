package com.zifang.util.bc.source;

import com.zifang.util.bc.source.generator.ByteCodeGeneratorImpl;
import com.zifang.util.bc.source.generator.info.ClassInfo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ByteCodeGeneratorImpl 测试
 */

/**
 * ByteCodeGeneratorImplTest类。
 */
public class ByteCodeGeneratorImplTest {

    @Test
    /**
     * testGenerateNullClassInfo方法。
     */
    public void testGenerateNullClassInfo() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        ByteCodeGeneratorImpl generator = new ByteCodeGeneratorImpl();
        generator.generate(null);
        });
    }

    @Test
    /**
     * testGenerateThrowsUnsupported方法。
     */
    public void testGenerateThrowsUnsupported() {
        UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class, () -> {
        ByteCodeGeneratorImpl generator = new ByteCodeGeneratorImpl();
        ClassInfo classInfo = new ClassInfo();
        classInfo.setSimpleClassName("Test");
        generator.generate(classInfo);
        });
    }
}