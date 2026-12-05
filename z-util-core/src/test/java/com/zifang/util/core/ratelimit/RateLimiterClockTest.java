package com.zifang.util.core.ratelimit;

import org.junit.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 时钟注入的确定性测试：不靠 {@code Thread.sleep}，直接推进注入的纳秒时钟。
 * <p>
 * 三个限流器都必须「该拦的拦住 + 时间推进后放行」，两侧都测 —— 只测放行等于没测。
 */
public class RateLimiterClockTest {

    private static final long ONE_SECOND = TimeUnit.SECONDS.toNanos(1);

    @Test
    public void fixedWindow_blocksThenReleasesAfterWindow() {
        AtomicLong clock = new AtomicLong(0L);
        FixedWindowRateLimiter rl = new FixedWindowRateLimiter(1, TimeUnit.SECONDS, 2, clock::get);

        assertTrue(rl.tryAcquire().isAllowed());
        assertTrue(rl.tryAcquire().isAllowed());
        assertFalse("窗口内第 3 个必须被拒", rl.tryAcquire().isAllowed());

        clock.addAndGet(ONE_SECOND);
        assertTrue("窗口翻篇后必须放行", rl.tryAcquire().isAllowed());
    }

    @Test
    public void fixedWindow_retryAfterPointsAtWindowEnd() {
        AtomicLong clock = new AtomicLong(0L);
        FixedWindowRateLimiter rl = new FixedWindowRateLimiter(1, TimeUnit.SECONDS, 1, clock::get);

        assertTrue(rl.tryAcquire().isAllowed());
        RateLimitDecision denied = rl.tryAcquire();
        assertFalse(denied.isAllowed());
        assertTrue("retry-after 应等于剩余窗口长度", denied.getRetryAfterNanos() > 0);
        assertTrue("retry-after 不应超过一个窗口", denied.getRetryAfterNanos() <= ONE_SECOND);
    }

    @Test
    public void slidingWindow_blocksThenReleasesAfterWindow() {
        AtomicLong clock = new AtomicLong(0L);
        SlidingWindowRateLimiter rl = new SlidingWindowRateLimiter(1, TimeUnit.SECONDS, 2, clock::get);

        assertTrue(rl.tryAcquire().isAllowed());
        assertTrue(rl.tryAcquire().isAllowed());
        assertFalse("窗口内第 3 个必须被拒", rl.tryAcquire().isAllowed());

        clock.addAndGet(ONE_SECOND);
        assertTrue("滑出窗口后必须放行", rl.tryAcquire().isAllowed());
    }

    @Test
    public void tokenBucket_refillsByInjectedClock() {
        AtomicLong clock = new AtomicLong(ONE_SECOND);   // 起点给足一个令牌周期
        TokenBucketRateLimiter rl = new TokenBucketRateLimiter(1, 1, clock::get);

        assertTrue("桶里应有 1 个令牌", rl.tryAcquire().isAllowed());
        assertFalse("令牌耗尽后必须被拒", rl.tryAcquire().isAllowed());

        clock.addAndGet(ONE_SECOND);
        assertTrue("推进一个周期后必须补 1 个令牌", rl.tryAcquire().isAllowed());
    }

    @Test
    public void defaultConstructorsStillUseSystemClock() {
        // 默认构造不能被时钟注入改造破坏：真实时钟下立即可用
        assertTrue(new FixedWindowRateLimiter(1, TimeUnit.SECONDS, 1).tryAcquire().isAllowed());
        assertTrue(new SlidingWindowRateLimiter(1, TimeUnit.SECONDS, 1).tryAcquire().isAllowed());
        assertTrue(new TokenBucketRateLimiter(10, 5).tryAcquire().isAllowed());
    }
}
