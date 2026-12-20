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
 * SSTable 文件格式（小端序之外统一用网络序 int/long）：
 * <pre>
 * [data block 0][crc32 4]
 * ...
 * [index block][crc32 4]
 * [filter block][crc32 4]
 * [footer 40]
 * </pre>
 * data block：entries 前缀压缩（shared varint + unshared varint + 后缀 + seq 8 + flag 1 + valueLen varint + value）。
 * index block：count varint + (lastKeyLen varint + lastKey + offset 4 + size 4)*。
 * filter block：hashBits 4 + k 4 + bits[]。
 * footer：magic 4 + version 4 + indexOff 4 + indexSize 4 + filterOff 4 + filterSize 4 + numEntries 4 + minSeq 8 + maxSeq 8。
 */
final class SSTableWriter {

    static final int MAGIC = 0x5A4B5353; // "ZKSS"
    static final int VERSION = 1;
    static final int FOOTER_SIZE = 48;

    static final class BlockEntry {
        final InternalKey key;
        final byte[] value;

        BlockEntry(InternalKey key, byte[] value) {
            this.key = key;
            this.value = value;
        }
    }

    static final class IndexEntry {
        final byte[] lastKey;
        final long offset;
        final long size;

        IndexEntry(byte[] lastKey, long offset, long size) {
            this.lastKey = lastKey;
            this.offset = offset;
            this.size = size;
        }
    }

    static final class Encoded {
        final byte[] bytes;
        final List<IndexEntry> index;
        final int numEntries;
        final long minSeq;
        final long maxSeq;

        Encoded(byte[] bytes, List<IndexEntry> index, int numEntries, long minSeq, long maxSeq) {
            this.bytes = bytes;
            this.index = index;
            this.numEntries = numEntries;
            this.minSeq = minSeq;
            this.maxSeq = maxSeq;
        }
    }

    private SSTableWriter() {
    }

    static Encoded encode(List<BlockEntry> entries, int blockSize, int bloomBitsPerKey) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<IndexEntry> index = new ArrayList<>();
        List<byte[]> filterKeys = new ArrayList<>();
        long minSeq = Long.MAX_VALUE;
        long maxSeq = Long.MIN_VALUE;

        int pos = 0;
        int n = entries.size();
        while (pos < n) {
            byte[] prevKey = new byte[0];
            ByteArrayOutputStream block = new ByteArrayOutputStream();
            byte[] lastKey = new byte[0];
            int count = 0;
            while (pos < n) {
                BlockEntry e = entries.get(pos);
                byte[] k = e.key.key;
                int shared = Bytes.commonPrefix(prevKey, k);
                int unshared = k.length - shared;
                int entrySize = Bytes.varIntSize(shared) + Bytes.varIntSize(unshared) + unshared
                        + 8 + 1 + Bytes.varIntSize(e.value == null ? 0 : e.value.length)
                        + (e.value == null ? 0 : e.value.length);
                // 同一个 user key 的所有版本必须留在同一块，否则点查只读命中块会漏掉旧版本
                if (count > 0 && block.size() + entrySize > blockSize && Bytes.compare(k, lastKey) != 0) {
                    break;
                }
                Bytes.writeVarInt(block, shared);
                Bytes.writeVarInt(block, unshared);
                block.write(k, shared, unshared);
                byte[] seqBytes = new byte[8];
                Bytes.putLong(seqBytes, 0, e.key.seq);
                block.write(seqBytes, 0, 8);
                block.write(e.value == null ? 1 : 0);
                Bytes.writeVarInt(block, e.value == null ? 0 : e.value.length);
                if (e.value != null) {
                    block.write(e.value, 0, e.value.length);
                }
                filterKeys.add(k);
                prevKey = k;
                lastKey = k;
                minSeq = Math.min(minSeq, e.key.seq);
                maxSeq = Math.max(maxSeq, e.key.seq);
                count++;
                pos++;
            }
            byte[] payload = block.toByteArray();
            long offset = out.size();
            out.write(payload, 0, payload.length);
            writeCrc(out, payload);
            index.add(new IndexEntry(lastKey.clone(), offset, out.size() - offset));
        }

