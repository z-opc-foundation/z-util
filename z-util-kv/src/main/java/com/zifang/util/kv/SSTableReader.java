package com.zifang.util.kv;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 只读 SSTable：打开时载入索引与布隆过滤器，数据块按需读并逐块校验 CRC。 */
final class SSTableReader implements AutoCloseable {

    private final Path path;
    private final FileChannel channel;
    private final long fileSize;
    private final List<SSTableWriter.IndexEntry> index;
    private final byte[] filterBits;
    private final int filterHashBits;
    private final int filterK;
    private final int numEntries;
    private final long minSeq;
    private final long maxSeq;
    private final BloomFilter bloom;

    private SSTableReader(Path path, FileChannel channel, long fileSize, List<SSTableWriter.IndexEntry> index,
                          byte[] filterBits, int filterHashBits, int filterK,
                          int numEntries, long minSeq, long maxSeq) {
        this.path = path;
        this.channel = channel;
        this.fileSize = fileSize;
        this.index = index;
        this.filterBits = filterBits;
        this.filterHashBits = filterHashBits;
        this.filterK = filterK;
        this.numEntries = numEntries;
        this.minSeq = minSeq;
        this.maxSeq = maxSeq;
        this.bloom = new BloomFilter(filterBits, filterHashBits, filterK);
    }

    static SSTableReader open(Path path) throws IOException {
        FileChannel ch = FileChannel.open(path, StandardOpenOption.READ);
        try {
            long size = ch.size();
            if (size < SSTableWriter.FOOTER_SIZE) {
                throw new KvException("SST 文件过小: " + path);
            }
            byte[] footer = readFully(ch, size - SSTableWriter.FOOTER_SIZE, SSTableWriter.FOOTER_SIZE);
            int magic = Bytes.getInt(footer, 0);
            int version = Bytes.getInt(footer, 4);
            if (magic != SSTableWriter.MAGIC) {
                throw new KvException("SST magic 不符: " + path);
            }
            if (version != SSTableWriter.VERSION) {
                throw new KvException("SST version 不支持: " + version);
            }
            long indexOff = Bytes.getInt(footer, 8) & 0xFFFFFFFFL;
            long indexSize = Bytes.getInt(footer, 12) & 0xFFFFFFFFL;
            long filterOff = Bytes.getInt(footer, 16) & 0xFFFFFFFFL;
            long filterSize = Bytes.getInt(footer, 20) & 0xFFFFFFFFL;
            int numEntries = Bytes.getInt(footer, 24);
            long minSeq = Bytes.getLong(footer, 28);
            long maxSeq = Bytes.getLong(footer, 36);

            byte[] indexPayload = readVerifiedBlock(ch, indexOff, indexSize);
            List<SSTableWriter.IndexEntry> index = decodeIndex(indexPayload);

            byte[] filterPayload = readVerifiedBlock(ch, filterOff, filterSize);
            if (filterPayload.length < 8) {
                throw new KvException("SST filter block 损坏");
            }
            int hashBits = Bytes.getInt(filterPayload, 0);
            int k = Bytes.getInt(filterPayload, 4);
            byte[] bits = new byte[filterPayload.length - 8];
            System.arraycopy(filterPayload, 8, bits, 0, bits.length);

            return new SSTableReader(path, ch, size, index, bits, hashBits, k, numEntries, minSeq, maxSeq);
        } catch (IOException | RuntimeException e) {
            ch.close();
            throw e;
        }
    }

    private static List<SSTableWriter.IndexEntry> decodeIndex(byte[] payload) {
        List<SSTableWriter.IndexEntry> out = new ArrayList<>();
        int[] cur = new int[1];
        int pos = 0;
        int count = Bytes.readVarInt(payload, pos, cur);
        pos = cur[0];
        for (int i = 0; i < count; i++) {
            int keyLen = Bytes.readVarInt(payload, pos, cur);
            pos = cur[0];
            if (pos + keyLen + 8 > payload.length) {
                throw new KvException("SST index 损坏");
            }
            byte[] lastKey = new byte[keyLen];
            System.arraycopy(payload, pos, lastKey, 0, keyLen);
            pos += keyLen;
            long off = Bytes.getInt(payload, pos) & 0xFFFFFFFFL;
            long sz = Bytes.getInt(payload, pos + 4) & 0xFFFFFFFFL;
            pos += 8;
            out.add(new SSTableWriter.IndexEntry(lastKey, off, sz));
        }
        return out;
    }

    private static byte[] readVerifiedBlock(FileChannel ch, long offset, long size) throws IOException {
        if (size < 4 || offset + size > ch.size()) {
            throw new KvException("SST block 越界");
        }
        byte[] raw = readFully(ch, offset, (int) size);
        int payloadLen = raw.length - 4;
        int expected = Bytes.getInt(raw, payloadLen);
        int actual = Bytes.crc32(raw, 0, payloadLen);
        if (expected != actual) {
            throw new KvException("SST block CRC 校验失败 offset=" + offset);
        }
        byte[] payload = new byte[payloadLen];
        System.arraycopy(raw, 0, payload, 0, payloadLen);
        return payload;
    }

