package com.zifang.util.core.trace;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 跨线程池传播的正反两侧：提交方有上下文 ⇒ 工作线程必须看得到；
 * 提交方没有上下文 ⇒ 工作线程不得残留上一次任务的上下文。
 */
public class TracePropagationTest {

    @Test
    public void contextCrossesThreadPool() throws Exception {
        ExecutorService raw = Executors.newSingleThreadExecutor();
        ExecutorService pool = PropagatingExecutorService.wrap(raw);
        try {
            TraceContext ctx = TraceContextHolder.startNew();
            String expected = ctx.traceId();

            String seen = pool.submit(TraceContextHolder::currentTraceId).get();
            assertEquals( expected,  seen, "工作线程必须继承提交线程的 traceId");
        } finally {
            TraceContextHolder.stop();
            raw.shutdownNow();
        }
    }

    @Test
    public void workerThreadIsNotPollutedByPreviousTask() throws Exception {
        ExecutorService raw = Executors.newSingleThreadExecutor();
        ExecutorService pool = PropagatingExecutorService.wrap(raw);
        try {
            TraceContextHolder.startNew();
            pool.submit((Runnable) () -> { }).get();
            TraceContextHolder.stop();     // 提交方清掉上下文

            String seen = pool.submit(TraceContextHolder::currentTraceId).get();
            assertEquals( "no-trace",  seen, "提交方无上下文时，工作线程不得残留上一次任务的 trace");
        } finally {
            TraceContextHolder.stop();
            raw.shutdownNow();
        }
    }

    @Test
    public void submitRunnableAndCallableBothPropagate() throws Exception {
        ExecutorService raw = Executors.newSingleThreadExecutor();
        ExecutorService pool = PropagatingExecutorService.wrap(raw);
        try {
            TraceContext ctx = TraceContextHolder.startNew();
            String expected = ctx.traceId();

            String viaCallable = pool.submit(TraceContextHolder::currentTraceId).get();
            assertEquals(expected, viaCallable);

            java.util.concurrent.atomic.AtomicReference<String> seen = new java.util.concurrent.atomic.AtomicReference<>();
            pool.submit((Runnable) () -> seen.set(TraceContextHolder.currentTraceId()), "ignored").get();
            assertEquals( expected,  seen.get(), "submit(Runnable, T) 同样要传播");
        } finally {
            TraceContextHolder.stop();
            raw.shutdownNow();
        }
    }
}
