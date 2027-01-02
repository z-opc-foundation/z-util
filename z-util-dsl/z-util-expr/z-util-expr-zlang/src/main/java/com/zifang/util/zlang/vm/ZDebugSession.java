package com.zifang.util.zlang.vm;

import com.zifang.util.zlang.ZLang;
import com.zifang.util.zlang.ZLangException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 交互式 ZScript 调试会话：脚本在独立后台线程执行，命中行断点或单步边界时暂停并阻塞，
 * 外部通过 {@link #resume()} / {@link #stepOver()} / {@link #stepInto()} / {@link #stepOut()}
 * 从暂停点继续，{@link #abort()} 中止；暂停期间可动态增删断点，并可导出当前快照与历史轨迹。
 * <p>
 * 典型用法：
 * <pre>
 * ZDebugSession session = ZLang.create().debugSession(source).breakpoint(2).start();
 * session.awaitPaused();
 * ZDebugSnapshot snap = session.snapshot();
 * session.stepOver().awaitPaused();
 * String json = session.exportJson();
 * </pre>
 * 注意：一个会话对应单独的 {@link ZLang} 实例，启动后不要在其他线程并发操作同一实例。
 */
public final class ZDebugSession implements AutoCloseable {

    public enum Status {
        NEW, RUNNING, PAUSED, FINISHED, FAILED, ABORTED
    }

    public enum StopReason {
        BREAKPOINT, STEP, PAUSED, FINISHED, FAILED, ABORTED
    }

    private enum StepMode {
        NONE, STEP_INTO, STEP_OVER, STEP_OUT
    }

    private final ZLang lang;
    private final ZVm vm;
    private final Object lock = new Object();

    private Status status = Status.NEW;
    private StopReason stopReason;
    private StepMode mode = StepMode.NONE;
    private int stepDepth;
    private boolean abortRequested;
    private ZDebugFrame currentFrame;
    private ZDebugSnapshot current;
    private final List<ZDebugSnapshot> history = new ArrayList<>();
    private Object result;
    private Throwable error;

    public ZDebugSession(ZLang lang) {
        if (lang == null) {
            throw new IllegalArgumentException("lang 不能为 null");
        }
        this.lang = lang;
        this.vm = lang.vm();
        vm.setDebugSession(this);
    }

    // ---------------------------------------------------------------- 断点管理

    public ZDebugSession breakpoint(int line) {
        vm.addBreakpoint(line);
        return this;
    }

    public ZDebugSession breakpoint(String functionName, int line) {
        vm.addBreakpoint(functionName, line);
        return this;
    }

    public ZDebugSession clearBreakpoints() {
        vm.clearBreakpoints();
        return this;
    }

    public List<String> breakpoints() {
        return vm.breakpointList();
    }

    // ---------------------------------------------------------------- 生命周期

    /** 启动后台执行；仅在 NEW 状态可用 */
    public ZDebugSession start() {
        Thread thread;
        synchronized (lock) {
            if (status != Status.NEW) {
                throw new IllegalStateException("会话已启动或已结束: " + status);
            }
            if (abortRequested) {
                throw new IllegalStateException("会话已中止");
            }
            status = Status.RUNNING;
            thread = new Thread(this::runWorker, "zlang-debug-session");
            thread.setDaemon(true);
            lock.notifyAll();
        }
        thread.start();
        return this;
    }

    private void runWorker() {
        Object value = null;
        Throwable failure = null;
        try {
            value = lang.run();
        } catch (Throwable e) {
            failure = e;
        }
        synchronized (lock) {
            boolean aborted = abortRequested || isDebugAbort(failure);
            result = failure == null ? value : null;
            error = failure;
            mode = StepMode.NONE;
            if (aborted) {
                status = Status.ABORTED;
                stopReason = StopReason.ABORTED;
            } else if (failure != null) {
                status = Status.FAILED;
                stopReason = StopReason.FAILED;
            } else {
                status = Status.FINISHED;
                stopReason = StopReason.FINISHED;
            }
            recordSnapshotLocked(stopReason, currentFrame);
            lock.notifyAll();
        }
    }

    private static boolean isDebugAbort(Throwable e) {
        return e instanceof ZLangException && "E_DEBUG_ABORT".equals(((ZLangException) e).code());
    }

    /** VM 指令边界回调：命中断点/单步边界或收到中止请求时暂停等待外部命令 */
    void onInstruction(ZFrame frame, int depth, int line, boolean lineEntry, boolean breakHit) {
        synchronized (lock) {
            if (abortRequested) {
                throw abortException(line);
            }
            if (status != Status.RUNNING) {
                return;
            }
            StopReason reason = null;
            if (lineEntry) {
                if (breakHit) {
                    reason = StopReason.BREAKPOINT;
                } else if (mode == StepMode.STEP_INTO) {
                    reason = StopReason.STEP;
                } else if (mode == StepMode.STEP_OVER && depth <= stepDepth) {
                    reason = StopReason.STEP;
                } else if (mode == StepMode.STEP_OUT && depth < stepDepth) {
                    reason = StopReason.STEP;
                }
            }
            if (reason == null) {
                return;
            }
            ZDebugFrame snapshotFrame = new ZDebugFrame(vm, frame, line, depth);
            vm.recordBreakFrame(snapshotFrame);
            currentFrame = snapshotFrame;
            mode = StepMode.NONE;
            status = Status.PAUSED;
            stopReason = reason;
            recordSnapshotLocked(reason, snapshotFrame);
            lock.notifyAll();
            while (status == Status.PAUSED && !abortRequested) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    abortRequested = true;
                }
            }
            if (abortRequested) {
                throw abortException(line);
            }
        }
    }

    private static ZLangException abortException(int line) {
        return ZLangException.of("E_DEBUG_ABORT", "调试器中止执行", line);
    }

    private void recordSnapshotLocked(StopReason reason, ZDebugFrame frame) {
        ZDebugSession.Status snapshotStatus = status;
        ZDebugSnapshot snapshot = new ZDebugSnapshot(
                snapshotStatus,
                reason,
                history.size() + 1,
                frame == null ? null : frame.function(),
                frame == null ? -1 : frame.line(),
                frame == null ? -1 : frame.pc(),
                frame == null ? 0 : frame.depth(),
                frame == null ? Collections.emptyMap() : frame.variables(),
                frame == null ? "" : frame.stackTrace(),
                vm.breakpointList(),
                vm.steps());
        current = snapshot;
        history.add(snapshot);
    }

    // ---------------------------------------------------------------- 控制命令

    /** 从暂停点继续执行，直到下一个断点或结束 */
    public ZDebugSession resume() {
        return command(StepMode.NONE);
    }

    /** 单步进入：在下一个源码行边界暂停（进入被调函数） */
    public ZDebugSession stepInto() {
        return command(StepMode.STEP_INTO);
    }

    /** 单步跳过：在当前调用深度或更浅的下一个源码行边界暂停（不进入被调函数） */
    public ZDebugSession stepOver() {
        synchronized (lock) {
            requirePausedLocked("stepOver");
            stepDepth = currentFrame == null ? 0 : currentFrame.depth();
            mode = StepMode.STEP_OVER;
            status = Status.RUNNING;
            lock.notifyAll();
            return this;
        }
    }

    /** 单步跳出：返回到调用者的源码行边界时暂停 */
    public ZDebugSession stepOut() {
        synchronized (lock) {
            requirePausedLocked("stepOut");
            stepDepth = currentFrame == null ? 0 : currentFrame.depth();
            mode = StepMode.STEP_OUT;
            status = Status.RUNNING;
            lock.notifyAll();
            return this;
        }
    }

    private ZDebugSession command(StepMode nextMode) {
        synchronized (lock) {
            requirePausedLocked(nextMode.name());
            mode = nextMode;
            stepDepth = currentFrame == null ? 0 : currentFrame.depth();
            status = Status.RUNNING;
            lock.notifyAll();
            return this;
        }
    }

    private void requirePausedLocked(String action) {
        if (status != Status.PAUSED) {
            throw new IllegalStateException("当前未暂停，无法 " + action + "（状态: " + status + "）");
        }
    }

    /** 中止执行（可从任意状态调用；暂停或运行中会在最近指令边界生效） */
    public void abort() {
        synchronized (lock) {
            if (isTerminal(status)) {
                return;
            }
            abortRequested = true;
            if (status == Status.NEW) {
                status = Status.ABORTED;
                stopReason = StopReason.ABORTED;
                recordSnapshotLocked(StopReason.ABORTED, currentFrame);
                lock.notifyAll();
            } else {
                lock.notifyAll();
            }
        }
    }

    @Override
    public void close() {
        abort();
    }

    private static boolean isTerminal(Status status) {
        return status == Status.FINISHED || status == Status.FAILED || status == Status.ABORTED;
    }

    // ---------------------------------------------------------------- 等待

    /** 等待进入暂停或终态；若会话处于 NEW/RUNNING 会阻塞直到状态变化 */
    public ZDebugSession awaitPaused() {
        return awaitPaused(0);
    }

    /** 带超时的等待暂停；超时返回当前会话（可检查 status()） */
    public ZDebugSession awaitPaused(long timeoutMillis) {
        synchronized (lock) {
            long deadline = timeoutMillis > 0 ? System.nanoTime() + timeoutMillis * 1_000_000L : 0;
            while (status == Status.RUNNING) {
                if (deadline == 0) {
                    waitLocked(0);
                } else {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        return this;
                    }
                    waitLocked(remaining / 1_000_000L, (int) (remaining % 1_000_000L));
                }
            }
            return this;
        }
    }

    /** 等待会话结束（FINISHED / FAILED / ABORTED） */
    public ZDebugSession awaitTerminated() {
        synchronized (lock) {
            if (status == Status.NEW) {
                throw new IllegalStateException("会话尚未启动");
            }
            while (!isTerminal(status)) {
                waitLocked(0);
            }
            return this;
        }
    }

    private void waitLocked(long millis) {
        waitLocked(millis, 0);
    }

    private void waitLocked(long millis, int nanos) {
        try {
            lock.wait(millis, nanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待调试会话被中断", e);
        }
    }

    // ---------------------------------------------------------------- 状态与导出

    public Status status() {
        synchronized (lock) {
            return status;
        }
    }

    public StopReason stopReason() {
        synchronized (lock) {
            return stopReason;
        }
    }

    public boolean isPaused() {
        return status() == Status.PAUSED;
    }

    public boolean isTerminated() {
        synchronized (lock) {
            return isTerminal(status);
        }
    }

    /** 最近一次暂停/终态快照；尚未产生事件时为 null */
    public ZDebugSnapshot snapshot() {
        synchronized (lock) {
            return current;
        }
    }

    /** 全部暂停/终态快照（按事件顺序） */
    public List<ZDebugSnapshot> history() {
        synchronized (lock) {
            return Collections.unmodifiableList(new ArrayList<>(history));
        }
    }

    public Object result() {
        synchronized (lock) {
            return result;
        }
    }

    public Throwable error() {
        synchronized (lock) {
            return error;
        }
    }

    /** 导出会话完整状态（可直接序列化）：状态、当前快照、历史轨迹、结果/错误 */
    public Map<String, Object> export() {
        synchronized (lock) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", status.name());
            out.put("stopReason", stopReason == null ? null : stopReason.name());
            out.put("breakpoints", vm.breakpointList());
            out.put("current", current == null ? null : current.toMap());
            List<Map<String, Object>> trail = new ArrayList<>();
            for (ZDebugSnapshot snapshot : history) {
                trail.add(snapshot.toMap());
            }
            out.put("history", trail);
            out.put("result", result);
            out.put("error", error == null ? null : error.getMessage());
            return out;
        }
    }

    /** 导出会话完整状态为 JSON（确定性输出，零第三方依赖） */
    public String exportJson() {
        return ZDebugSnapshot.writeJson(export());
    }
}