    private static byte[] readFully(FileChannel ch, long offset, int len) throws IOException {
        byte[] data = new byte[len];
        ByteBuffer buf = ByteBuffer.wrap(data);
        long pos = offset;
        while (buf.hasRemaining()) {
            int n = ch.read(buf, pos);
            if (n < 0) {
                throw new EOFException("SST 文件被截断");
            }
            pos += n;
        }
        return data;
    }

    Path path() {
        return path;
    }

    long fileSize() {
        return fileSize;
    }

    int numEntries() {
        return numEntries;
    }

    long minSeq() {
        return minSeq;
    }

    long maxSeq() {
        return maxSeq;
    }

    boolean mayContain(byte[] userKey) {
        if (filterBits.length == 0) {
            return true;
        }
        return bloom.mayContain(userKey);
    }

    /** 找出第一个 lastKey >= userKey 的索引项下标；没有则返回 -1。 */
    private int findBlock(byte[] userKey) {
        int lo = 0;
        int hi = index.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int c = Bytes.compare(index.get(mid).lastKey, userKey);
            if (c < 0) {
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return lo < index.size() ? lo : -1;
    }

    private List<SSTableWriter.BlockEntry> readBlock(int blockIdx) throws IOException {
        SSTableWriter.IndexEntry ie = index.get(blockIdx);
        byte[] payload = readVerifiedBlock(channel, ie.offset, ie.size);
        return SSTableWriter.decodeBlock(payload);
    }

    Lookup get(byte[] userKey, long readSeq) throws IOException {
        if (numEntries == 0 || !mayContain(userKey)) {
            return Lookup.NOT_FOUND;
        }
        int blockIdx = findBlock(userKey);
        if (blockIdx < 0) {
            return Lookup.NOT_FOUND;
        }
        List<SSTableWriter.BlockEntry> entries = readBlock(blockIdx);
        for (SSTableWriter.BlockEntry e : entries) {
            int c = Bytes.compare(e.key.key, userKey);
            if (c < 0) {
                continue;
            }
            if (c > 0) {
                break;
            }
            if (e.key.seq <= readSeq) {
                return e.value == null ? Lookup.TOMBSTONE : Lookup.found(e.value);
            }
        }
        return Lookup.NOT_FOUND;
    }

    static final class Lookup {
        static final Lookup NOT_FOUND = new Lookup(false, null);
        static final Lookup TOMBSTONE = new Lookup(true, null);
        final boolean found;
        final byte[] value;

        private Lookup(boolean found, byte[] value) {
            this.found = found;
            this.value = value;
        }

        static Lookup found(byte[] value) {
            return new Lookup(true, value);
        }
    }

    InternalIterator iterator() {
        return new BlockIterator(false);
    }

    InternalIterator reverseIterator() {
        return new BlockIterator(true);
    }

    /** 按块顺序遍历；reverse 时块序与块内条目序都反转。 */
    private final class BlockIterator implements InternalIterator {
        private final boolean reverse;
        private int nextBlockIdx;
        private List<SSTableWriter.BlockEntry> block = Collections.emptyList();
        private int entryIdx;
        private boolean started;
        private InternalKey current;
        private byte[] currentValue;

        BlockIterator(boolean reverse) {
            this.reverse = reverse;
            this.nextBlockIdx = reverse ? index.size() - 1 : 0;
        }

        @Override
        public boolean next() {
            try {
                if (started) {
                    entryIdx += reverse ? -1 : 1;
                }
                started = true;
                while (true) {
                    if (entryIdx >= 0 && entryIdx < block.size()) {
                        SSTableWriter.BlockEntry e = block.get(entryIdx);
                        current = e.key;
                        currentValue = e.value;
                        return true;
                    }
                    if (!loadNextBlock()) {
                        current = null;
                        currentValue = null;
                        return false;
                    }
                }
            } catch (IOException e) {
                throw new KvException("SST 读取失败: " + path, e);
            }
        }

        private boolean loadNextBlock() throws IOException {
            if (nextBlockIdx < 0 || nextBlockIdx >= index.size()) {
                return false;
            }
            block = readBlock(nextBlockIdx);
            nextBlockIdx += reverse ? -1 : 1;
            entryIdx = reverse ? block.size() - 1 : 0;
            return true;
        }

        @Override
        public InternalKey key() {
            return current;
        }

        @Override
        public byte[] value() {
            return currentValue;
        }

        @Override
        public boolean sameDirection() {
            return !reverse;
        }
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
