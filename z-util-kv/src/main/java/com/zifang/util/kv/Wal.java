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
        ByteBuffer buf = ByteBuffer.wrap(frame);
        long pos = channel.size();
        while (buf.hasRemaining()) {
            pos += channel.write(buf, pos);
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
     * 恢复：读取整份 WAL，只接受 seq > alreadyPersistedSeq 的条目；遇到损坏帧停止并截断。
     * 返回重放条目的最高序号与诊断计数。
     */
    static ReplayResult replay(Path path, long alreadyPersistedSeq, List<ReplayedOp> out) throws IOException {
        if (!Files.exists(path)) {
            return new ReplayResult(alreadyPersistedSeq, 0, 0, 0);
        }
        byte[] all = Files.readAllBytes(path);
        int pos = 0;
        int validFrames = 0;
        int skippedFrames = 0;
        long lastSeq = alreadyPersistedSeq;
        while (pos + HEADER <= all.length) {
            int magic = Bytes.getInt(all, pos);
            int len = Bytes.getInt(all, pos + 4);
            int crc = Bytes.getInt(all, pos + 8);
            if (magic != MAGIC || len < 0 || pos + HEADER + len > all.length) {
                break;
            }
            int actualCrc = Bytes.crc32(all, pos + HEADER, len);
            if (actualCrc != crc) {
                break;
            }
            int p = pos + HEADER;
            int end = p + len;
            if (p + 12 > end) {
                break;
            }
            long seqBase = Bytes.getLong(all, p);
            int count = Bytes.getInt(all, p + 8);
            p += 12;
            if (count < 0 || seqBase < 0) {
                break;
            }
            // 解析帧内全部条目，校验长度后再决定是否采纳
            List<ReplayedOp> ops = new ArrayList<>(count);
            int[] cur = new int[1];
            boolean ok = true;
            for (int i = 0; i < count; i++) {
                if (p >= end) {
                    ok = false;
                    break;
                }
                byte type = all[p++];
                cur[0] = p;
                int keyLen;
                try {
                    keyLen = Bytes.readVarInt(all, p, cur);
                } catch (KvException e) {
                    ok = false;
                    break;
                }
                p = cur[0];
                if (keyLen < 0 || p + keyLen > end) {
                    ok = false;
                    break;
                }
                byte[] key = new byte[keyLen];
                System.arraycopy(all, p, key, 0, keyLen);
                p += keyLen;
                cur[0] = p;
                int valLen;
                try {
                    valLen = Bytes.readVarInt(all, p, cur);
                } catch (KvException e) {
                    ok = false;
                    break;
                }
                p = cur[0];
                if (valLen < 0 || p + valLen > end) {
                    ok = false;
                    break;
                }
                byte[] value = null;
                if (type == WriteBatch.TYPE_PUT) {
                    value = new byte[valLen];
                    System.arraycopy(all, p, value, 0, valLen);
                }
                p += valLen;
                ops.add(new ReplayedOp(seqBase + i, type, key, value));
            }
            if (!ok || p != end) {
                break;
            }
            boolean anyApplied = false;
            for (int i = 0; i < ops.size(); i++) {
                ReplayedOp op = ops.get(i);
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
            pos = end;
        }
        long truncated = all.length - pos;
        if (truncated > 0) {
            try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "rw")) {
                raf.setLength(pos);
            }
        }
        return new ReplayResult(lastSeq, validFrames, skippedFrames, truncated);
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
