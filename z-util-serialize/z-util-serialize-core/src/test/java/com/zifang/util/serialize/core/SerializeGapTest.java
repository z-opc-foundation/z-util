package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.FieldType;
import com.zifang.util.serialize.annotation.ZField;
import com.zifang.util.serialize.annotation.ZMessage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 覆盖 wire 层在不可 mark 流、索引偏移和默认值上的缺口。
 */
public class SerializeGapTest {

    /** 不可 mark 且 skip 永远返回 0 的流，强制 ZInput 走回退路径。 */
    private static final class NonMarkInputStream extends InputStream {
        private final byte[] data;
        private final int chunk;
        private int pos;

        NonMarkInputStream(byte[] data, int chunk) {
            this.data = data;
            this.chunk = chunk;
        }

        @Override
        public int read() {
            return pos < data.length ? data[pos++] & 0xFF : -1;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (len == 0) return 0;
            if (pos >= data.length) return -1;
            int n = Math.min(Math.min(len, chunk), data.length - pos);
            System.arraycopy(data, pos, b, off, n);
            pos += n;
            return n;
        }

        @Override
        public long skip(long n) {
            return 0;
        }

        @Override
        public boolean markSupported() {
            return false;
        }
    }

    public enum Color { RED, GREEN, BLUE }

    @ZMessage(id = 520, name = "test.DefaultChild")
    public static class DefaultChild {
        @ZField(id = 1, type = FieldType.VARINT, defaultValue = "10")
        public int x;

        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED, defaultValue = "inner")
        public String label;

        @ZField(id = 3, type = FieldType.VARINT, defaultValue = "GREEN")
        public Color color;

