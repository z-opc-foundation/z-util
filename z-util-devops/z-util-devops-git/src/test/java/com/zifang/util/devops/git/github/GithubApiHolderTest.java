package com.zifang.util.devops.git.github;

import com.zifang.util.devops.git.github.config.GithubConfig;
import com.zifang.util.devops.git.github.holder.GithubApiHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * GithubApiHolder 单例持有者测试
 */

/**
 * GithubApiHolderTest类。
 */
public class GithubApiHolderTest {

    @AfterEach
    /**
     * tearDown方法。
     */
    public void tearDown() {
        // 恢复默认实例，避免影响其他测试
        try {
            GithubApiHolder.reset();
        } catch (Exception ignored) {
        }
    }

    @Test
    /**
     * testGetInstance方法。
     */
    public void testGetInstance() {
        GithubApiHolder instance = GithubApiHolder.getInstance();
        assertNotNull(instance);
    }

    @Test
    /**
     * testGetInstanceReturnsSameInstance方法。
     */
    public void testGetInstanceReturnsSameInstance() {
        GithubApiHolder a = GithubApiHolder.getInstance();
        GithubApiHolder b = GithubApiHolder.getInstance();
        assertSame(a, b);
    }

    @Test
    /**
     * testInitWithConfig方法。
     */
    public void testInitWithConfig() {
        GithubConfig config = GithubConfig.of("test-token", "https://api.github.com");
        GithubApiHolder.init(config);

        GithubApiHolder holder = GithubApiHolder.getInstance();
        assertNotNull(holder.getGithub());
        assertNotNull(holder.getConfig());
        assertEquals("test-token", holder.getConfig().getToken());
        assertEquals("https://api.github.com", holder.getConfig().getApiUrl());
    }

    @Test
    /**
     * testInitThrowsWhenAlreadyInitialized方法。
     */
    public void testInitThrowsWhenAlreadyInitialized() {
        GithubConfig config = GithubConfig.of("test-token", "https://api.github.com");
        GithubApiHolder.init(config);

        try {
            GithubApiHolder.init(config);
            fail("Expected IllegalStateException");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("already been initialized"));
        }
    }

    @Test
    /**
     * testReset方法。
     */
    public void testReset() {
        GithubConfig config = GithubConfig.of("test-token", "https://api.github.com");
        GithubApiHolder.init(config);
        GithubApiHolder.reset();

        GithubApiHolder newInstance = GithubApiHolder.getInstance();
        assertNotNull(newInstance);
    }

    @Test
    /**
     * testGetGithub方法。
     */
    public void testGetGithub() {
        GithubConfig config = GithubConfig.of("test-token");
        GithubApiHolder.init(config);
        assertNotNull(GithubApiHolder.getInstance().getGithub());
    }

    @Test
    /**
     * testGetConfig方法。
     */
    public void testGetConfig() {
        GithubConfig config = GithubConfig.of("my-token", "https://github.example.com/api/v3");
        GithubApiHolder.init(config);
        assertEquals(config, GithubApiHolder.getInstance().getConfig());
    }

    @Test
    /**
     * testInitWithEnterpriseUrl方法。
     */
    public void testInitWithEnterpriseUrl() {
        GithubConfig config = GithubConfig.of("enterprise-token", "https://github.mycompany.com/api/v3");
        GithubApiHolder.init(config);

        assertEquals("enterprise-token", holder().getConfig().getToken());
        assertEquals("https://github.mycompany.com/api/v3", holder().getConfig().getApiUrl());
    }

    private GithubApiHolder holder() {
        return GithubApiHolder.getInstance();
    }
    @Test
    public void testDefaultHolderProvidesAnonymousClient() {
        GithubApiHolder.reset();
        GithubApiHolder holder = GithubApiHolder.getInstance();
        assertNotNull(holder.getGithub());
        assertNotNull(GithubApiWrapper.repo());
        assertNull(holder.getConfig());
    }

    @Test
    public void testConcurrentInitOnlyOneWins() throws Exception {
        GithubApiHolder.reset();
        int threads = 8;
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(threads);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger success = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger already = new java.util.concurrent.atomic.AtomicInteger();
        Thread[] workers = new Thread[threads];
        for (int i = 0; i < threads; i++) {
            final int index = i;
            workers[i] = new Thread(() -> {
                ready.countDown();
                try {
                    go.await();
                    GithubApiHolder.init(GithubConfig.of("token-" + index));
                    success.incrementAndGet();
                } catch (IllegalStateException e) {
                    already.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            workers[i].start();
        }
        ready.await();
        go.countDown();
        for (Thread t : workers) {
            t.join();
        }
        assertEquals(1, success.get());
        assertEquals(threads - 1, already.get());
    }

    @Test
    public void testInitRejectsNullConfig() {
        GithubApiHolder.reset();
        assertThrows(IllegalArgumentException.class, () -> GithubApiHolder.init(null));
    }

}
