package com.zifang.util.zlang.vm;

import java.util.ArrayList;
import java.util.List;

/** 区间值 a..b（含端点，步长 1） */
public final class ZRange {

    public final long from;
    public final long to;

    public ZRange(long from, long to) {
        this.from = from;
        this.to = to;
    }

    public long size() {
        return to >= from ? to - from + 1 : 0;
    }

    public List<Object> toList() {
        List<Object> list = new ArrayList<>();
        for (long v = from; v <= to; v++) {
            list.add(ZRuntime.narrow(v));
        }
        return list;
    }

    public boolean contains(long v) {
        return v >= from && v <= to;
    }

    @Override
    public String toString() {
        return from + ".." + to;
    }
}
