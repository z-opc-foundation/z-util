package com.zifang.util.core.pattern.pool;

import org.junit.jupiter.api.Test;

import java.util.NoSuchElementException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * ConcurrentObjectPool：线程本地快路径、最大容量与超时、等待者直接交接、清理与关闭。
 */
public class ConcurrentObjectPoolTest {

    private static final class CountingFactory implements PooledObjectFactory<Object> {
        final AtomicInteger created = new AtomicInteger();
        final AtomicInteger destroyed = new AtomicInteger();
        final boolean valid;

        CountingFactory(boolean valid) {
            this.valid = valid;
        }

        @Override
        public PooledObject<Object> makeObject() {
            return new PooledObject<>(new Object());
        }

        @Override
        public void destroyObject(PooledObject<Object> p) {
            destroyed.incrementAndGet();
        }

        @Override
        public boolean validateObject(PooledObject<Object> p) {
            return valid;
        }

        @Override
        public void activateObject(PooledObject<Object> p) {
        }

        @Override
        public void passivateObject(PooledObject<Object> p) {
        }
    }

    private static ConcurrentObjectPool<Object> newPool(CountingFactory factory, int maxTotal, int maxWaitMillis) {
        PoolConfig config = new PoolConfig();
        config.setMaxTotal(maxTotal);
        config.setMaxIdle(maxTotal);
        config.setMinIdle(0);
        config.setTestOnBorrow(true);
        config.setMaxWaitMillis(maxWaitMillis);
        config.setDurationBetweenEvictionRuns(-1L);
        return new ConcurrentObjectPool<>(factory, config);
    }

    @Test
    public void borrowReturnReusesEntryAndTracksCounts() throws Exception {
        CountingFactory factory = new CountingFactory(true);
        ConcurrentObjectPool<Object> pool = newPool(factory, 2, 1000);
        try {
            PooledObject<Object> first = pool.borrowEntry();
            assertNotNull(first);
            assertEquals(1, pool.getNumActive());
            assertEquals(0, pool.getNumIdle());
            assertEquals(1, pool.getNumTotal());
            assertEquals(1L, first.getBorrowCount());

            pool.returnEntry(first);
            assertEquals(0, pool.getNumActive());
            assertEquals(1, pool.getNumIdle());

            PooledObject<Object> second = pool.borrowEntry();
            assertSame(first, second, "归还后的条目应被复用");
            assertEquals(2L, second.getBorrowCount());
            assertEquals(1L, second.getUseCount());
            pool.returnEntry(second);
            assertEquals(0, factory.destroyed.get());
        } finally {
            pool.close();
        }
        assertEquals(1, factory.destroyed.get());
    }

    @Test
    public void capacityLimitAndBorrowTimeout() throws Exception {
        CountingFactory factory = new CountingFactory(true);
        ConcurrentObjectPool<Object> pool = newPool(factory, 1, 80);
        try {
            PooledObject<Object> held = pool.borrowEntry();
            long start = System.nanoTime();
            try {
                pool.borrowEntry();
                fail("达到 maxTotal 且无空闲条目应超时");
            } catch (NoSuchElementException expected) {
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                assertTrue( elapsedMs >= 50L, "应在等待超时后抛出，实际 " + elapsedMs + "ms");
            }
            assertEquals(1, pool.getNumTotal());
            pool.returnEntry(held);
            PooledObject<Object> again = pool.borrowEntry();
            assertSame(held, again);
            pool.returnEntry(again);
        } finally {
            pool.close();
        }
    }

    @Test
    public void waiterReceivesHandoffDirectly() throws Exception {
        CountingFactory factory = new CountingFactory(true);
        ConcurrentObjectPool<Object> pool = newPool(factory, 1, 2000);
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch acquired = new CountDownLatch(1);
        AtomicReference<PooledObject<Object>> workerEntry = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        try {
            PooledObject<Object> held = pool.borrowEntry();
            Thread worker = new Thread(() -> {
                workerStarted.countDown();
                try {
                    workerEntry.set(pool.borrowEntry());
                    acquired.countDown();
                } catch (Throwable t) {
                    error.set(t);
                }
            });
            worker.start();
            assertTrue(workerStarted.await(2, TimeUnit.SECONDS));
            // 等待工作线程进入 handoffQueue 阻塞
            long deadline = System.currentTimeMillis() + 2000;
            while (pool.getNumWaiters() == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(5L);
            }
            assertTrue( pool.getNumWaiters() >= 1, "工作线程应已进入等待");
            pool.returnEntry(held);
            assertTrue(acquired.await(2, TimeUnit.SECONDS));
            worker.join(2000L);
            assertEquals(null, error.get());
            assertSame(held, workerEntry.get());
            assertEquals(0, pool.getNumWaiters());
            pool.returnEntry(workerEntry.get());
        } finally {
            pool.close();
        }
    }

    @Test
    public void invalidBorrowEntryIsDestroyedAndReplaced() throws Exception {
        CountingFactory factory = new CountingFactory(false);
        ConcurrentObjectPool<Object> pool = newPool(factory, 2, 500);
        try {
            try {
                pool.borrowEntry();
                fail("校验失败的条目不应被借出");
            } catch (NoSuchElementException expected) {
                // 条目创建后校验失败被销毁，随后无可用条目直至超时
            }
            assertTrue(factory.destroyed.get() >= 1);
        } finally {
            pool.close();
        }
    }

    @Test
    public void clearAndCloseDestroyEntries() throws Exception {
        CountingFactory factory = new CountingFactory(true);
        ConcurrentObjectPool<Object> pool = newPool(factory, 3, 100);
        PooledObject<Object> entry = pool.borrowEntry();
        pool.returnEntry(entry);
        assertEquals(1, pool.getNumIdle());
        pool.clear();
        assertEquals(0, pool.getNumTotal());
        assertEquals(1, factory.destroyed.get());

        PooledObject<Object> second = pool.borrowEntry();
        pool.close();
        assertEquals(0, pool.getNumTotal());
        assertEquals(2, factory.destroyed.get());
        try {
            pool.borrowEntry();
            fail("关闭后借用应失败");
        } catch (IllegalStateException expected) {
            // expected
        }
        assertNotNull(second);
    }
}
