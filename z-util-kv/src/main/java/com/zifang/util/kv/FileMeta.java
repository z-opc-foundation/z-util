package com.zifang.util.kv;

/** 一个 SST 文件的元数据。 */
final class FileMeta {

    final int level;
    final int number;
    final long fileSize;
    final InternalKey smallest;
    final InternalKey largest;
    final long minSeq;
    final long maxSeq;

    FileMeta(int level, int number, long fileSize, InternalKey smallest, InternalKey largest,
             long minSeq, long maxSeq) {
        this.level = level;
        this.number = number;
        this.fileSize = fileSize;
        this.smallest = smallest;
        this.largest = largest;
        this.minSeq = minSeq;
        this.maxSeq = maxSeq;
    }

    FileMeta withLevel(int newLevel) {
        return new FileMeta(newLevel, number, fileSize, smallest, largest, minSeq, maxSeq);
    }

    boolean overlaps(byte[] minKey, byte[] maxKey) {
        return Bytes.compare(largest.key, minKey) >= 0 && Bytes.compare(smallest.key, maxKey) <= 0;
    }
}
