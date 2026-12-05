package com.zifang.util.core.ratelimit;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * 固定窗口限流器（z-gw 同名实现收编）。
 * <p>
 * 原理：把时间切成固定长度的窗口，每个窗口内最多放 {@code maxPermits} 个许可；窗口翻篇即清零。
 * 相比滑动窗口内存占用恒定（O(1)），代价是窗口边界处可能放出 2 倍突发。
 * <p>
 * 时钟可注入（{@link LongSupplier}，纳秒）：默认 {@code System::nanoTime}；
 * 注入后测试可以完全确定性地推进时间，不靠 {@code Thread.sleep}。
 * <p>
 * 线程安全：全部状态在 {@code synchronized} 内变更。
 */
public class FixedWindowRateLimiter implements RateLimiter {

    private final long windowNanos;
    private final int maxPermits;
    private final LongSupplier nanoClock;

    private long windowStart;
    private int used;

    public FixedWindowRateLimiter(long window, TimeUnit unit, int maxPermits) {
        this(window, unit, maxPermits, System::nanoTime);
    }

    public FixedWindowRateLimiter(long window, TimeUnit unit, int maxPermits, LongSupplier nanoClock) {
        if (maxPermits <= 0) throw new IllegalArgumentException("maxPermits must be > 0");
        if (window <= 0) throw new IllegalArgumentException("window must be > 0");
        if (nanoClock == null) throw new IllegalArgumentException("nanoClock must not be null");
        this.windowNanos = unit.toNanos(window);
        this.maxPermits = maxPermits;
        this.nanoClock = nanoClock;
        this.windowStart = nanoClock.getAsLong();
    }

    @Override
    public RateLimitDecision tryAcquire() {
        return tryAcquire(1);
    }

    @Override
    public synchronized RateLimitDecision tryAcquire(int permits) {
        if (permits <= 0) throw new IllegalArgumentException("permits must be > 0");
        if (permits > maxPermits) return RateLimitDecision.deny(windowNanos);

        long now = nanoClock.getAsLong();
        if (now - windowStart >= windowNanos) {
            windowStart = now;
            used = 0;
        }
        if (used + permits > maxPermits) {
            long retry = (windowStart + windowNanos) - now;
            return RateLimitDecision.deny(Math.max(retry, 0));
        }
        used += permits;
        return RateLimitDecision.allow(maxPermits - used);
    }
}
