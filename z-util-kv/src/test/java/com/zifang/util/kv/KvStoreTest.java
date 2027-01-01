package com.zifang.util.kv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class KvStoreTest {

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String s(byte[] b) {
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }

    @Test
    void basicCrudInMemory() {
        try (KvStore kv = KvStore.inMemory()) {
            assertNull(kv.getString("a"));
            kv.put("a", "1");
            assertEquals("1", kv.getString("a"));
            kv.put("a", "2");
            assertEquals("2", kv.getString("a"));
            kv.delete("a");
            assertNull(kv.getString("a"));
            kv.delete("a"); // 幂等
            kv.put("b", "x");
            assertEquals("x", kv.getString("b"));
        }
    }

    @Test
    void persistenceAcrossReopen(@TempDir Path dir) {
        try (KvStore kv = KvStore.open(dir)) {
            kv.put("k1", "v1");
            kv.put("k2", "v2");
            kv.delete("k1");
            kv.put("k3", "v3");
        }
        try (KvStore kv = KvStore.open(dir)) {
            assertNull(kv.getString("k1"));
            assertEquals("v2", kv.getString("k2"));
            assertEquals("v3", kv.getString("k3"));
            assertEquals(2, kv.scan(null, null, false, 100).size());
        }
    }

    /** 模拟崩溃：库仍打开时复制整个目录（含未刷盘的 WAL），保留内存态不动。 */
    private static Path crashCopy(Path dir, Path target) throws Exception {
        Files.createDirectories(target);
        Files.walk(dir).forEach(p -> {
            try {
                Path rel = dir.relativize(p);
                Path dst = target.resolve(rel.toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(dst);
                } else {
                    Files.copy(p, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        return target;
    }

    @Test
    void walRecoveryWithoutFlush(@TempDir Path dir, @TempDir Path crashDir) throws Exception {
        try (KvStore kv = KvStore.open(dir)) {
            for (int i = 0; i < 100; i++) {
                kv.put("k" + i, "v" + i);
            }
            // 内存态尚未刷盘：只拷 WAL 与目录骨架，模拟进程被杀
            crashCopy(dir, crashDir);
        }
        assertTrue(Files.size(crashDir.resolve("wal.log")) > 0);
        try (KvStore kv = KvStore.open(crashDir)) {
            for (int i = 0; i < 100; i++) {
                assertEquals("v" + i, kv.getString("k" + i));
            }
            assertNotNull(kv.recoveryReport());
            assertTrue(kv.recoveryReport().validFrames() >= 1);
            assertEquals(100, kv.scan(null, null, false, 1000).size());
        }
    }

    @Test
    void walTruncatedTailIsRecovered(@TempDir Path dir, @TempDir Path crashDir) throws Exception {
        try (KvStore kv = KvStore.open(dir, new Options().syncWrites(false))) {
            kv.put("a", "1");
            kv.put("b", "2");
            kv.put("c", "3");
            crashCopy(dir, crashDir);
        }
        Path wal = crashDir.resolve("wal.log");
        long len = Files.size(wal);
        assertTrue(len > 0);
        // 截断掉尾部 3 字节（半截帧）
        try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(wal,
                StandardOpenOption.WRITE)) {
            ch.truncate(len - 3);
        }
        try (KvStore kv = KvStore.open(crashDir)) {
            // 前三帧可重放，最后一帧损坏被截断；至少 a/b 在
            assertTrue(kv.recoveryReport().truncatedBytes() > 0);
            List<Entry> all = kv.scan(null, null, false, 100);
            assertTrue(all.size() >= 2);
        }
    }

    @Test
    void walGarbageTailIsTruncated(@TempDir Path dir, @TempDir Path crashDir) throws Exception {
        try (KvStore kv = KvStore.open(dir)) {
            kv.put("a", "1");
            crashCopy(dir, crashDir);
        }
        Path wal = crashDir.resolve("wal.log");
        if (Files.exists(wal)) {
            Files.write(wal, new byte[]{1, 2, 3, 4, 5, 6, 7}, StandardOpenOption.APPEND);
        }
        try (KvStore kv = KvStore.open(crashDir)) {
            assertEquals("1", kv.getString("a"));
            assertTrue(kv.recoveryReport().truncatedBytes() >= 7);
        }
    }

    @Test
    void snapshotIsolation() {
        try (KvStore kv = KvStore.inMemory()) {
            kv.put("a", "old");
            kv.put("b", "keep");
            Snapshot snap = kv.snapshot();
            kv.put("a", "new");
            kv.delete("b");
            kv.put("c", "added");

            assertEquals("old", s(snap.get(b("a"))));
            assertEquals("keep", s(snap.get(b("b"))));
            assertNull(snap.get(b("c")));
            List<Entry> scanned = snap.scan(null, null, false, 100);
            assertEquals(2, scanned.size());
            assertEquals("old", s(scanned.get(0).value()));

            // 最新视图
            assertEquals("new", kv.getString("a"));
            assertNull(kv.getString("b"));
            assertEquals("added", kv.getString("c"));
            snap.close();
        }
    }

    @Test
    void scanRangesForwardAndReverse() {
        try (KvStore kv = KvStore.inMemory()) {
            for (int i = 0; i < 10; i++) {
                kv.put(String.format("k%02d", i), "v" + i);
            }
            List<Entry> all = kv.scan(null, null, false, 100);
            assertEquals(10, all.size());
            assertEquals("k00", s(all.get(0).key()));
            assertEquals("k09", s(all.get(9).key()));

            List<Entry> range = kv.scan(b("k03"), b("k07"), false, 100);
            assertEquals(4, range.size());
            assertEquals("k03", s(range.get(0).key()));
            assertEquals("k06", s(range.get(3).key()));

            List<Entry> limited = kv.scan(null, null, false, 3);
            assertEquals(3, limited.size());

            List<Entry> rev = kv.scan(null, null, true, 100);
            assertEquals(10, rev.size());
            assertEquals("k09", s(rev.get(0).key()));
            assertEquals("k00", s(rev.get(9).key()));

            List<Entry> revRange = kv.scan(b("k03"), b("k07"), true, 100);
            assertEquals(4, revRange.size());
            assertEquals("k06", s(revRange.get(0).key()));
            assertEquals("k03", s(revRange.get(3).key()));
        }
    }

    @Test
    void scanPrefix() {
        try (KvStore kv = KvStore.inMemory()) {
            kv.put("user:1", "a");
            kv.put("user:2", "b");
            kv.put("order:1", "c");
            List<Entry> users = kv.scanPrefix(b("user:"), false, 100);
            assertEquals(2, users.size());
            assertEquals("user:1", s(users.get(0).key()));
            List<Entry> rev = kv.scanPrefix(b("user:"), true, 100);
            assertEquals("user:2", s(rev.get(0).key()));
        }
    }

    @Test
    void writeBatchAtomicAndOrdered() {
        try (KvStore kv = KvStore.inMemory()) {
            kv.put("a", "0");
            WriteBatch batch = new WriteBatch();
            batch.put(b("a"), b("1"));
            batch.put(b("a"), b("2"));
            batch.delete(b("b"));
            batch.put(b("c"), b("3"));
            kv.write(batch);
            assertEquals("2", kv.getString("a"));
            assertEquals("3", kv.getString("c"));
            assertNull(kv.getString("b"));
        }
    }

    @Test
    void deleteRangeDeletesInterval() {
        try (KvStore kv = KvStore.inMemory()) {
            for (int i = 0; i < 10; i++) {
                kv.put(String.format("k%02d", i), "v" + i);
            }
            int removed = kv.deleteRange(b("k02"), b("k05"));
            assertEquals(3, removed);
            assertEquals(7, kv.scan(null, null, false, 100).size());
            assertNull(kv.getString("k02"));
            assertEquals("v1", kv.getString("k01"));
            assertEquals("v5", kv.getString("k05"));
        }
    }

    @Test
    void persistenceAfterFlushAndCompact(@TempDir Path dir) {
        Options opt = new Options().memtableSize(2048).l0CompactionTrigger(2);
        try (KvStore kv = KvStore.open(dir, opt)) {
            for (int i = 0; i < 500; i++) {
                kv.put(String.format("key%04d", i), "value-" + i);
            }
            kv.flush();
            kv.compact();
            assertTrue(kv.verify().ok(), kv.verify().toString());
            // 删除一半再 flush + compact
            for (int i = 0; i < 500; i += 2) {
                kv.delete(String.format("key%04d", i));
            }
            kv.flush();
            kv.compact();
            assertTrue(kv.verify().ok(), kv.verify().toString());
        }
        try (KvStore kv = KvStore.open(dir, opt)) {
            for (int i = 0; i < 500; i++) {
                String expected = i % 2 == 0 ? null : "value-" + i;
                assertEquals(expected, kv.getString(String.format("key%04d", i)));
            }
            List<Entry> all = kv.scan(null, null, false, 1000);
            assertEquals(250, all.size());
        }
    }

    @Test
    void compactionWithOpenSnapshotPreservesSnapshotView(@TempDir Path dir) {
        Options opt = new Options().memtableSize(1024).l0CompactionTrigger(2);
        try (KvStore kv = KvStore.open(dir, opt)) {
            for (int i = 0; i < 200; i++) {
                kv.put("k" + i, "v1-" + i);
            }
            Snapshot snap = kv.snapshot();
            for (int i = 0; i < 200; i++) {
                kv.put("k" + i, "v2-" + i);
            }
            for (int i = 0; i < 50; i++) {
                kv.delete("k" + i);
            }
            kv.flush();
            kv.compact();
            // 快照仍看到 v1
            for (int i = 0; i < 200; i++) {
                assertEquals("v1-" + i, s(snap.get(b("k" + i))));
            }
            assertEquals(200, snap.scan(null, null, false, 1000).size());
            // 最新视图正确
            for (int i = 0; i < 200; i++) {
                String expected = i < 50 ? null : "v2-" + i;
                assertEquals(expected, kv.getString("k" + i));
            }
            snap.close();
            kv.compact();
            assertTrue(kv.verify().ok());
        }
    }

    @Test
    void reverseScanWithTombstonesAndLevels(@TempDir Path dir) {
        Options opt = new Options().memtableSize(1024).l0CompactionTrigger(2);
        try (KvStore kv = KvStore.open(dir, opt)) {
            int n = 300;
            for (int i = 0; i < n; i++) {
                kv.put(String.format("k%04d", i), "v" + i);
            }
            kv.flush();
            for (int i = 0; i < n; i += 3) {
                kv.delete(String.format("k%04d", i));
            }
            for (int i = 0; i < n; i += 5) {
                kv.put(String.format("k%04d", i), "updated" + i);
            }
            kv.flush();
            kv.compact();

            List<Entry> fwd = kv.scan(null, null, false, 1000);
            List<Entry> rev = kv.scan(null, null, true, 1000);
            assertEquals(fwd.size(), rev.size());
            for (int i = 0; i < fwd.size(); i++) {
                assertEquals(s(fwd.get(i).key()), s(rev.get(rev.size() - 1 - i).key()));
                assertEquals(s(fwd.get(i).value()), s(rev.get(rev.size() - 1 - i).value()));
            }
        }
    }

    @Test
    void verifyDetectsCorruptedBlock(@TempDir Path dir) throws Exception {
        try (KvStore kv = KvStore.open(dir)) {
            kv.put("a", "1");
            kv.put("b", "2");
            kv.flush();
        }
        Path sst = dir.resolve("sst");
        Path file;
        try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(sst, "*.sst")) {
            file = ds.iterator().next();
        }
        byte[] data = Files.readAllBytes(file);
        // footer 48 字节尾部：indexOff 在 footer+8，翻转 data block 区域中间字节
        int indexOff = Bytes.getInt(data, data.length - SSTableWriter.FOOTER_SIZE + 8);
        assertTrue(indexOff > 4);
        data[indexOff / 2] ^= 0x55;
        Files.write(file, data);
        try (KvStore kv = KvStore.open(dir)) {
            VerifyReport rep = kv.verify();
            assertFalse(rep.ok());
            assertFalse(rep.errors().isEmpty());
        }
    }

    @Test
    void backupAndRestore(@TempDir Path dir, @TempDir Path backup) {
        try (KvStore kv = KvStore.open(dir)) {
            for (int i = 0; i < 100; i++) {
                kv.put("k" + i, "v" + i);
            }
            kv.backup(backup);
        }
        try (KvStore restored = KvStore.open(backup)) {
            for (int i = 0; i < 100; i++) {
                assertEquals("v" + i, restored.getString("k" + i));
            }
            assertTrue(restored.verify().ok());
        }
    }

    @Test
    void metricsRecordOperations() {
        try (KvStore kv = KvStore.inMemory()) {
            kv.put("a", "1");
            kv.get(b("a"));
            kv.delete("a");
            kv.scan(null, null, false, 10);
            var snap = kv.metrics().snapshot();
            assertTrue((Long) snap.get("putCount") >= 1);
            assertTrue((Long) snap.get("getCount") >= 1);
            assertTrue((Long) snap.get("deleteCount") >= 1);
            assertTrue((Long) snap.get("scanCount") >= 1);
        }
    }

    /** 中间帧损坏时只丢该帧，其后的完好帧仍要重放（不得一遇坏帧就截断丢后续写入）。 */
    @Test
    void walCorruptMiddleFrameKeepsLaterFrames(@TempDir Path dir, @TempDir Path crashDir) throws Exception {
        try (KvStore kv = KvStore.open(dir, new Options().syncWrites(false))) {
            kv.put("k1", "v1");
            kv.put("k2", "v2");
            kv.put("k3", "v3");
            crashCopy(dir, crashDir);
        }
        Path wal = crashDir.resolve("wal.log");
        byte[] data = Files.readAllBytes(wal);
        assertTrue(data.length > 0);
        // 第一帧长度 → 第二帧起点
        int secondStart = Wal.HEADER + Bytes.getInt(data, 4);
        assertTrue(secondStart + Wal.HEADER < data.length, "应有至少三帧");
        // 翻转第二帧负载中的一个字节，使 CRC 失败但魔数仍完整
        data[secondStart + Wal.HEADER + 2] ^= 0x5A;
        Files.write(wal, data);

        try (KvStore kv = KvStore.open(crashDir)) {
            assertEquals("v1", kv.getString("k1"));
            assertNull(kv.getString("k2"), "损坏帧应被跳过");
            assertEquals("v3", kv.getString("k3"), "损坏帧之后的完好帧必须被重放");
            assertEquals(0L, kv.recoveryReport().truncatedBytes(), "中间坏帧不应截断文件尾部");
        }
    }

    /** CURRENT 丢失但 MANIFEST 还在（崩溃窗口）：按最新 MANIFEST 恢复，不得当空库把 SST 全删。 */
    @Test
    void currentMissingRecoversFromManifestInsteadOfWipingSst(@TempDir Path dir) throws Exception {
        try (KvStore kv = KvStore.open(dir)) {
            for (int i = 0; i < 20; i++) {
                kv.put("key" + i, "val" + i);
            }
            kv.flush();
        }
        Files.delete(dir.resolve("CURRENT"));
        try (KvStore kv = KvStore.open(dir)) {
            for (int i = 0; i < 20; i++) {
                assertEquals("val" + i, kv.getString("key" + i), "key" + i);
            }
            assertTrue(kv.verify().ok(), () -> kv.verify().toString());
        }
    }

    /** CURRENT 与 MANIFEST 全部缺失但 SST 仍在：拒绝按空库打开，避免静默销毁数据。 */
    @Test
    void refusesToOpenWhenCurrentAndManifestMissingButSstPresent(@TempDir Path dir) throws Exception {
        try (KvStore kv = KvStore.open(dir)) {
            kv.put("a", "1");
            kv.flush();
        }
        Files.delete(dir.resolve("CURRENT"));
        try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "MANIFEST-*")) {
            for (Path p : ds) {
                Files.delete(p);
            }
        }
        assertThrows(KvException.class, () -> KvStore.open(dir));
        try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(dir.resolve("sst"), "*.sst")) {
            assertTrue(ds.iterator().hasNext(), "拒绝打开时不得删除 SST");
        }
    }

    /** 每次写 MANIFEST 后清理旧版本，目录里只留当前一份。 */
    @Test
    void oldManifestsAreCleanedUp(@TempDir Path dir) throws Exception {
        try (KvStore kv = KvStore.open(dir)) {
            for (int i = 0; i < 5; i++) {
                kv.put("k" + i, "v" + i);
                kv.flush();
            }
            int manifests = 0;
            try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "MANIFEST-*")) {
                for (Path p : ds) {
                    if (!p.getFileName().toString().endsWith(".tmp")) {
                        manifests++;
                    }
                }
            }
            assertEquals(1, manifests, "旧 MANIFEST 应被清理");
        }
    }

    @Test
    void compactionPreservesDataAndSurvivesReopen(@TempDir Path dir) throws Exception {
        java.nio.charset.Charset utf8 = StandardCharsets.UTF_8;
        try (KvStore store = KvStore.open(dir)) {
            // 500 次写入压到 200 个唯一键：制造 SSTable 内与跨文件的重叠版本
            for (int i = 0; i < 500; i++) {
                store.put(("k" + (i % 200)).getBytes(utf8), ("v" + i).getBytes(utf8));
            }
            store.flush();
            store.compact();
            // compact 后每个键都在，且值是最后一次写入
            for (int i = 0; i < 200; i++) {
                byte[] v = store.get(("k" + i).getBytes(utf8));
                assertNotNull(v, "k" + i);
                assertEquals("v" + (i + (i < 100 ? 400 : 200)), new String(v, utf8), "k" + i);
            }
            VerifyReport report = store.verify();
            assertTrue(report.ok(), () -> report.toString());
        }
        // 重开后数据与完整性都在
        try (KvStore reopened = KvStore.open(dir)) {
            byte[] v = reopened.get("k7".getBytes(utf8));
            org.junit.jupiter.api.Assertions.assertNotNull(v);
            VerifyReport report = reopened.verify();
            assertTrue(report.ok(), () -> report.toString());
        }
    }
}
