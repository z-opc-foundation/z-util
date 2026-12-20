package com.zifang.util.kv;

import java.util.List;

/**
 * 一致性快照：固定 seq 读视图。快照存活期间，压缩会保留所有 seq > 快照 seq 的版本，
 * 并保留每个键在快照 seq 下的最新可见版本，因此快照读与创建时刻结果一致。
 */
public final class Snapshot implements AutoCloseable {

    private final KvStore store;
    private final long seq;
    private volatile boolean closed;

    Snapshot(KvStore store, long seq) {
        this.store = store;
        this.seq = seq;
    }

    public long seq() {
        return seq;
    }

    public byte[] get(byte[] key) {
        ensureOpen();
        return store.getAtLocked(key, seq);
    }

    public List<Entry> scan(byte[] lower, byte[] upper, boolean reverse, int limit) {
        ensureOpen();
        return store.scanAtLocked(lower, upper, reverse, limit, seq);
    }

    public List<Entry> scanPrefix(byte[] prefix, boolean reverse, int limit) {
        ensureOpen();
        return store.scanPrefixAtLocked(prefix, reverse, limit, seq);
    }

    private void ensureOpen() {
        if (closed) {
            throw new KvException("快照已关闭");
        }
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            store.releaseSnapshot(this);
        }
    }
}
