package com.zifang.util.core.lang.concurrency;

/**
 * 取消信号 — 允许调用方取消正在进行的任务（如流式 LLM 调用）。
 * 线程安全：状态为 volatile，{@link #cancel()} / {@link #reset()} 可跨线程调用。
 */
public class CancelSignal {

    private volatile boolean cancelled;

    public CancelSignal() {
        this.cancelled = false;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public boolean isSet() {
        return cancelled;
    }

    public void cancel() {
        this.cancelled = true;
    }

    public void reset() {
        this.cancelled = false;
    }
}
