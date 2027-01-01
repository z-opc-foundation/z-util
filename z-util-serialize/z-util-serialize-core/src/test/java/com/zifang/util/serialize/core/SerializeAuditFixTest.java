package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.FieldType;
import com.zifang.util.serialize.annotation.ZField;
import com.zifang.util.serialize.annotation.ZMessage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 审计 P1 回归：flags 与真实变换一致、集合/Map 类型化解码、header/长度边界校验。
 */
public class SerializeAuditFixTest {

    @ZMessage(id = 900, name = "test.FlagMessage", compressed = true, encrypted = true)
    public static class FlagMessage {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public String name;

        public FlagMessage() {}
    }

    @ZMessage(id = 901, name = "test.Item")
    public static class Item {
        @ZField(id = 1, type = FieldType.VARINT)
        public int id;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public String label;

        public Item() {}
        Item(int id, String label) { this.id = id; this.label = label; }
    }

    @ZMessage(id = 902, name = "test.CollectionTypes")
    public static class CollectionTypes {
        @ZField(id = 1, type = FieldType.FIXED32)
        public List<Float> floats;
        @ZField(id = 2, type = FieldType.FIXED32)
        public List<Integer> ints;
        @ZField(id = 3, type = FieldType.FIXED64)
        public List<Double> doubles;
        @ZField(id = 4, type = FieldType.FIXED64)
        public List<Long> longs;
        @ZField(id = 5, type = FieldType.LENGTH_DELIMITED)
        public List<String> names;
        @ZField(id = 6, type = FieldType.LENGTH_DELIMITED)
        public List<Item> items;

        public CollectionTypes() {
            floats = new ArrayList<>();
            ints = new ArrayList<>();
            doubles = new ArrayList<>();
            longs = new ArrayList<>();
            names = new ArrayList<>();
            items = new ArrayList<>();
        }
    }

    @ZMessage(id = 903, name = "test.MapTypes")
    public static class MapTypes {
        @ZField(id = 1, type = FieldType.LENGTH_DELIMITED)
        public Map<Long, String> longToString;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public Map<String, Long> stringToLong;
        @ZField(id = 3, type = FieldType.LENGTH_DELIMITED)
        public Map<String, Item> stringToItem;
        @ZField(id = 4, type = FieldType.LENGTH_DELIMITED)
        public Map<String, String> withNull;

        public MapTypes() {
            longToString = new LinkedHashMap<>();
            stringToLong = new LinkedHashMap<>();
            stringToItem = new LinkedHashMap<>();
            withNull = new LinkedHashMap<>();
        }
    }

    @Test
    public void schemaCompressedEncryptedWithoutConfiguredCodecStillRoundTrips() throws IOException {
        FlagMessage msg = new FlagMessage();
        msg.id = 7L;
        msg.name = "plain";

        byte[] bytes = ZSerializer.INSTANCE.toBytes(msg);
        FlagMessage decoded = ZDeserializer.INSTANCE.fromBytes(bytes, FlagMessage.class);
        assertEquals(7L, decoded.id);
        assertEquals("plain", decoded.name);

        // flags 不应声明未实际执行的压缩/加密
        Header.HeaderInfo info = Header.readHeader(new java.io.ByteArrayInputStream(bytes));
        assertFalse(info.isCompressed());
        assertFalse(info.isEncrypted());
    }

