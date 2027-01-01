package com.zifang.util.core.resilience;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class RetryTest {

    @Test
    public void testSucceedOnFirstAttempt() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String result = Retry.<String>builder().maxAttempts(3).build()
                .execute(() -> {
                    calls.incrementAndGet();
                    return "ok";
                });
        assertEquals("ok", result);
        assertEquals(1, calls.get());
    }

    @Test
    public void testRetryUntilSuccess() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String result = Retry.<String>builder()
                .maxAttempts(5)
                .backoff(new Retry.FixedBackoff(1))
                .build()
                .execute(() -> {
                    int n = calls.incrementAndGet();
                    if (n < 3) throw new RuntimeException("fail #" + n);
                    return "ok";
                });
        assertEquals("ok", result);
        assertEquals(3, calls.get());
    }

    @Test
    public void testExhaustRetriesRethrowsOriginalException() {
        AtomicInteger calls = new AtomicInteger();
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                Retry.<String>builder()
                        .maxAttempts(3)
                        .backoff(new Retry.FixedBackoff(1))
                        .build()
                        .execute(() -> {
                            calls.incrementAndGet();
                            throw new IllegalStateException("always fail");
                        }));
        assertEquals("always fail", ex.getMessage());
        assertEquals(3, calls.get());
    }

    @Test
    public void testRetryOnlyOnSpecifiedException() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String result = Retry.<String>builder()
                .maxAttempts(3)
                .backoff(new Retry.FixedBackoff(1))
                .retryOn(IllegalStateException.class)
                .build()
                .execute(() -> {
                    calls.incrementAndGet();
                    if (calls.get() == 1) throw new IllegalStateException("retry");
                    return "done";
                });
        assertEquals("done", result);
        assertEquals(2, calls.get());
    }

    @Test
    public void testNonRetryableExceptionStopsImmediately() {
        AtomicInteger calls = new AtomicInteger();
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                Retry.<String>builder()
                        .maxAttempts(3)
                        .backoff(new Retry.FixedBackoff(1))
                        .retryOn(IllegalStateException.class)
                        .build()
                        .execute(() -> {
                            calls.incrementAndGet();
                            throw new IllegalArgumentException("bad");
                        }));
        assertEquals("bad", ex.getMessage());
        assertEquals(1, calls.get());
    }

    @Test
    public void testRetryIfPredicate() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String result = Retry.<String>builder()
                .maxAttempts(4)
                .backoff(new Retry.FixedBackoff(0))
                .retryIf(e -> e.getMessage().contains("transient"))
                .build()
                .execute(() -> {
                    int n = calls.incrementAndGet();
                    if (n < 3) throw new RuntimeException("transient " + n);
                    return "ok";
                });
        assertEquals("ok", result);
        assertEquals(3, calls.get());
    }

    @Test
    public void testInterruptedActionPropagatesAndKeepsInterruptFlag() {
        AtomicInteger calls = new AtomicInteger();
        assertThrows(InterruptedException.class, () -> Retry.builder().maxAttempts(3)
                .backoff(new Retry.FixedBackoff(0)).build().execute(() -> {
                    calls.incrementAndGet();
                    throw new InterruptedException("stop");
                }));
        assertEquals(1, calls.get());
        assertTrue(Thread.interrupted());
    }

    @Test
    public void testBuilderRejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> Retry.builder().maxAttempts(0));
        assertThrows(NullPointerException.class, () -> Retry.builder().backoff(null));
        assertThrows(IllegalArgumentException.class, () -> Retry.builder().retryOn());
        assertThrows(NullPointerException.class, () -> Retry.builder().retryIf(null));
        assertThrows(IllegalArgumentException.class, () -> new Retry.FixedBackoff(-1));
        assertThrows(IllegalArgumentException.class,
                () -> new Retry.ExponentialBackoff(100, 0.5, 500));
        assertThrows(IllegalArgumentException.class,
                () -> new Retry.ExponentialBackoff(100, Double.NaN, 500));
    }

    @Test
    public void testExponentialBackoff() {
        Retry.ExponentialBackoff eb = new Retry.ExponentialBackoff(100, 2.0, 5000);
        assertEquals(100, eb.delayMillis(1));
        assertEquals(200, eb.delayMillis(2));
        assertEquals(400, eb.delayMillis(3));
        assertEquals(800, eb.delayMillis(4));
    }

    @Test
    public void testExponentialBackoffMaxCap() {
        Retry.ExponentialBackoff eb = new Retry.ExponentialBackoff(100, 2.0, 500);
        assertEquals(500, eb.delayMillis(10));
    }

    @Test
    public void testExponentialBackoffJitterBounds() {
        Retry.ExponentialBackoff eb = new Retry.ExponentialBackoff(100, 2.0, 5000, true);
        for (int i = 0; i < 200; i++) {
            long delay = eb.delayMillis(3);
            assertTrue(delay >= 200 && delay <= 400, "jitter out of range: " + delay);
        }
    }
}
