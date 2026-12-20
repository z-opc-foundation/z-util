package com.zifang.util.kv;

/**
 * 内部键：用户键 + 序号。排序口径 = 用户键按无符号字节升序，同用户键按序号降序（新版本在前）。
 * 所有版本（含墓碑）退休时由压缩按活跃快照裁剪。
 */
final class InternalKey implements Comparable<InternalKey> {

    final byte[] key;
    final long seq;

    InternalKey(byte[] key, long seq) {
        this.key = key;
        this.seq = seq;
    }

    static int compare(byte[] keyA, long seqA, byte[] keyB, long seqB) {
        int c = Bytes.compare(keyA, keyB);
        if (c != 0) {
            return c;
        }
        return Long.compare(seqB, seqA);
    }

    @Override
    public int compareTo(InternalKey o) {
        return compare(key, seq, o.key, o.seq);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof InternalKey)) {
            return false;
        }
        InternalKey other = (InternalKey) o;
        return seq == other.seq && Bytes.compare(key, other.key) == 0;
    }

    @Override
    public int hashCode() {
        return 31 * java.util.Arrays.hashCode(key) + Long.hashCode(seq);
    }
}