    @Test
    public void nonPackedCollectionsDecodeByElementType() throws IOException {
        CollectionTypes c = new CollectionTypes();
        c.floats.addAll(Arrays.asList(1.5f, -2.25f));
        c.ints.addAll(Arrays.asList(3, 4));
        c.doubles.addAll(Arrays.asList(1.25d, -3.5d));
        c.longs.addAll(Arrays.asList(10000000000L, 20000000000L));
        c.names.addAll(Arrays.asList("a", "b"));
        c.items.add(new Item(1, "x"));
        c.items.add(new Item(2, "y"));

        byte[] bytes = ZSerializer.INSTANCE.toBytes(c);
        CollectionTypes d = ZDeserializer.INSTANCE.fromBytes(bytes, CollectionTypes.class);

        assertEquals(c.floats, d.floats);
        assertEquals(c.ints, d.ints);
        assertEquals(c.doubles, d.doubles);
        assertEquals(c.longs, d.longs);
        assertEquals(c.names, d.names);
        assertEquals(2, d.items.size());
        assertEquals(1, d.items.get(0).id);
        assertEquals("x", d.items.get(0).label);
        assertEquals(2, d.items.get(1).id);
        assertEquals("y", d.items.get(1).label);
    }

    @Test
    public void mapDecodesTypedKeysValuesAndNulls() throws IOException {
        MapTypes m = new MapTypes();
        m.longToString.put(10000000000L, "big");
        m.stringToLong.put("k", 1234567890123L);
        m.stringToItem.put("i", new Item(5, "item"));
        m.withNull.put("onlyKey", null);
        m.withNull.put(null, "onlyValue");

        byte[] bytes = ZSerializer.INSTANCE.toBytes(m);
        MapTypes d = ZDeserializer.INSTANCE.fromBytes(bytes, MapTypes.class);

        assertEquals("big", d.longToString.get(10000000000L));
        assertEquals(Long.valueOf(1234567890123L), d.stringToLong.get("k"));
        assertNotNull(d.stringToItem.get("i"));
        assertEquals(5, d.stringToItem.get("i").id);
        assertEquals("item", d.stringToItem.get("i").label);
        assertTrue(d.withNull.containsKey("onlyKey"));
        assertNull(d.withNull.get("onlyKey"));
        assertTrue(d.withNull.containsKey(null));
        assertEquals("onlyValue", d.withNull.get(null));
    }

    private static byte[] header(byte flags, int schemaId, byte[] bodyLenVarint) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xBA);
        out.write(0xBE);
        out.write(1);
        out.write(flags);
        out.write(schemaId & 0xFF);
        out.write((schemaId >>> 8) & 0xFF);
        out.write((schemaId >>> 16) & 0xFF);
        out.write((schemaId >>> 24) & 0xFF);
        out.write(bodyLenVarint, 0, bodyLenVarint.length);
        return out.toByteArray();
    }

    @Test
    public void maliciousHeaderLengthsAreRejected() {
        // 负 bodyLen（5 字节 varint 溢出成 -1）
        byte[] negative = header((byte) 0, 900, new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F});
        assertThrows(IOException.class,
                () -> ZDeserializer.INSTANCE.fromBytes(negative, FlagMessage.class));

        // bodyLen varint 过长（超过 5 字节）
        byte[] tooLong = header((byte) 0, 900, new byte[]{(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x01});
        assertThrows(IOException.class,
                () -> ZDeserializer.INSTANCE.fromBytes(tooLong, FlagMessage.class));

        // 超大 bodyLen 声明（超过上限）即使数据不足也应直接拒绝
        ByteArrayOutputStream oversized = new ByteArrayOutputStream();
        oversized.write((byte) 0xBA);
        oversized.write((byte) 0xBE);
        oversized.write(1);
        oversized.write(0);
        oversized.write(new byte[]{0, 0, 0, 0}, 0, 4);
        // varint(64MB + 1)
        int v = Magic.MAX_BODY_LEN + 1;
        while ((v & ~0x7F) != 0) {
            oversized.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        oversized.write(v);
        assertThrows(IOException.class,
                () -> ZDeserializer.INSTANCE.fromBytes(oversized.toByteArray(), FlagMessage.class));

        // length-delimited 超出目标数组容量
        byte[] tooBigForDst = new byte[]{5, 1, 2, 3, 4, 5};
        assertThrows(IOException.class,
                () -> new ZInput(tooBigForDst).readLengthDelimited(new byte[4], 0));
    }
}
