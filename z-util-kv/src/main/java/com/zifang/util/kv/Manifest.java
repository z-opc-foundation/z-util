package com.zifang.util.kv;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 版本清单：整份快照式 MANIFEST-xxxxxx + CURRENT 指针，写入全部走原子改名。
 * 文件格式：magic 4 + version 4 + lastSeq 8 + nextFileNumber 4 + numLevels 4
 * + 每级 [fileCount 4 + 文件*]
 * + 文件项 [number 4 + fileSize 8 + smallestKey(varint+bytes) + smallestSeq 8
 * + largestKey(varint+bytes) + largestSeq 8 + minSeq 8 + maxSeq 8] + crc32 4。
 */
final class Manifest {

    static final int MAGIC = 0x5A4B4D46; // "ZKMF"
    static final int VERSION = 1;
    static final int NUM_LEVELS = 4;

    static final class Version {
        final List<List<FileMeta>> levels;
        final long lastSeq;
        final int nextFileNumber;

        Version(List<List<FileMeta>> levels, long lastSeq, int nextFileNumber) {
            this.levels = levels;
            this.lastSeq = lastSeq;
            this.nextFileNumber = nextFileNumber;
        }

        static Version empty() {
            List<List<FileMeta>> levels = new ArrayList<>();
            for (int i = 0; i < NUM_LEVELS; i++) {
                levels.add(new ArrayList<>());
            }
            return new Version(levels, 0, 1);
        }

        int totalFiles() {
            int n = 0;
            for (List<FileMeta> level : levels) {
                n += level.size();
            }
            return n;
        }

        Version withLevels(List<List<FileMeta>> newLevels, long newLastSeq, int newNextFileNumber) {
            return new Version(newLevels, newLastSeq, newNextFileNumber);
        }
    }

    private Manifest() {
    }

