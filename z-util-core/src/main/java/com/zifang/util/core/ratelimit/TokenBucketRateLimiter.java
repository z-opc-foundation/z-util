package com.zifang.util.core.ratelimit;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * 自研令牌桶限流器（对标 Guava RateLimiter / Bucket4j 经典算法）。
 * <p>
 * 原理：以恒定速率往桶里放令牌（{@code permitsPerSecond}），桶容量 = {@code burstCapacity}。
 * 每次取 {@code n} 个令牌：取到则通过；取不到则拒绝并告知需等多久。
 * <p>
 * 线程安全：{@code synchronized} 内使用 {@link AtomicLong} 维护状态，无锁竞争。
 * <p>
 * 公平性：默认非公平；高并发下桶内令牌可能被饿死（即"先到先取"近似 FIFO）。
 */
public class TokenBucketRateLimiter implements RateLimiter {

    private final long capacity;
    private final long permitsPerSecond;
    private final long intervalNanos;     // 1 个令牌的间隔
    private final AtomicLong storedPermits;
    private final AtomicLong nextFreeNanos = new AtomicLong(0);
    /**
     * 全局时钟（无锁），用于跨线程同步。
     */
    private final LongSupplier nanoClock;
    private final AtomicLong nowNanos;

    public TokenBucketRateLimiter(long permitsPerSecond, long burstCapacity) {
        this(permitsPerSecond, burstCapacity, System::nanoTime);
    }

    /**
     * @param nanoClock 纳秒时钟（默认 {@code System::nanoTime}）；注入后测试可确定性推进时间
     */
    public TokenBucketRateLimiter(long permitsPerSecond, long burstCapacity, LongSupplier nanoClock) {
        if (permitsPerSecond <= 0) throw new IllegalArgumentException("permitsPerSecond must be > 0");
        if (burstCapacity <= 0) throw new IllegalArgumentException("burstCapacity must be > 0");
        if (nanoClock == null) throw new IllegalArgumentException("nanoClock must not be null");
        this.permitsPerSecond = permitsPerSecond;
        this.capacity = burstCapacity;
        this.intervalNanos = 1_000_000_000L / permitsPerSecond;
        this.nanoClock = nanoClock;
        long now = nanoClock.getAsLong();
        this.nowNanos = new AtomicLong(now);
        // 初始即允许一次突发：桶初始装满（或者视为从构造时刻开始以满桶启动）
        this.storedPermits = new AtomicLong(burstCapacity);
        this.nextFreeNanos.set(now);
    }

    @Override
    public RateLimitDecision tryAcquire() {
        return tryAcquire(1);
    }

    @Override
    public RateLimitDecision tryAcquire(int permits) {
        if (permits <= 0) throw new IllegalArgumentException("permits must be > 0");
        synchronized (this) {
            long now = updateNow();
            long prevNext = nextFreeNanos.get();
            // 1) 计算可发放的令牌（从上次结算时刻到 now 之间累积的）
            long newPermits = Math.max(0L, (now - prevNext) / intervalNanos);
            long stored = Math.min(capacity, storedPermits.get() + newPermits);
            long newNext = newPermits > 0 ? prevNext + newPermits * intervalNanos : Math.min(prevNext, now);
            // 2) 尝试取
            if (stored >= permits) {
                stored -= permits;
                storedPermits.set(stored);
                nextFreeNanos.set(newNext);
                return RateLimitDecision.allow(stored);
            } else {
                // 不够：保留已积累（但被拒绝这次消费）的令牌，避免令牌被吞掉
                storedPermits.set(stored);
                nextFreeNanos.set(newNext);
                long need = permits - stored;
                long waitNanos = need * intervalNanos;
                return RateLimitDecision.deny(waitNanos);
            }
        }
    }

    private long updateNow() {
        // 始终单调递增
        long prev = nowNanos.get();
        long now = Math.max(nanoClock.getAsLong(), prev);
        nowNanos.set(now);
        return now;
    }
}