        public DefaultChild() {}
    }

    @ZMessage(id = 521, name = "test.DefaultSample")
    public static class DefaultSampleV2 {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;

        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED, defaultValue = "fallback")
        public String name;

        @ZField(id = 3, type = FieldType.LENGTH_DELIMITED, defaultValue = "\"\"")
        public String empty;

        @ZField(id = 4, type = FieldType.VARINT, defaultValue = "true")
        public boolean active;

        @ZField(id = 5, type = FieldType.VARINT, defaultValue = "7")
        public Integer boxed;

        @ZField(id = 6, type = FieldType.FIXED64, defaultValue = "2.5")
        public double ratio;

        @ZField(id = 7, type = FieldType.VARINT, defaultValue = "GREEN")
        public Color color;

        @ZField(id = 8, type = FieldType.VARINT, defaultValue = "2")
        public Color colorByOrdinal;

        @ZField(id = 9, type = FieldType.LENGTH_DELIMITED, defaultValue = "[1,2,3]")
        public int[] nums;

        @ZField(id = 10, type = FieldType.LENGTH_DELIMITED, defaultValue = "[a,b]")
        public List<String> tags;

        @ZField(id = 11, type = FieldType.LENGTH_DELIMITED, defaultValue = "{x:1, y:2}")
        public Map<String, Integer> attrs;

        @ZField(id = 12, type = FieldType.LENGTH_DELIMITED, defaultValue = "{1:99}")
        public DefaultChild child;

        @ZField(id = 13, type = FieldType.LENGTH_DELIMITED, defaultValue = "{}")
        public DefaultChild defaultedChild;

        @ZField(id = 14, type = FieldType.VARINT, defaultValue = "Z")
        public char letter;

        @ZField(id = 15, type = FieldType.LENGTH_DELIMITED, defaultValue = "12.50")
        public BigDecimal money;

        public DefaultSampleV2() {}
    }

    @ZMessage(id = 521, name = "test.DefaultSample")
    public static class DefaultSampleV1 {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;

        @ZField(id = 99, type = FieldType.VARINT)
        public long extra;

        public DefaultSampleV1() {}
    }

    @ZMessage(id = 521, name = "test.DefaultSample")
    public static class DefaultsPartialV1 {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;

        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public String name;

        @ZField(id = 4, type = FieldType.VARINT)
        public boolean active;

        @ZField(id = 6, type = FieldType.FIXED64)
        public double ratio;

        public DefaultsPartialV1() {}
    }

    @ZMessage(id = 522, name = "test.BadDefault")
    public static class BadDefaultMessage {
        @ZField(id = 1, type = FieldType.VARINT, defaultValue = "not-an-int")
        public int bad;

        public BadDefaultMessage() {}
    }

    @Test
    public void zInputWorksOnNonMarkStream() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZOutput out = new ZOutput(baos);
        out.writeByte(0x7F);
        out.writeSignedVarInt(-12345);
        out.writeSignedVarLong((1L << 50) - 7);
        out.writeFixed32(0x12345678);
        out.writeFixed64(0x0102030405060708L);
        out.writeLengthDelimited("hello".getBytes(StandardCharsets.UTF_8));
        out.writeLengthDelimited("skipme".getBytes(StandardCharsets.UTF_8));
        out.writeRawBytes(new byte[]{1, 2, 3, 4});
        out.writeByte(9);

        NonMarkInputStream raw = new NonMarkInputStream(baos.toByteArray(), 1);
        assertFalse(raw.markSupported());
        ZInput in = new ZInput(raw);
        assertEquals(0x7F, in.readByte());
        assertEquals(-12345, in.readSignedVarInt());
        assertEquals((1L << 50) - 7, in.readSignedVarLong());
        assertEquals(0x12345678, in.readFixed32());
        assertEquals(0x0102030405060708L, in.readFixed64());
        assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), in.readLengthDelimited());
        assertEquals(6L, in.skipLengthDelimited());

        byte[] rest = new byte[4];
        in.readFully(rest, 0, rest.length);
        assertArrayEquals(new byte[]{1, 2, 3, 4}, rest);
        assertTrue(in.hasMore());
        assertEquals(9, in.readByte());
        assertFalse(in.hasMore());
    }

    @Test
    public void zInputReadLengthDelimitedIntoArrayAndErrors() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZOutput out = new ZOutput(baos);
        out.writeSignedVarInt(1);
        out.writeLengthDelimited("abc".getBytes(StandardCharsets.UTF_8));
        ZInput in = new ZInput(baos.toByteArray());
        assertEquals(1, in.readSignedVarInt());
        byte[] dst = new byte[5];
        assertEquals(3, in.readLengthDelimited(dst, 2));
        assertEquals((byte) 'a', dst[2]);
        assertEquals((byte) 'c', dst[4]);

        assertThrows(IOException.class, () -> new ZInput(new byte[]{(byte) 0x80}).readVarInt());
        assertThrows(IOException.class, () -> new ZInput(new byte[]{1, 2, 3}).readFixed32());
        assertThrows(IOException.class, () -> new ZInput(new byte[]{5, 1}).readFully(new byte[5], 0, 5));
        assertThrows(IOException.class, () -> new ZInput(
                new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F})
                .readLengthDelimited());
        assertThrows(IOException.class, () -> new ZInput(
                new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F})
                .readLengthDelimited(new byte[4], 0));
    }

    @Test
    public void zOutputCountsBytesWritten() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZOutput out = new ZOutput(baos);
        out.writeByte(1);
        out.writeFixed32(2);
        out.writeFixed64(3);
        out.writeVarInt(128);
        out.writeSignedVarInt(-1);
        out.writeRawBytes(new byte[]{1, 2, 3});
        out.writeLengthDelimited("abc".getBytes(StandardCharsets.UTF_8));
        out.writeFloat(1.5f);
        assertEquals(baos.size(), out.bytesWritten());
        assertEquals(27L, out.bytesWritten());
    }

    @Test
    public void indexBuilderTracksRealOffsetsAndLengths() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZOutput out = new ZOutput(baos);
        byte[] prefix = new byte[]{(byte) 0xBA, (byte) 0xBE, 0x01, 0x00};
        out.writeRawBytes(prefix);

        IndexBuilder ib = new IndexBuilder(out);
        assertEquals(0, ib.currentOffset());

        ib.writeTag(1, WireType.VARINT);
        out.writeSignedVarInt(150);
        ib.recordFieldEnd(1, ib.currentOffset());
        assertEquals(3, ib.currentOffset());

        ib.writeTag(2, WireType.LENGTH_DELIMITED);
        out.writeLengthDelimited("hello".getBytes(StandardCharsets.UTF_8));
        assertEquals(10, ib.currentOffset());

        ib.writeTag(3, WireType.FIXED64);
        out.writeDouble(1.5d);
        assertEquals(19, ib.currentOffset());

        FieldIndex index = ib.build();
        assertEquals(3, index.size());
        FieldIndex.Entry e1 = index.findByFieldId(1);
        FieldIndex.Entry e2 = index.findByFieldId(2);
        FieldIndex.Entry e3 = index.findByFieldId(3);
        assertEquals(0, e1.offset);
        assertEquals(3, e1.length);
        assertEquals(3, e2.offset);
        assertEquals(7, e2.length);
        assertEquals(10, e3.offset);
        assertEquals(9, e3.length);
        assertEquals(19, e3.end());
        assertEquals(2, index.findRanges(1, 2).size());

        byte[] all = baos.toByteArray();
        byte[] body = Arrays.copyOfRange(all, prefix.length, all.length);
        ZInput in1 = new ZInput(body);
        in1.skip(e1.offset);
        int tag1 = in1.readTag();
        assertEquals(1, ZInput.fieldId(tag1));
        assertEquals(150, in1.readSignedVarInt());

        ZInput in2 = new ZInput(body);
        in2.skip(e2.offset);
        assertEquals(2, ZInput.fieldId(in2.readTag()));
        assertEquals("hello", new String(in2.readLengthDelimited(), StandardCharsets.UTF_8));

        ZInput in3 = new ZInput(body);
        in3.skip(e3.offset);
        assertEquals(3, ZInput.fieldId(in3.readTag()));
        assertEquals(1.5d, in3.readDouble(), 0d);

        // 编码后再解码索引
        FieldIndex decoded = FieldIndex.decode(index.encode());
        assertEquals(e2.offset, decoded.findByFieldId(2).offset);
        assertEquals(e2.length, decoded.findByFieldId(2).length);
    }

    @Test
    public void indexBuilderRecordFieldManualAndAutoFinalize() throws IOException {
        ZOutput out = new ZOutput(new ByteArrayOutputStream());
        IndexBuilder ib = new IndexBuilder(out);
        ib.recordField(5, 0, 2);
        ib.recordField(6, 2, 3);
        FieldIndex idx = ib.build();
        assertEquals(2, idx.findByFieldId(5).length);
        assertEquals(2, idx.findByFieldId(6).offset);
        assertEquals(5, ib.currentOffset());
    }

    @Test
    public void reflectCodecAppliesComplexDefaultsAndSkipsUnknownLong() throws IOException {
        DefaultSampleV1 v1 = new DefaultSampleV1();
        v1.id = 5L;
        v1.extra = Long.MAX_VALUE;

        byte[] bytes = ZSerializer.INSTANCE.toBytes(v1);
        DefaultSampleV2 v2 = ZDeserializer.INSTANCE.fromBytes(bytes, DefaultSampleV2.class);

        assertEquals(5L, v2.id);
        assertEquals("fallback", v2.name);
        assertEquals("", v2.empty);
        assertTrue(v2.active);
        assertEquals(Integer.valueOf(7), v2.boxed);
        assertEquals(2.5d, v2.ratio, 0d);
        assertEquals(Color.GREEN, v2.color);
        assertEquals(Color.BLUE, v2.colorByOrdinal);
        assertArrayEquals(new int[]{1, 2, 3}, v2.nums);
        assertEquals(Arrays.asList("a", "b"), v2.tags);
        assertEquals(2, v2.attrs.size());
        assertEquals(Integer.valueOf(1), v2.attrs.get("x"));
        assertEquals(Integer.valueOf(2), v2.attrs.get("y"));
        assertNotNull(v2.child);
        assertEquals(99, v2.child.x);
        assertEquals("inner", v2.child.label);
        assertEquals(Color.GREEN, v2.child.color);
        assertNotNull(v2.defaultedChild);
        assertEquals(10, v2.defaultedChild.x);
        assertEquals("inner", v2.defaultedChild.label);
        assertEquals(Color.GREEN, v2.defaultedChild.color);
        assertEquals('Z', v2.letter);
        assertEquals(new BigDecimal("12.50"), v2.money);
    }

    @Test
    public void reflectCodecPreservesExplicitValuesOverDefaults() throws IOException {
        DefaultsPartialV1 v1 = new DefaultsPartialV1();
        v1.id = 9L;
        v1.name = "explicit";
        v1.active = false;
        v1.ratio = 0d;

        byte[] body = ZSerializer.INSTANCE.encodeBody(v1);
        DefaultSampleV2 v2 = ReflectCodec.INSTANCE.read(
                new ZInput(new NonMarkInputStream(body, 1)), DefaultSampleV2.class);
        assertEquals(9L, v2.id);
        assertEquals("explicit", v2.name);
        assertFalse(v2.active);
        assertEquals(0d, v2.ratio, 0d);
        // 未出现的字段仍然应用默认值
        assertEquals("", v2.empty);
        assertEquals(Integer.valueOf(7), v2.boxed);
        assertEquals(Color.GREEN, v2.color);
        assertEquals(10, v2.defaultedChild.x);
    }

    @Test
    public void zDeserializerFromStreamSupportsNonMarkStream() throws IOException {
        DefaultSampleV1 v1 = new DefaultSampleV1();
        v1.id = 11L;
        byte[] bytes = ZSerializer.INSTANCE.toBytes(v1);
        DefaultSampleV2 v2 = ZDeserializer.INSTANCE.fromStream(
                new NonMarkInputStream(bytes, 1), DefaultSampleV2.class);
        assertEquals(11L, v2.id);
        assertEquals("fallback", v2.name);
        assertEquals(Color.GREEN, v2.color);
    }

    @Test
    public void invalidDefaultValueThrowsIOException() {
        assertThrows(IOException.class, () -> ReflectCodec.INSTANCE.read(
                new ZInput(new byte[0]), BadDefaultMessage.class));
    }
}