        ByteArrayOutputStream indexBlock = new ByteArrayOutputStream();
        Bytes.writeVarInt(indexBlock, index.size());
        for (IndexEntry ie : index) {
            Bytes.writeVarInt(indexBlock, ie.lastKey.length);
            indexBlock.write(ie.lastKey, 0, ie.lastKey.length);
            byte[] ints = new byte[8];
            Bytes.putInt(ints, 0, (int) ie.offset);
            Bytes.putInt(ints, 4, (int) ie.size);
            indexBlock.write(ints, 0, 8);
        }
        long indexOff = out.size();
        byte[] indexPayload = indexBlock.toByteArray();
        out.write(indexPayload, 0, indexPayload.length);
        writeCrc(out, indexPayload);
        long indexSize = out.size() - indexOff;

        BloomFilter bf = BloomFilter.create(filterKeys, bloomBitsPerKey);
        ByteArrayOutputStream filterBlock = new ByteArrayOutputStream();
        byte[] head = new byte[8];
        Bytes.putInt(head, 0, bf.numHashBits());
        Bytes.putInt(head, 4, bf.k());
        filterBlock.write(head, 0, 8);
        filterBlock.write(bf.bits(), 0, bf.bits().length);
        long filterOff = out.size();
        byte[] filterPayload = filterBlock.toByteArray();
        out.write(filterPayload, 0, filterPayload.length);
        writeCrc(out, filterPayload);
        long filterSize = out.size() - filterOff;

        byte[] footer = new byte[FOOTER_SIZE];
        Bytes.putInt(footer, 0, MAGIC);
        Bytes.putInt(footer, 4, VERSION);
        Bytes.putInt(footer, 8, (int) indexOff);
        Bytes.putInt(footer, 12, (int) indexSize);
        Bytes.putInt(footer, 16, (int) filterOff);
        Bytes.putInt(footer, 20, (int) filterSize);
        Bytes.putInt(footer, 24, n);
        Bytes.putLong(footer, 28, n == 0 ? 0 : minSeq);
        Bytes.putLong(footer, 36, n == 0 ? 0 : maxSeq);
        out.write(footer, 0, FOOTER_SIZE);

        return new Encoded(out.toByteArray(), index, n, n == 0 ? 0 : minSeq, n == 0 ? 0 : maxSeq);
    }

    static Encoded write(Path file, List<BlockEntry> entries, int blockSize, int bloomBitsPerKey) throws IOException {
        Encoded encoded = encode(entries, blockSize, bloomBitsPerKey);
        writeFileAtomically(file, encoded.bytes);
        return encoded;
    }

    static void writeCrc(ByteArrayOutputStream out, byte[] payload) {
        byte[] crc = new byte[4];
        Bytes.putInt(crc, 0, Bytes.crc32(payload));
        out.write(crc, 0, 4);
    }

    static void writeFileAtomically(Path file, byte[] data) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer buf = ByteBuffer.wrap(data);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
            ch.force(true);
        }
        Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static List<BlockEntry> decodeBlock(byte[] payload) {
        List<BlockEntry> out = new ArrayList<>();
        byte[] prevKey = new byte[0];
        int pos = 0;
        while (pos < payload.length) {
            int[] cur = new int[1];
            cur[0] = pos;
            int shared = Bytes.readVarInt(payload, pos, cur);
            pos = cur[0];
            int unshared = Bytes.readVarInt(payload, pos, cur);
            pos = cur[0];
            if (pos + unshared + 9 > payload.length) {
                throw new KvException("SST block 损坏");
            }
            byte[] key = new byte[shared + unshared];
            System.arraycopy(prevKey, 0, key, 0, shared);
            System.arraycopy(payload, pos, key, shared, unshared);
            pos += unshared;
            long seq = Bytes.getLong(payload, pos);
            pos += 8;
            int flag = payload[pos++] & 0xFF;
            int valueLen = Bytes.readVarInt(payload, pos, cur);
            pos = cur[0];
            byte[] value = null;
            if (flag == 0) {
                value = new byte[valueLen];
                System.arraycopy(payload, pos, value, 0, valueLen);
                pos += valueLen;
            }
            out.add(new BlockEntry(new InternalKey(key, seq), value));
            prevKey = key;
        }
        return out;
    }
}
