package com.zifang.util.kv;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * 倒序多路归并：来源均需给出倒序游标（用户键降序、同键序号升序）。
 * 每个用户键聚合所有来源的全部版本，取 seq <= readSeq 的最大序号版本；
 * 墓碑遮蔽旧版本但不产出。
 */
final class ReverseMergingIterator implements InternalIterator {

    private static final class Source {
        final InternalIterator it;
        boolean hasValue;

        Source(InternalIterator it) {
            this.it = it;
        }

        void advance() {
            hasValue = it.next();
        }
    }

    private static final class HeapItem {
        final Source source;

        HeapItem(Source source) {
            this.source = source;
        }
    }

    private static final class Version {
        final long seq;
        final byte[] value;

        Version(long seq, byte[] value) {
            this.seq = seq;
            this.value = value;
        }
    }

    private final PriorityQueue<HeapItem> heap;
    private final long readSeq;
    private byte[] currentKey;
    private byte[] currentValue;

    ReverseMergingIterator(List<InternalIterator> iterators, long readSeq) {
        this.readSeq = readSeq;
        this.heap = new PriorityQueue<>((a, b) -> {
            InternalKey ka = a.source.it.key();
            InternalKey kb = b.source.it.key();
            int c = Bytes.compare(ka.key, kb.key);
            if (c != 0) {
                return -c;
            }
            return Long.compare(ka.seq, kb.seq);
        });
        for (InternalIterator it : iterators) {
            Source s = new Source(it);
            s.advance();
            if (s.hasValue) {
                heap.add(new HeapItem(s));
            }
        }
    }

    @Override
    public boolean next() {
        while (!heap.isEmpty()) {
            byte[] groupKey = heap.peek().source.it.key().key;
            List<Version> versions = new ArrayList<>();
            while (!heap.isEmpty() && Bytes.compare(heap.peek().source.it.key().key, groupKey) == 0) {
                HeapItem item = heap.poll();
                InternalKey k = item.source.it.key();
                byte[] v = item.source.it.value();
                if (k.seq <= readSeq) {
                    versions.add(new Version(k.seq, v));
                }
                item.source.advance();
                if (item.source.hasValue) {
                    heap.add(item);
                }
            }
            long bestSeq = -1;
            byte[] bestValue = null;
            for (Version ver : versions) {
                if (ver.seq > bestSeq) {
                    bestSeq = ver.seq;
                    bestValue = ver.value;
                }
            }
            if (bestSeq >= 0 && bestValue != null) {
                currentKey = groupKey;
                currentValue = bestValue;
                return true;
            }
        }
        currentKey = null;
        currentValue = null;
        return false;
    }

    @Override
    public InternalKey key() {
        return currentKey == null ? null : new InternalKey(currentKey, 0);
    }

    @Override
    public byte[] value() {
        return currentValue;
    }

    @Override
    public boolean sameDirection() {
        return false;
    }
}
