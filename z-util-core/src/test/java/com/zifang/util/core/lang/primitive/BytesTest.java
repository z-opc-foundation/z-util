package com.zifang.util.core.lang.primitive;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class BytesTest {

    @Test
    public void splitKeepsRawBytesWithoutDefaultCharset() {
        byte[] data = new byte[]{0x41, 0x7C, (byte) 0xFF, (byte) 0x80, 0x7C, 0x42};
        byte[][] parts = Bytes.split(data, (byte) 0x7C);
        assertEquals(3, parts.length);
        assertArrayEquals(new byte[]{0x41}, parts[0]);
        assertArrayEquals(new byte[]{(byte) 0xFF, (byte) 0x80}, parts[1]);
        assertArrayEquals(new byte[]{0x42}, parts[2]);
    }
}
