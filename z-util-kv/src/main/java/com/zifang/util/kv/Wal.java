package com.zifang.util.kv;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 追加式 WAL：帧格式 [magic 4][payloadLen 4][crc32 4][payload]。
 * payload = seqBase 8 + count 4 + count 个 (type 1 + keyLen varint + key + valueLen varint + value)。
 * 恢复时只重放 seq > 已落盘 seq 的条目，遇到半截/损坏尾帧即截断文件。
 */
final class Wal {

    static final int MAGIC = 0x5A4B574C; // "ZKWL"
    static final int HEADER = 12;
    /** 单帧负载上限：超过视为坏帧，避免恶意/损坏的 len 触发巨额分配。 */
    static final int MAX_FRAME_PAYLOAD = 64 * 1024 * 1024;
    /** 重放时顺序读缓冲大小。 */
    private static final int READ_CHUNK = 64 * 1024;

    static final class ReplayResult {
        long lastSeq;
        int validFrames;
        int skippedFrames;
        long truncatedBytes;

        ReplayResult(long lastSeq, int validFrames, int skippedFrames, long truncatedBytes) {
            this.lastSeq = lastSeq;
            this.validFrames = validFrames;
            this.skippedFrames = skippedFrames;
            this.truncatedBytes = truncatedBytes;
        }
    }

    private final Path path;
    private final boolean sync;
    private FileChannel channel;
    private long bytesWritten;

