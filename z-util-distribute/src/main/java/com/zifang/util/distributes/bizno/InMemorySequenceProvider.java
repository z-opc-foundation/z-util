package com.zifang.util.distributes.bizno;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 进程内序号来源（按 scope 各自从 1 递增）。
 * <p>
 * 适用：单机 / 测试 / 允许「重启后从 1 重新开始」的场景。
 * <b>跨重启不重号</b>请换成落库实现（DB 水位 + 唯一索引兜底），
 * 或直接用 {@link SnowflakeBizNoGenerator}（时间 + 节点位天然不重）。
 * <p>
 * 线程安全：{@link ConcurrentHashMap} + {@link AtomicLong}，线程安全。
 */
public class InMemorySequenceProvider implements SequenceProvider {

    private final Map<String, AtomicLong> counters = new ConcurrentHashMap<>();

    @Override
    public long next(String scope) {
        String key = scope == null ? "" : scope;
        return counters.computeIfAbsent(key, k -> new AtomicLong(0)).incrementAndGet();
    }

    /**
     * 把某 scope 的水位抬到至少 {@code floor}（对齐 z-biz 的「DB 水位抬 floorSeq」做法）。
     */
    public void raiseFloor(String scope, long floor) {
        String key = scope == null ? "" : scope;
        counters.computeIfAbsent(key, k -> new AtomicLong(0))
                .updateAndGet(current -> Math.max(current, floor));
    }

    /**
     * 当前水位（未取过号返回 0）。
     */
    public long current(String scope) {
        AtomicLong counter = counters.get(scope == null ? "" : scope);
        return counter == null ? 0L : counter.get();
    }
}
