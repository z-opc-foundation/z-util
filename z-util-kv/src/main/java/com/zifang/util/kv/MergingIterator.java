package com.zifang.util.kv;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * 多路归并迭代器：按内部键（用户键升序、序号降序）合并多个来源，
 * 过滤 seq > readSeq 的条目（快照读），只产出每个用户键的最高可见版本，墓碑不产出但会遮蔽旧版本。
 */
final class MergingIterator implements InternalIterator {

    private static final class Source {
        final InternalIterator it;
        volatile boolean hasValue;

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

    private final PriorityQueue<HeapItem> heap;
    private final long readSeq;
    private InternalKey current;
    private byte[] currentValue;

    MergingIterator(List<InternalIterator> iterators, long readSeq) {
        this.readSeq = readSeq;
        this.heap = new PriorityQueue<>((a, b) -> InternalKey.compare(
                a.source.it.key().key, a.source.it.key().seq,
                b.source.it.key().key, b.source.it.key().seq));
        for (InternalIterator it : iterators) {
            Source s = new Source(it);
            advanceVisible(s);
            if (s.hasValue) {
                heap.add(new HeapItem(s));
            }
        }
    }

    /** 推进到下一个 seq <= readSeq 的条目。 */
    private void advanceVisible(Source s) {
        while (true) {
            s.advance();
            if (!s.hasValue) {
                return;
            }
            if (s.it.key().seq <= readSeq) {
                return;
            }
        }
    }

    @Override
    public boolean next() {
        while (!heap.isEmpty()) {
            HeapItem top = heap.poll();
            Source s = top.source;
            InternalKey k = s.it.key();
            byte[] v = s.it.value();
            advanceVisible(s);
            if (s.hasValue) {
                heap.add(new HeapItem(s));
            }
            byte[] userKey = k.key;
            // 同一个用户键只取最高序号（堆顶最新）；其余版本直接丢弃
            while (!heap.isEmpty() && Bytes.compare(heap.peek().source.it.key().key, userKey) == 0) {
                HeapItem dup = heap.poll();
                advanceVisible(dup.source);
                if (dup.source.hasValue) {
                    heap.add(new HeapItem(dup.source));
                }
            }
            if (v == null) {
                // 墓碑：遮蔽旧版本但不产出
                continue;
            }
            current = new InternalKey(userKey, k.seq);
            currentValue = v;
            return true;
        }
        current = null;
        currentValue = null;
        return false;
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
        return true;
    }
}
