package com.zifang.util.bc.source;

import com.zifang.util.bc.source.parser.ByteCodeParserImpl;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ByteCodeParserImpl 测试
 */

/**
 * ByteCodeParserImplTest类。
 */
public class ByteCodeParserImplTest {

    @Test
    /**
     * testParseNullBytecode方法。
     */
    public void testParseNullBytecode() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        ByteCodeParserImpl parser = new ByteCodeParserImpl();
        parser.parse((byte[]) null);
        });
    }

    @Test
    /**
     * testParseEmptyBytecode方法。
     */
    public void testParseEmptyBytecode() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        ByteCodeParserImpl parser = new ByteCodeParserImpl();
        parser.parse(new byte[]{});
        });
    }

    @Test
    /**
     * testParseNullClass方法。
     */
    public void testParseNullClass() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        ByteCodeParserImpl parser = new ByteCodeParserImpl();
        parser.parse((Class<?>) null);
        });
    }

    @Test
    /**
     * 非法字节码应有明确解析异常。
     */
    public void testParseInvalidBytecodeFails() {
        assertThrows(RuntimeException.class, () -> new ByteCodeParserImpl().parse(new byte[]{0x00}));
    }

    @Test
    /**
     * 解析 JDK 类应得到真实类元数据。
     */
    public void testParseClassReturnsMetadata() {
        com.zifang.util.bc.source.generator.info.ClassInfo info =
                new ByteCodeParserImpl().parse(String.class);
        assertEquals("java.lang", info.getPackageName());
        assertEquals("String", info.getSimpleClassName());
        assertTrue(info.getMethods().stream().anyMatch(m -> "length".equals(m.getMethodName())));
    }
}