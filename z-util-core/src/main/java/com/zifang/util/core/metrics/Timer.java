package com.zifang.util.core.metrics;

import java.util.function.Supplier;

/**
 * 耗时统计器（纳秒口径）。
 */
public interface Timer {

    /** 记录一次耗时（纳秒，负值按 0 处理）。 */
    void recordNanos(long nanos);

    /** 记录一次任务执行耗时并返回。 */
    default void record(Runnable task) {
        long start = System.nanoTime();
        try {
            task.run();
        } finally {
            recordNanos(System.nanoTime() - start);
        }
    }

    /** 记录一次返回值任务执行耗时并返回结果。 */
    default <T> T record(Supplier<T> task) {
        long start = System.nanoTime();
        try {
            return task.get();
        } finally {
            recordNanos(System.nanoTime() - start);
        }
    }

    /** 累计记录次数。 */
    long count();

    /** 累计耗时（纳秒）。 */
    long totalNanos();
}
