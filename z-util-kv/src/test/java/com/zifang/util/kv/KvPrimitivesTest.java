package com.zifang.util.kv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class KvPrimitivesTest {

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void bytesComparePrefixAndVarInt() {
        assertTrue(Bytes.compare(new byte[]{(byte) 0x7F}, new byte[]{(byte) 0x80}) < 0, "unsigned compare");
        assertTrue(Bytes.compare(b("a"), b("ab")) < 0);
        assertEquals(0, Bytes.compare(b("abc"), b("abc")));
        assertTrue(Bytes.startsWith(b("user:1"), b("user:")));
        assertFalse(Bytes.startsWith(b("use"), b("user:")));
        assertEquals(2, Bytes.commonPrefix(b("abc"), b("abd")));
        assertEquals(0, Bytes.commonPrefix(b("x"), b("y")));
        assertEquals(0, Bytes.commonPrefix(b(""), b("abc")));

        int[] values = {0, 1, 127, 128, 16383, 16384, Integer.MAX_VALUE};
        for (int v : values) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Bytes.writeVarInt(out, v);
            byte[] data = out.toByteArray();
            assertEquals(Bytes.varIntSize(v), data.length, "size of " + v);
            int[] cursor = new int[1];
            assertEquals(v, Bytes.readVarInt(data, 0, cursor));
            assertEquals(data.length, cursor[0]);
        }
        byte[] buffer = new byte[16];
        Bytes.putInt(buffer, 3, 0x12345678);
        assertEquals(0x12345678, Bytes.getInt(buffer, 3));
        Bytes.putLong(buffer, 3, 0x0102030405060708L);
        assertEquals(0x0102030405060708L, Bytes.getLong(buffer, 3));
        assertArrayEquals(new byte[]{0x11, 0x22}, Bytes.copy(new byte[]{0x11, 0x22}));
    }

    @Test
    void bloomFilterMembership() {
        byte[] k1 = b("alpha");
        byte[] k2 = b("beta");
        byte[] k3 = b("gamma");
        BloomFilter filter = BloomFilter.create(Arrays.asList(k1, k2, k3), 10);
        assertTrue(filter.numHashBits() >= 64);
        assertTrue(filter.k() >= 1 && filter.k() <= 30);
        assertTrue(filter.mayContain(k1));
        assertTrue(filter.mayContain(k2));
        assertTrue(filter.mayContain(k3));
        BloomFilter empty = BloomFilter.create(List.of(), 10);
        assertEquals(0, empty.numHashBits());
        assertEquals(0, empty.k());
        assertTrue(empty.mayContain(k1), "空过滤器保守返回 true");

        int falsePositives = 0;
        for (int i = 0; i < 1000; i++) {
            if (filter.mayContain(b("absent-" + i))) {
                falsePositives++;
            }
        }
        assertTrue(falsePositives < 150, "10 bits/key 误判率应较低，实际 " + falsePositives);
    }

    @Test
    void optionsDefaultsAndValidation() {
        Options defaults = new Options();
        assertTrue(defaults.syncWrites());
        assertEquals(Options.DEFAULT_BLOCK_SIZE, defaults.blockSize());
        assertEquals(Options.DEFAULT_MEMTABLE_SIZE, defaults.memtableSize());
        assertEquals(Options.DEFAULT_L0_COMPACTION_TRIGGER, defaults.l0CompactionTrigger());
        assertEquals(Options.DEFAULT_TARGET_FILE_SIZE, defaults.targetFileSize());
        assertEquals(Options.DEFAULT_BLOOM_BITS_PER_KEY, defaults.bloomBitsPerKey());
        assertEquals(50_000_000L, defaults.slowOpThresholdNanos());

        Options options = new Options()
                .syncWrites(false)
                .blockSize(128)
                .memtableSize(2048)
                .l0CompactionTrigger(2)
                .targetFileSize(4096)
                .bloomBitsPerKey(0)
                .slowOpThresholdNanos(123L);
        assertFalse(options.syncWrites());
        assertEquals(128, options.blockSize());
        assertEquals(2048, options.memtableSize());
        assertEquals(2, options.l0CompactionTrigger());
        assertEquals(4096, options.targetFileSize());
        assertEquals(0, options.bloomBitsPerKey());
        assertEquals(123L, options.slowOpThresholdNanos());

        assertThrows(KvException.class, () -> new Options().blockSize(63));
        assertThrows(KvException.class, () -> new Options().memtableSize(1023));
        assertThrows(KvException.class, () -> new Options().l0CompactionTrigger(0));
        assertThrows(KvException.class, () -> new Options().targetFileSize(1023));
        assertThrows(KvException.class, () -> new Options().bloomBitsPerKey(-1));
    }

    @Test
    void writeBatchValidatesAndClonesInputs() {
        WriteBatch batch = new WriteBatch();
        assertTrue(batch.isEmpty());
        assertEquals(0, batch.count());
        byte[] key = b("k");
        byte[] value = b("v1");
        batch.put(key, value);
        value[1] = 'X';
        batch.delete(b("gone"));
        assertEquals(2, batch.count());
        assertFalse(batch.isEmpty());
        assertThrows(KvException.class, () -> batch.put(null, b("v")));
        assertThrows(KvException.class, () -> batch.put(b("k"), null));
        assertThrows(KvException.class, () -> batch.delete(null));

        try (KvStore kv = KvStore.inMemory()) {
            kv.write(batch);
            assertEquals("v1", kv.getString("k"), "入批后修改原数组不应影响已写入值");
            assertNull(kv.getString("gone"));
        }
    }

    @Test
    void closedSnapshotRejectsReadsAndCloseIsIdempotent() {
        try (KvStore kv = KvStore.inMemory()) {
            kv.put("k", "v");
            Snapshot snap = kv.snapshot();
            assertEquals("v", new String(snap.get(b("k")), StandardCharsets.UTF_8));
            assertTrue(snap.seq() > 0);
            assertEquals(1, snap.scanPrefix(b("k"), false, 10).size());
            snap.close();
            snap.close();
            assertThrows(KvException.class, () -> snap.get(b("k")));
            assertThrows(KvException.class, () -> snap.scan(null, null, false, 10));
            assertThrows(KvException.class, () -> snap.scanPrefix(b("k"), false, 10));
        }
    }

    @Test
    void deleteRangeByPrefixAndLevelCounts(@TempDir Path dir) {
        try (KvStore kv = KvStore.open(dir)) {
            kv.put("user:1", "a");
            kv.put("user:2", "b");
            kv.put("user:3", "c");
            kv.put("order:1", "d");
            kv.deleteRange("user:");
            assertNull(kv.getString("user:1"));
            assertNull(kv.getString("user:2"));
            assertNull(kv.getString("user:3"));
            assertEquals("d", kv.getString("order:1"));
            assertEquals(1, kv.scan(null, null, false, 100).size());

            kv.flush();
            List<Integer> levels = kv.levelFileCounts();
            assertEquals(4, levels.size(), "L0..L3 四级");
            assertTrue(levels.stream().mapToInt(Integer::intValue).sum() >= 1);
            assertTrue(kv.verify().ok());
            assertEquals(dir, kv.dir());
        }
    }
}
