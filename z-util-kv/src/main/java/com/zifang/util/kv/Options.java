package com.zifang.util.kv;

/**
 * 引擎参数。默认值面向嵌入式单实例：写批同步落 WAL（sync=true），memtable 4MB 触发 flush，
 * L0 达到 4 个文件触发自动压缩，SST 数据块 4KB。
 */
public final class Options {

    public static final int DEFAULT_BLOCK_SIZE = 4096;
    public static final long DEFAULT_MEMTABLE_SIZE = 4L * 1024 * 1024;
    public static final int DEFAULT_L0_COMPACTION_TRIGGER = 4;
    public static final long DEFAULT_TARGET_FILE_SIZE = 4L * 1024 * 1024;
    public static final int DEFAULT_BLOOM_BITS_PER_KEY = 10;

    boolean syncWrites = true;
    int blockSize = DEFAULT_BLOCK_SIZE;
    long memtableSize = DEFAULT_MEMTABLE_SIZE;
    int l0CompactionTrigger = DEFAULT_L0_COMPACTION_TRIGGER;
    long targetFileSize = DEFAULT_TARGET_FILE_SIZE;
    int bloomBitsPerKey = DEFAULT_BLOOM_BITS_PER_KEY;
    long slowOpThresholdNanos = 50_000_000L;

    public Options syncWrites(boolean sync) {
        this.syncWrites = sync;
        return this;
    }

    public Options blockSize(int blockSize) {
        if (blockSize < 64) {
            throw new KvException("blockSize 过小: " + blockSize);
        }
        this.blockSize = blockSize;
        return this;
    }

    public Options memtableSize(long bytes) {
        if (bytes < 1024) {
            throw new KvException("memtableSize 过小: " + bytes);
        }
        this.memtableSize = bytes;
        return this;
    }

    public Options l0CompactionTrigger(int trigger) {
        if (trigger < 1) {
            throw new KvException("l0CompactionTrigger 须 >= 1");
        }
        this.l0CompactionTrigger = trigger;
        return this;
    }

    public Options targetFileSize(long bytes) {
        if (bytes < 1024) {
            throw new KvException("targetFileSize 过小: " + bytes);
        }
        this.targetFileSize = bytes;
        return this;
    }

    public Options bloomBitsPerKey(int bits) {
        if (bits < 0) {
            throw new KvException("bloomBitsPerKey 须 >= 0");
        }
        this.bloomBitsPerKey = bits;
        return this;
    }

    public Options slowOpThresholdNanos(long nanos) {
        this.slowOpThresholdNanos = nanos;
        return this;
    }

    public boolean syncWrites() {
        return syncWrites;
    }

    public int blockSize() {
        return blockSize;
    }

    public long memtableSize() {
        return memtableSize;
    }

    public int l0CompactionTrigger() {
        return l0CompactionTrigger;
    }

    public long targetFileSize() {
        return targetFileSize;
    }

    public int bloomBitsPerKey() {
        return bloomBitsPerKey;
    }

    public long slowOpThresholdNanos() {
        return slowOpThresholdNanos;
    }
}
