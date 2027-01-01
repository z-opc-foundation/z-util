package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.FieldType;
import com.zifang.util.serialize.annotation.ZField;
import com.zifang.util.serialize.annotation.ZMessage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 跨语言黄金向量：字节必须逐位一致（其他语言实现据此对齐）。
 */
class CrossLanguageGoldenTest {

    @ZMessage(id = 300, name = "test.Golden")
    public static class Golden {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public String name;
        @ZField(id = 3, type = FieldType.VARINT)
        public boolean active;

        public Golden() {
        }
    }

    @Test
    void fullMessageGoldenBytes() throws IOException {
        Golden g = new Golden();
        g.id = 42L;
        g.name = "hi";
        g.active = true;
        byte[] bytes = ZSerializer.INSTANCE.toBytes(g);
        assertEquals("babe01002c010000080854120268691801", hex(bytes));
        Golden decoded = ZDeserializer.INSTANCE.fromBytes(bytes, Golden.class);
        assertEquals(42L, decoded.id);
        assertEquals("hi", decoded.name);
        assertEquals(true, decoded.active);
    }

    @Test
    void headerAndVarintGoldenBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Header.writeHeader(out, 200, (byte) 0, "hi".getBytes(StandardCharsets.UTF_8));
        assertEquals("babe0100c8000000026869", hex(out.toByteArray()));

        ByteArrayOutputStream neg = new ByteArrayOutputStream();
        ZOutput zo = new ZOutput(neg);
        zo.writeTag(1, WireType.VARINT);
        zo.writeSignedVarInt(-1);
        assertEquals("0801", hex(neg.toByteArray()));

        ByteArrayOutputStream fixed = new ByteArrayOutputStream();
        ZOutput zf = new ZOutput(fixed);
        zf.writeTag(4, WireType.FIXED32);
        zf.writeFixed32(0x01020304);
        assertEquals("2504030201", hex(fixed.toByteArray()));

        ByteArrayOutputStream str = new ByteArrayOutputStream();
        ZOutput zs = new ZOutput(str);
        zs.writeTag(2, WireType.LENGTH_DELIMITED);
        zs.writeLengthDelimited("中".getBytes(StandardCharsets.UTF_8));
        assertEquals("1203e4b8ad", hex(str.toByteArray()));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
