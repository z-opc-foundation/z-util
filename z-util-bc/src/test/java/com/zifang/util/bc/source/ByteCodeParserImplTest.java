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
     * testParseBytecodeThrowsUnsupported方法。
     */
    public void testParseBytecodeThrowsUnsupported() {
        UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class, () -> {
        ByteCodeParserImpl parser = new ByteCodeParserImpl();
        parser.parse(new byte[]{0x00});
        });
    }

    @Test
    /**
     * testParseClassThrowsUnsupported方法。
     */
    public void testParseClassThrowsUnsupported() {
        UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class, () -> {
        ByteCodeParserImpl parser = new ByteCodeParserImpl();
        parser.parse(String.class);
        });
    }
}