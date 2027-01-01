package com.zifang.util.core.pattern.cache;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 缓存审计项回归：加载单飞、加载不持锁、覆盖旧值 REPLACED、refreshAfterWrite、asMap 快照、WTiny 读刷新与统计。
 */
public class CacheAuditRegressionTest {

    @Test
    public void memoryCache_singleFlightAndLoaderRunsOutsideLock() throws Exception {
        Cache<String, String> cache = CacheBuilder.<String, String>newBuilder()
                .name("single-flight")
                .build();
        try {
            CountDownLatch loaderStarted = new CountDownLatch(1);
            CountDownLatch releaseLoader = new CountDownLatch(1);
            AtomicInteger loads = new AtomicInteger();
            ExecutorService pool = Executors.newFixedThreadPool(3);
            try {
                Future<String> f1 = pool.submit(() -> cache.get("k", key -> {
                    loads.incrementAndGet();
                    loaderStarted.countDown();
                    try {
                        releaseLoader.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return "v";
                }));
                assertTrue(loaderStarted.await(5, TimeUnit.SECONDS));

                // loader 执行期间，对其它 key 的读写不应被缓存锁阻塞
                Future<?> otherKey = pool.submit(() -> {
                    cache.put("other", "x");
                    assertEquals("x", cache.get("other"));
                });
                otherKey.get(2, TimeUnit.SECONDS);

                Future<String> f2 = pool.submit(() -> cache.get("k", key -> {
                    loads.incrementAndGet();
                    return "v2";
                }));
                releaseLoader.countDown();
                assertEquals("v", f1.get(5, TimeUnit.SECONDS));
                assertEquals("v", f2.get(5, TimeUnit.SECONDS));
                assertEquals(1, loads.get(), "并发同 key 加载应合并为单飞");
                assertEquals("v", cache.get("k"));
            } finally {
                pool.shutdownNow();
            }
        } finally {
            cache.shutdown();
        }
    }

    @Test
    public void memoryCache_overwriteFiresReplacedAndAsMapIsDetachedSnapshot() {
        AtomicReference<RemovalListener.RemovalCause> cause = new AtomicReference<>();
        Cache<String, String> cache = CacheBuilder.<String, String>newBuilder()
                .name("replaced-snapshot")
                .addListener(n -> cause.compareAndSet(null, n.getCause()))
                .build();
        try {
            cache.put("k", "v1");
            java.util.Map<String, String> snapshot = cache.asMap();
            cache.put("k", "v2");
            assertEquals(RemovalListener.RemovalCause.REPLACED, cause.get());
            assertEquals("v1", snapshot.get("k"), "asMap 应为只读快照，不随后续写入变化");
            assertThrows(UnsupportedOperationException.class, () -> snapshot.put("x", "y"));
        } finally {
            cache.shutdown();
        }
    }

    @Test
    public void loadingCache_refreshAfterWriteReturnsOldValueAndReloadsAsync() throws Exception {
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch reloaded = new CountDownLatch(1);
        LoadingCache<String, String> cache = CacheBuilder.<String, String>newBuilder()
                .name("refresh")
                .refreshAfterWrite(Duration.ofMillis(30))
                .build(key -> {
                    int n = loads.incrementAndGet();
                    if (n >= 2) {
                        reloaded.countDown();
                    }
                    return "v" + n;
                });
        try {
            assertEquals("v1", cache.get("k"));
            Thread.sleep(60);
            String duringRefresh = cache.get("k");
            assertEquals("v1", duringRefresh, "refreshAfterWrite 应先返回旧值");
            assertTrue(reloaded.await(5, TimeUnit.SECONDS), "应异步触发重新加载");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            String latest = duringRefresh;
            while (System.nanoTime() < deadline) {
                latest = cache.get("k");
                if ("v2".equals(latest)) {
                    break;
                }
                Thread.sleep(10);
            }
            assertEquals("v2", latest);
            assertEquals(2, loads.get());
        } finally {
            cache.shutdown();
        }
    }

    @Test
    public void wtinyLfu_statsNeverNullAndOverwriteFiresReplaced() {
        AtomicReference<RemovalListener.RemovalCause> cause = new AtomicReference<>();
        Cache<String, String> cache = CacheBuilder.<String, String>newBuilder()
                .name("wtiny-regression")
                .algorithm(CacheBuilder.Algorithm.WTINYLFU)
                .maximumSize(16)
                .addListener(n -> cause.compareAndSet(null, n.getCause()))
                .build();
        try {
            assertNotNull(cache.stats(), "stats() 不应返回 null");
            assertEquals(0, cache.stats().hitCount());
            cache.put("k", "v1");
            cache.put("k", "v2");
            assertEquals("v2", cache.get("k"));
            assertEquals(RemovalListener.RemovalCause.REPLACED, cause.get());
        } finally {
            cache.shutdown();
        }
    }
}