    Wal(Path path, boolean sync) throws IOException {
        this.path = path;
        this.sync = sync;
        this.channel = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.READ);
        this.channel.position(this.channel.size());
        this.bytesWritten = this.channel.size();
    }

    static byte[] encodeFrame(long seqBase, List<WriteBatch.Op> ops) {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        byte[] seqBytes = new byte[8];
        Bytes.putLong(seqBytes, 0, seqBase);
        payload.write(seqBytes, 0, 8);
        byte[] countBytes = new byte[4];
        Bytes.putInt(countBytes, 0, ops.size());
        payload.write(countBytes, 0, 4);
        for (WriteBatch.Op op : ops) {
            payload.write(op.type);
            Bytes.writeVarInt(payload, op.key.length);
            payload.write(op.key, 0, op.key.length);
            if (op.type == WriteBatch.TYPE_PUT) {
                Bytes.writeVarInt(payload, op.value.length);
                payload.write(op.value, 0, op.value.length);
            } else {
                Bytes.writeVarInt(payload, 0);
            }
        }
        byte[] p = payload.toByteArray();
        byte[] frame = new byte[HEADER + p.length];
        Bytes.putInt(frame, 0, MAGIC);
        Bytes.putInt(frame, 4, p.length);
        Bytes.putInt(frame, 8, Bytes.crc32(p));
        System.arraycopy(p, 0, frame, HEADER, p.length);
        return frame;
    }

    void append(byte[] frame) throws IOException {
        long start = channel.size();
        ByteBuffer buf = ByteBuffer.wrap(frame);
        long pos = start;
        try {
            while (buf.hasRemaining()) {
                pos += channel.write(buf, pos);
            }
        } catch (IOException e) {
            // 局部写会留下半截帧；若不回滚，后续 append 会接在半截帧后面，
            // 使整条 WAL 从该处起无法按帧解析。回滚到写前长度，保持帧边界完整。
            try {
                channel.truncate(start);
            } catch (IOException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        }
        if (sync) {
            channel.force(false);
        }
        bytesWritten = pos;
    }

    void reset() throws IOException {
        channel.truncate(0);
        channel.position(0);
        if (sync) {
            channel.force(false);
        }
        bytesWritten = 0;
    }

    long size() {
        return bytesWritten;
    }

    void close() throws IOException {
        channel.close();
    }

    /**
     * 恢复：按帧顺序流式扫描 WAL（不整文件读入内存），只接受 seq > alreadyPersistedSeq 的条目。
     * 损坏帧只跳过该帧并向后按魔数重同步，后续完好帧仍被重放；只有尾部无法再同步的残片才截断。
     * 返回重放条目的最高序号与诊断计数。
     */
    static ReplayResult replay(Path path, long alreadyPersistedSeq, List<ReplayedOp> out) throws IOException {
        if (!Files.exists(path)) {
            return new ReplayResult(alreadyPersistedSeq, 0, 0, 0);
        }
        long fileSize = Files.size(path);
        long lastGoodEnd = 0;
        long scanPos = 0;
        int validFrames = 0;
        int skippedFrames = 0;
        long lastSeq = alreadyPersistedSeq;
        try (FileChannel ch = FileChannel.open(path, StandardOpenOption.READ)) {
            byte[] header = new byte[HEADER];
            while (scanPos >= 0 && scanPos + HEADER <= fileSize) {
                ParsedFrame frame = tryParseFrame(ch, scanPos, fileSize, header);
                if (frame == null) {
                    // 坏帧（魔数/长度/CRC/结构）：向后找下一个帧起点重同步，
                    // 避免中间坏帧把后续已确认写入一并丢弃。
                    scanPos = findNextFrame(ch, scanPos + 1, fileSize);
                    continue;
                }
                boolean anyApplied = false;
                for (ReplayedOp op : frame.ops) {
                    if (op.seq > alreadyPersistedSeq) {
                        out.add(op);
                        anyApplied = true;
                        lastSeq = Math.max(lastSeq, op.seq);
                    }
                }
                if (anyApplied) {
                    validFrames++;
                } else {
                    skippedFrames++;
                }
                lastGoodEnd = frame.end;
                scanPos = frame.end;
            }
        }
        long truncated = fileSize - lastGoodEnd;
        if (truncated > 0) {
            try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "rw")) {
                raf.setLength(lastGoodEnd);
            }
        }
        return new ReplayResult(lastSeq, validFrames, skippedFrames, truncated);
    }

    private static final class ParsedFrame {
        final List<ReplayedOp> ops;
        final long end;

        ParsedFrame(List<ReplayedOp> ops, long end) {
            this.ops = ops;
            this.end = end;
        }
    }

    /** 尝试解析 pos 处的一帧；魔数/长度/CRC/负载结构任一不合法返回 null。 */
    private static ParsedFrame tryParseFrame(FileChannel ch, long pos, long fileSize,
                                             byte[] header) throws IOException {
        if (!readFully(ch, pos, header)) {
            return null;
        }
        int magic = Bytes.getInt(header, 0);
        int len = Bytes.getInt(header, 4);
        int crc = Bytes.getInt(header, 8);
        if (magic != MAGIC || len < 0 || len > MAX_FRAME_PAYLOAD) {
            return null;
        }
        long frameEnd = pos + HEADER + (long) len;
        if (frameEnd > fileSize) {
            return null;
        }
        byte[] payload = new byte[len];
        if (!readFully(ch, pos + HEADER, payload)) {
            return null;
        }
        if (Bytes.crc32(payload) != crc) {
            return null;
        }
        return parsePayload(payload, frameEnd);
    }

    private static ParsedFrame parsePayload(byte[] payload, long frameEnd) {
        if (payload.length < 12) {
            return null;
        }
        long seqBase = Bytes.getLong(payload, 0);
        int count = Bytes.getInt(payload, 8);
        int p = 12;
        if (seqBase < 0 || count < 0) {
            return null;
        }
        // 每条至少 3 字节（type 1 + keyLen varint 1 + valLen varint 1），
        // 据此封顶 count，拒绝不可信 count 触发的预分配/巨量循环。
        if (count > (payload.length - p) / 3) {
            return null;
        }
        List<ReplayedOp> ops = new ArrayList<>(Math.min(count, 1024));
        int[] cur = new int[1];
        for (int i = 0; i < count; i++) {
            if (p >= payload.length) {
                return null;
            }
            byte type = payload[p++];
            cur[0] = p;
            int keyLen;
            try {
                keyLen = Bytes.readVarInt(payload, p, cur);
            } catch (KvException e) {
                return null;
            }
            p = cur[0];
            if (keyLen < 0 || p + keyLen > payload.length) {
                return null;
            }
            byte[] key = new byte[keyLen];
            System.arraycopy(payload, p, key, 0, keyLen);
            p += keyLen;
            cur[0] = p;
            int valLen;
            try {
                valLen = Bytes.readVarInt(payload, p, cur);
            } catch (KvException e) {
                return null;
            }
            p = cur[0];
            if (valLen < 0 || p + valLen > payload.length) {
                return null;
            }
            byte[] value = null;
            if (type == WriteBatch.TYPE_PUT) {
                value = new byte[valLen];
                System.arraycopy(payload, p, value, 0, valLen);
            }
            p += valLen;
            ops.add(new ReplayedOp(seqBase + i, type, key, value));
        }
        if (p != payload.length) {
            return null;
        }
        return new ParsedFrame(ops, frameEnd);
    }

    /** 从 from 起向后扫描帧魔数，返回下一个候选帧起点；没有返回 -1。 */
    private static long findNextFrame(FileChannel ch, long from, long fileSize) throws IOException {
        long lastHeaderPos = fileSize - HEADER;
        if (from > lastHeaderPos) {
            return -1;
        }
        byte[] chunk = new byte[READ_CHUNK + 3];
        long at = from;
        while (at <= lastHeaderPos) {
            int want = (int) Math.min(chunk.length, fileSize - at);
            if (want < 4) {
                return -1;
            }
            byte[] read = want == chunk.length ? chunk : new byte[want];
            if (!readFully(ch, at, read)) {
                return -1;
            }
            for (int i = 0; i + 4 <= read.length; i++) {
                if ((read[i] & 0xFF) == ((MAGIC >>> 24) & 0xFF)
                        && (read[i + 1] & 0xFF) == ((MAGIC >>> 16) & 0xFF)
                        && (read[i + 2] & 0xFF) == ((MAGIC >>> 8) & 0xFF)
                        && (read[i + 3] & 0xFF) == (MAGIC & 0xFF)) {
                    long candidate = at + i;
                    if (candidate <= lastHeaderPos) {
                        return candidate;
                    }
                }
            }
            if (read.length < chunk.length) {
                return -1;
            }
            at += read.length - 3;
        }
        return -1;
    }

    /** 从文件 pos 处读满 dst；不足返回 false。 */
    private static boolean readFully(FileChannel ch, long pos, byte[] dst) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(dst);
        long at = pos;
        while (buf.hasRemaining()) {
            int n = ch.read(buf, at);
            if (n < 0) {
                return false;
            }
            at += n;
        }
        return true;
    }

    static final class ReplayedOp {
        final long seq;
        final byte type;
        final byte[] key;
        final byte[] value;

        ReplayedOp(long seq, byte type, byte[] key, byte[] value) {
            this.seq = seq;
            this.type = type;
            this.key = key;
            this.value = value;
        }
    }
}