    static byte[] encode(Version version) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] head = new byte[8];
        Bytes.putInt(head, 0, MAGIC);
        Bytes.putInt(head, 4, VERSION);
        out.write(head, 0, 8);
        writeLong(out, version.lastSeq);
        writeInt(out, version.nextFileNumber);
        writeInt(out, version.levels.size());
        for (List<FileMeta> level : version.levels) {
            writeInt(out, level.size());
            for (FileMeta fm : level) {
                writeInt(out, fm.number);
                writeLong(out, fm.fileSize);
                writeKey(out, fm.smallest);
                writeKey(out, fm.largest);
                writeLong(out, fm.minSeq);
                writeLong(out, fm.maxSeq);
            }
        }
        byte[] payload = out.toByteArray();
        byte[] result = new byte[payload.length + 4];
        System.arraycopy(payload, 0, result, 0, payload.length);
        Bytes.putInt(result, payload.length, Bytes.crc32(payload));
        return result;
    }

    static Version decode(byte[] data) {
        if (data.length < 12) {
            throw new KvException("MANIFEST 过短");
        }
        int magic = Bytes.getInt(data, 0);
        int version = Bytes.getInt(data, 4);
        if (magic != MAGIC || version != VERSION) {
            throw new KvException("MANIFEST magic/version 不符");
        }
        int crcOff = data.length - 4;
        int expected = Bytes.getInt(data, crcOff);
        int actual = Bytes.crc32(data, 0, crcOff);
        if (expected != actual) {
            throw new KvException("MANIFEST CRC 校验失败");
        }
        int pos = 8;
        long lastSeq = Bytes.getLong(data, pos);
        pos += 8;
        int nextFileNumber = Bytes.getInt(data, pos);
        pos += 4;
        int numLevels = Bytes.getInt(data, pos);
        pos += 4;
        if (numLevels < 0 || numLevels > 64) {
            throw new KvException("MANIFEST 层级数非法");
        }
        List<List<FileMeta>> levels = new ArrayList<>();
        for (int l = 0; l < numLevels; l++) {
            int count = Bytes.getInt(data, pos);
            pos += 4;
            List<FileMeta> files = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int number = Bytes.getInt(data, pos);
                pos += 4;
                long fileSize = Bytes.getLong(data, pos);
                pos += 8;
                DecodedKey smallest = readKey(data, pos);
                pos = smallest.nextPos;
                DecodedKey largest = readKey(data, pos);
                pos = largest.nextPos;
                long minSeq = Bytes.getLong(data, pos);
                pos += 8;
                long maxSeq = Bytes.getLong(data, pos);
                pos += 8;
                files.add(new FileMeta(l, number, fileSize, smallest.key, largest.key, minSeq, maxSeq));
            }
            levels.add(files);
        }
        return new Version(levels, lastSeq, nextFileNumber);
    }

    private static final class DecodedKey {
        final InternalKey key;
        final int nextPos;

        DecodedKey(InternalKey key, int nextPos) {
            this.key = key;
            this.nextPos = nextPos;
        }
    }

    private static DecodedKey readKey(byte[] data, int pos) {
        int[] cur = new int[1];
        cur[0] = pos;
        int len = Bytes.readVarInt(data, pos, cur);
        int p = cur[0];
        byte[] key = new byte[len];
        System.arraycopy(data, p, key, 0, len);
        p += len;
        long seq = Bytes.getLong(data, p);
        p += 8;
        return new DecodedKey(new InternalKey(key, seq), p);
    }

    private static void writeKey(ByteArrayOutputStream out, InternalKey key) {
        Bytes.writeVarInt(out, key.key.length);
        out.write(key.key, 0, key.key.length);
        writeLong(out, key.seq);
    }

    private static void writeInt(ByteArrayOutputStream out, int v) {
        byte[] b = new byte[4];
        Bytes.putInt(b, 0, v);
        out.write(b, 0, 4);
    }

    private static void writeLong(ByteArrayOutputStream out, long v) {
        byte[] b = new byte[8];
        Bytes.putLong(b, 0, v);
        out.write(b, 0, 8);
    }

    /** 写 MANIFEST-<n> 并原子替换 CURRENT。 */
    static void write(Path dir, Version version, int manifestNumber) throws IOException {
        Path manifestFile = dir.resolve(String.format("MANIFEST-%06d", manifestNumber));
        byte[] data = encode(version);
        Path tmp = manifestFile.resolveSibling(manifestFile.getFileName() + ".tmp");
        try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer buf = ByteBuffer.wrap(data);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
            ch.force(true);
        }
        Files.move(tmp, manifestFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        Path current = dir.resolve("CURRENT");
        Path currentTmp = dir.resolve("CURRENT.tmp");
        Files.write(currentTmp, (manifestFile.getFileName().toString() + "\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.move(currentTmp, current, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        // CURRENT 已切到新版本，清理旧 MANIFEST 快照（保留当前与被引用的临时文件）
        deleteOldManifests(dir, manifestFile.getFileName().toString());
    }

    private static void deleteOldManifests(Path dir, String keep) throws IOException {
        try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "MANIFEST-*")) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                if (name.endsWith(".tmp") || name.equals(keep)) {
                    continue;
                }
                Files.deleteIfExists(p);
            }
        }
    }

    static Version read(Path dir) throws IOException {
        Path current = dir.resolve("CURRENT");
        if (Files.exists(current)) {
            String name = new String(Files.readAllBytes(current), java.nio.charset.StandardCharsets.UTF_8).trim();
            if (name.isEmpty()) {
                throw new KvException("CURRENT 内容为空");
            }
            Path manifestFile = dir.resolve(name);
            if (!Files.exists(manifestFile)) {
                throw new KvException("CURRENT 指向不存在的 MANIFEST: " + name);
            }
            return decode(Files.readAllBytes(manifestFile));
        }
        // CURRENT 缺失：若目录里存在 MANIFEST-*（写 MANIFEST 后、原子切 CURRENT 前崩溃），
        // 取编号最大的一份恢复；仅当连 MANIFEST 都没有时才视为全新空库。
        // 绝不能直接返回空版本 —— 否则上层 cleanupOrphanSst 会把全部 SST 当孤儿删除，静默丢数据。
        Path latest = latestManifest(dir);
        if (latest == null) {
            return Version.empty();
        }
        return decode(Files.readAllBytes(latest));
    }

    /** 目录里编号最大的 MANIFEST-N（忽略 .tmp）；没有返回 null。 */
    private static Path latestManifest(Path dir) throws IOException {
        Path latest = null;
        int max = -1;
        try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "MANIFEST-*")) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                if (name.endsWith(".tmp")) {
                    continue;
                }
                try {
                    int n = Integer.parseInt(name.substring("MANIFEST-".length()));
                    if (n > max) {
                        max = n;
                        latest = p;
                    }
                } catch (NumberFormatException ignored) {
                    // 非 MANIFEST-N 命名的文件跳过
                }
            }
        }
        return latest;
    }
}
