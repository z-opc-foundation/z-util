package com.zifang.util.core.lang.collection;

/**
 * 区间边界类型（对标 Guava BoundType）。
 */
public enum BoundType {

    OPEN(false),

    CLOSED(true);

    final boolean inclusive;

    BoundType(boolean inclusive) {
        this.inclusive = inclusive;
    }

    public static BoundType forBoolean(boolean inclusive) {
        return inclusive ? CLOSED : OPEN;
    }
}
