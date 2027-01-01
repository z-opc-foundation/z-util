package com.zifang.util.monitor.thread.executor;

import com.zifang.util.monitor.thread.Status;
import com.zifang.util.monitor.thread.StatusLevel;
import com.zifang.util.monitor.thread.alarm.LogAlarmService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FixedMonitorableExecutorTest类。
 */
public class FixedMonitorableExecutorTest {

    private FixedMonitorableExecutor executor;
    private ThreadPoolConfigUnit configUnit;

    @BeforeEach
    /**
     * setUp方法。
     */
    public void setUp() {
        configUnit = new ThreadPoolConfigUnit();
        configUnit.setPoolName("TestExecutor");
        configUnit.setPoolSize(2);
        configUnit.setAlarmService(new LogAlarmService());
        executor = new FixedMonitorableExecutor(
                configUnit,
                new java.util.concurrent.LinkedBlockingQueue<>(),
                Executors.defaultThreadFactory()
        );
    }

    @AfterEach
    /**
     * tearDown方法。
     */
    public void tearDown() {
        if (executor != null && !executor.isShutdown()) {
            executor.shutdown();
            try {
                executor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                executor.shutdownNow();
            }
        }
    }

    @Test
    /**
     * testExecutorCreation方法。
     */
    public void testExecutorCreation() {
        assertNotNull(executor);
        assertFalse(executor.isShutdown());
        assertFalse(executor.isTerminated());
    }

    @Test
    /**
     * testExecuteTask方法。
     */
    public void testExecuteTask() throws Exception {
        AtomicInteger counter = new AtomicInteger(0);
        executor.execute(() -> counter.incrementAndGet());
        executor.execute(() -> counter.incrementAndGet());
        executor.awaitTermination(1, TimeUnit.SECONDS);
        assertEquals(2, counter.get());
    }

    @Test
    /**
     * testSubmitTask方法。
     */
    public void testSubmitTask() throws Exception {
        AtomicInteger counter = new AtomicInteger(0);
        executor.submit(() -> counter.incrementAndGet()).get();
        executor.submit(() -> counter.incrementAndGet()).get();
        assertEquals(2, counter.get());
    }

    @Test
    /**
     * testStatus方法。
     */
    public void testStatus() {
        Status status = executor.status();
        assertNotNull(status);
        assertEquals(StatusLevel.OK, status.getLevel());
    }

    @Test
    /**
     * testStatusTracksWorkerThreads方法。
     */
    public void testStatusTracksWorkerThreads() throws Exception {
        executor.submit(() -> { }).get();
        Status status = executor.status();
        assertNotNull(status);
        assertFalse(((com.zifang.util.monitor.thread.ThreadPoolStatus) status)
                .getThreadStatusMap().isEmpty());
    }

    @Test
    /**
     * testComponentName方法。
     */
    public void testComponentName() {
        assertEquals("TestExecutor", executor.componentName());
    }

    @Test
    /**
     * testAlarm方法。
     */
    public void testAlarm() {
        // Should not throw exception
        executor.alarm();
    }

    @Test
    /**
     * testShutdown方法。
     */
    public void testShutdown() {
        executor.shutdown();
        assertTrue(executor.isShutdown());
    }

    @Test
    /**
     * testShutdownNow方法。
     */
    public void testShutdownNow() {
        executor.shutdownNow();
        assertTrue(executor.isShutdown());
    }
    @Test
    public void testStatsExcludeQueuedAndCountSuccessAndFailure() throws Exception {
        // 占满 2 个 worker，第 3 个任务只能排队
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        Runnable blocker = () -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        executor.execute(blocker);
        executor.execute(blocker);
        assertTrue(started.await(5, TimeUnit.SECONDS));
        executor.execute(() -> { });

        com.zifang.util.monitor.thread.ThreadPoolStatus waitingStatus =
                (com.zifang.util.monitor.thread.ThreadPoolStatus) executor.status();
        assertEquals(3, waitingStatus.getSubmitCount().get(), "submit 应含排队任务");
        assertEquals(2, waitingStatus.getStartCount().get(), "仅两个任务已启动");
        assertEquals(0, waitingStatus.getSucessCount().get(), "排队任务不能算成功");
        assertEquals(0, waitingStatus.getFailCount().get(), "排队任务不能算失败");

        release.countDown();
        executor.shutdown();
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));

        com.zifang.util.monitor.thread.ThreadPoolStatus doneStatus =
                (com.zifang.util.monitor.thread.ThreadPoolStatus) executor.status();
        assertEquals(3, doneStatus.getSubmitCount().get());
        assertEquals(3, doneStatus.getStartCount().get());
        assertEquals(3, doneStatus.getSucessCount().get());
        assertEquals(0, doneStatus.getFailCount().get());
        String compactStatus = doneStatus.getStatus().replaceAll("\\s+", "");
        assertTrue(compactStatus.contains("\"startCount\":3"), doneStatus.getStatus());
        assertTrue(compactStatus.contains("\"successCount\":3"), doneStatus.getStatus());

        // 失败任务：execute 抛异常与 submit 抛异常都应计入 fail
        ThreadPoolConfigUnit failConfig = new ThreadPoolConfigUnit();
        failConfig.setPoolName("FailExecutor");
        failConfig.setPoolSize(1);
        FixedMonitorableExecutor failing = new FixedMonitorableExecutor(
                failConfig,
                new java.util.concurrent.LinkedBlockingQueue<>(),
                Executors.defaultThreadFactory());
        try {
            failing.execute(() -> { throw new IllegalStateException("boom-execute"); });
            try {
                failing.submit(() -> { throw new IllegalStateException("boom-submit"); }).get();
            } catch (java.util.concurrent.ExecutionException expected) {
                // 期望
            }
            failing.shutdown();
            assertTrue(failing.awaitTermination(5, TimeUnit.SECONDS));
            com.zifang.util.monitor.thread.ThreadPoolStatus failStatus =
                    (com.zifang.util.monitor.thread.ThreadPoolStatus) failing.status();
            assertEquals(2, failStatus.getFailCount().get(), failStatus.getStatus());
            assertEquals(0, failStatus.getSucessCount().get(), failStatus.getStatus());
        } finally {
            if (!failing.isShutdown()) {
                failing.shutdownNow();
            }
        }
    }

}
