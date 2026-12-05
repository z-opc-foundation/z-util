package com.zifang.util.core.trace;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 跨线程池传播 trace 上下文的 {@link ExecutorService} 包装（z-observer 同名实现收编）。
 * <p>
 * 解决什么：{@link TraceContextHolder} 用 {@code ThreadLocal} 存上下文，父子线程之间**不自动传递**；
 * 一旦把任务丢进线程池，工作线程上就是「无 trace」，日志里的 traceId 断成两截。
 * <p>
 * 做法：提交时（调用方线程）拍下当前上下文，任务在工作线程开跑前装上、跑完还原成工作线程原本的上下文
 * —— 还原这一步不能省，否则线程池里的工作线程会被上一次任务的上下文污染。
 * <p>
 * 用法：
 * <pre>{@code
 * ExecutorService pool = PropagatingExecutorService.wrap(Executors.newFixedThreadPool(8));
 * }</pre>
 * <p>
 * 线程安全：本身无状态，线程安全取决于被包装的 {@code ExecutorService}。
 */
public class PropagatingExecutorService implements ExecutorService {

    private final ExecutorService delegate;

    public PropagatingExecutorService(ExecutorService delegate) {
        if (delegate == null) throw new IllegalArgumentException("delegate must not be null");
        this.delegate = delegate;
    }

    /**
     * 包装一个已有线程池，使其提交的任务继承提交线程的 trace 上下文。
     */
    public static ExecutorService wrap(ExecutorService delegate) {
        return new PropagatingExecutorService(delegate);
    }

    private Runnable wrapTask(Runnable task) {
        TraceContext captured = TraceContextHolder.current();
        return () -> {
            TraceContext previous = TraceContextHolder.current();
            bind(captured);
            try {
                task.run();
            } finally {
                bind(previous);
            }
        };
    }

    private <T> Callable<T> wrapTask(Callable<T> task) {
        TraceContext captured = TraceContextHolder.current();
        return () -> {
            TraceContext previous = TraceContextHolder.current();
            bind(captured);
            try {
                return task.call();
            } finally {
                bind(previous);
            }
        };
    }

    private static void bind(TraceContext ctx) {
        if (ctx == null) {
            TraceContextHolder.stop();
        } else {
            TraceContextHolder.startWith(ctx);
        }
    }

    private <T> Collection<Callable<T>> wrapAll(Collection<? extends Callable<T>> tasks) {
        List<Callable<T>> wrapped = new ArrayList<>(tasks.size());
        for (Callable<T> t : tasks) {
            wrapped.add(wrapTask(t));
        }
        return wrapped;
    }

    @Override
    public void execute(Runnable command) {
        delegate.execute(wrapTask(command));
    }

    @Override
    public <T> Future<T> submit(Callable<T> task) {
        return delegate.submit(wrapTask(task));
    }

    @Override
    public <T> Future<T> submit(Runnable task, T result) {
        return delegate.submit(wrapTask(task), result);
    }

    @Override
    public Future<?> submit(Runnable task) {
        return delegate.submit(wrapTask(task));
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) throws InterruptedException {
        return delegate.invokeAll(wrapAll(tasks));
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit)
            throws InterruptedException {
        return delegate.invokeAll(wrapAll(tasks), timeout, unit);
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> tasks) throws InterruptedException, ExecutionException {
        return delegate.invokeAny(wrapAll(tasks));
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit)
            throws InterruptedException, ExecutionException, TimeoutException {
        return delegate.invokeAny(wrapAll(tasks), timeout, unit);
    }

    @Override
    public void shutdown() {
        delegate.shutdown();
    }

    @Override
    public List<Runnable> shutdownNow() {
        return delegate.shutdownNow();
    }

    @Override
    public boolean isShutdown() {
        return delegate.isShutdown();
    }

    @Override
    public boolean isTerminated() {
        return delegate.isTerminated();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        return delegate.awaitTermination(timeout, unit);
    }
}
