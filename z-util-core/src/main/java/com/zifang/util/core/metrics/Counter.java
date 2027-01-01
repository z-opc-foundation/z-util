package com.zifang.util.core.metrics;

/**
 * 单调递增计数器。
 */
public interface Counter {

    /** 加一。 */
    default void increment() {
        add(1L);
    }

    /** 增加指定量（负值应被实现忽略或拒绝）。 */
    void add(long delta);

    /** 当前累计值。 */
    long count();
}
