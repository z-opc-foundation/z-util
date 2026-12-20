package com.zifang.util.kv;

import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/** 内存表：按内部键排序（用户键升序、序号降序），value 为 null 表示墓碑。 */
final class MemTable {

    private final TreeMap<InternalKey, byte[]> map = new TreeMap<>();
    private long approximateSize;

    void put(byte[] key, long seq, byte[] value) {
        InternalKey ik = new InternalKey(key, seq);
        byte[] old = map.put(ik, value);
        if (old == null) {
            approximateSize += key.length + (value == null ? 0 : value.length) + 40;
        } else {
            approximateSize += (value == null ? 0 : value.length) - (old == null ? 0 : old.length);
        }
    }

    long approximateSize() {
        return approximateSize;
    }

    int count() {
        return map.size();
    }

    boolean isEmpty() {
        return map.isEmpty();
    }

    /** 返回指定用户键在 readSeq 下的最新版本；value 为 null 表示墓碑或不存在（用 found 区分）。 */
    Lookup lookup(byte[] userKey, long readSeq) {
        InternalKey probe = new InternalKey(userKey, readSeq);
        Map.Entry<InternalKey, byte[]> e = map.ceilingEntry(probe);
        if (e == null) {
            return Lookup.NOT_FOUND;
        }
        InternalKey ik = e.getKey();
        if (Bytes.compare(ik.key, userKey) != 0) {
            return Lookup.NOT_FOUND;
        }
        byte[] v = e.getValue();
        return v == null ? Lookup.TOMBSTONE : Lookup.found(v);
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

    CumulativeIterator iterator() {
        return new CumulativeIterator(map.entrySet().iterator(), true);
    }

    CumulativeIterator reverseIterator() {
        return new CumulativeIterator(map.descendingMap().entrySet().iterator(), false);
    }

    /** 复用 JDK TreeMap 迭代器的内存表游标：next/prev 均为同方向移动（reverse 时内部已按倒序）。 */
    static final class CumulativeIterator implements InternalIterator {
        private final Iterator<Map.Entry<InternalKey, byte[]>> it;
        private final boolean forward;
        private InternalKey current;
        private byte[] value;

        CumulativeIterator(Iterator<Map.Entry<InternalKey, byte[]>> it, boolean forward) {
            this.it = it;
            this.forward = forward;
        }

        @Override
        public boolean next() {
            if (!it.hasNext()) {
                current = null;
                value = null;
                return false;
            }
            Map.Entry<InternalKey, byte[]> e = it.next();
            current = e.getKey();
            value = e.getValue();
            return true;
        }

        @Override
        public InternalKey key() {
            return current;
        }

        @Override
        public byte[] value() {
            return value;
        }

        @Override
        public boolean sameDirection() {
            return forward;
        }
    }
}
