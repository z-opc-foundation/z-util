package com.zifang.util.zlang.vm;

import com.zifang.util.zlang.ZLang;
import com.zifang.util.zlang.bytecode.ZChunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 统一执行会话：普通执行与调试执行都是会话。
 * <p>
 * 会话持有独立的 {@link ZLang}/{@link ZVm} 执行实例，提供状态、结果/错误、耗时、
 * 会话级日志（脚本 print、trace、错误、宿主与调试事件）、当前快照与历史，并可整体导出。
 * 普通会话通过 {@link ZLang#session()} / {@link ZLang#session(String)} 创建，
 * {@link #run()} 同步执行或 {@link #start()} 后台执行；调试会话 {@link ZDebugSession}
 * 是本类的子类，额外提供断点、暂停与单步控制。
 */
public class ZSession implements AutoCloseable {

    public enum Status {
        NEW, RUNNING, PAUSED, FINISHED, FAILED, ABORTED
    }

    public enum StopReason {
        BREAKPOINT, STEP, PAUSED, FINISHED, FAILED, ABORTED
    }

    private static final AtomicLong SEQ = new AtomicLong();

    protected final String sessionId;
    protected final String mode;
    protected final ZLang lang;
    protected final ZVm vm;
    protected final Object lock = new Object();

    protected Status status = Status.NEW;
    protected StopReason stopReason;
    protected ZDebugFrame currentFrame;
    protected ZDebugSnapshot current;
    protected final List<ZDebugSnapshot> history = new ArrayList<>();
    protected final List<ZSessionLog> logs = new ArrayList<>();
    protected int logSequence;
    protected Object result;
    protected Throwable error;
    protected long startedAtMillis;
    protected long finishedAtMillis;

    public ZSession(ZLang lang) {
        this(lang, "run");
    }

    protected ZSession(ZLang lang, String mode) {
        if (lang == null) {
            throw new IllegalArgumentException("lang 不能为 null");
        }
        this.lang = lang;
        this.mode = mode == null ? "run" : mode;
        this.sessionId = "zs-" + SEQ.incrementAndGet();
        this.vm = lang.vm();
        this.vm.setLogListener(new ZVm.LogListener() {
            @Override
            public void onLog(String level, String message, int line) {
                appendLog(level, message, line);
            }

            @Override
            public void onLog(String level, String message, int line, String script) {
                appendLog(level, message, line, script);
            }
        });
    }

    // ---------------------------------------------------------------- 会话信息

    public String sessionId() {
        return sessionId;
    }

    /** 会话模式：{@code run}（普通执行）或 {@code debug}（调试执行） */
    public String mode() {
        return mode;
    }

    public boolean isDebug() {
        return "debug".equals(mode);
    }

    public ZLang lang() {
        return lang;
    }

    /** 会话绑定的 VM 实例（可直接查询 steps()/globalScope()/预算等） */
    public ZVm vm() {
        return vm;
    }

    public ZChunk chunk() {
        return lang.chunk();
    }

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

    public long startedAtMillis() {
        synchronized (lock) {
            return startedAtMillis;
        }
    }

    public long finishedAtMillis() {
        synchronized (lock) {
            return finishedAtMillis;
        }
    }

    public long durationMillis() {
        synchronized (lock) {
            long end = finishedAtMillis > 0 ? finishedAtMillis : System.currentTimeMillis();
            return startedAtMillis == 0 ? 0 : Math.max(0, end - startedAtMillis);
        }
    }

    // ---------------------------------------------------------------- 日志

    /** 宿主/内部追加会话日志 */
    public ZSession appendLog(String level, String message, int line) {
        return appendLog(level, message, line, null);
    }

    /** 追加带来源脚本归属的会话日志（多脚本工程） */
    public ZSession appendLog(String level, String message, int line, String script) {
        synchronized (lock) {
            logs.add(new ZSessionLog(++logSequence, System.currentTimeMillis(), level, message, line, script));
        }
        return this;
    }

    public ZSession log(String message) {
        return appendLog("info", message, -1);
    }

    public List<ZSessionLog> logs() {
        synchronized (lock) {
            return Collections.unmodifiableList(new ArrayList<>(logs));
        }
    }

    public List<String> logMessages() {
        synchronized (lock) {
            List<String> out = new ArrayList<>(logs.size());
            for (ZSessionLog log : logs) {
                out.add(log.message());
            }
            return out;
        }
    }

    public String logText() {
        synchronized (lock) {
            StringBuilder sb = new StringBuilder();
            for (ZSessionLog log : logs) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(log);
            }
            return sb.toString();
        }
    }

    // ---------------------------------------------------------------- 执行

    /** 同步执行脚本并返回结果；状态/日志/VM 信息保留在会话中，异常抛出前标记 FAILED */
    public Object run() {
        synchronized (lock) {
            if (status != Status.NEW) {
                throw new IllegalStateException("会话已启动或已结束: " + status);
            }
            markRunningLocked();
        }
        try {
            Object value = executeBody();
            finishSuccess(value);
            return value;
        } catch (RuntimeException e) {
            finishFailure(e);
            throw e;
        } catch (Error e) {
            finishFailure(e);
            throw e;
        }
    }

    /** 后台启动普通会话；与 {@link #awaitTerminated()} 配合使用 */
    public ZSession start() {
        synchronized (lock) {
            if (status != Status.NEW) {
                throw new IllegalStateException("会话已启动或已结束: " + status);
            }
            markRunningLocked();
            Thread thread = new Thread(() -> {
                try {
                    Object value = executeBody();
                    finishSuccess(value);
                } catch (Throwable e) {
                    finishFailure(e);
                }
            }, "zlang-session-" + sessionId);
            thread.setDaemon(true);
            thread.start();
        }
        return this;
    }

    /** 子类可覆盖执行体（默认执行当前已编译脚本） */
    protected Object executeBody() {
        return lang.run();
    }

    protected void markRunningLocked() {
        status = Status.RUNNING;
        startedAtMillis = System.currentTimeMillis();
        finishedAtMillis = 0;
        stopReason = null;
        lock.notifyAll();
    }

    protected void finishSuccess(Object value) {
        synchronized (lock) {
            result = value;
            error = null;
            status = Status.FINISHED;
            stopReason = StopReason.FINISHED;
            finishedAtMillis = System.currentTimeMillis();
            recordSnapshotLocked(StopReason.FINISHED, currentFrame,
                    new ArrayList<>(), Collections.emptyList());
            lock.notifyAll();
        }
    }

    protected void finishFailure(Throwable failure) {
        synchronized (lock) {
            error = failure;
            result = null;
            status = Status.FAILED;
            stopReason = StopReason.FAILED;
            finishedAtMillis = System.currentTimeMillis();
            appendFailureLog(failure);
            recordSnapshotLocked(StopReason.FAILED, currentFrame,
                    new ArrayList<>(), Collections.emptyList());
            lock.notifyAll();
        }
    }

    /** 失败日志携带错误行号与来源脚本（ZLangException 已补全时） */
    protected void appendFailureLog(Throwable failure) {
        String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
        if (failure instanceof com.zifang.util.zlang.ZLangException) {
            com.zifang.util.zlang.ZLangException zle = (com.zifang.util.zlang.ZLangException) failure;
            appendLog("error", message, zle.line(), zle.script());
        } else {
            appendLog("error", message, -1);
        }
    }

    public ZSession awaitTerminated() {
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

    protected static boolean isTerminal(Status status) {
        return status == Status.FINISHED || status == Status.FAILED || status == Status.ABORTED;
    }

    protected void waitLocked(long millis) {
        waitLocked(millis, 0);
    }

    protected void waitLocked(long millis, int nanos) {
        try {
            lock.wait(millis, nanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待会话被中断", e);
        }
    }

    @Override
    public void close() {
        // 普通会话无中止语义；调试会话覆盖
    }

    // ---------------------------------------------------------------- 快照与导出

    protected void recordSnapshotLocked(StopReason reason, ZDebugFrame frame,
                                        List<ZBreakpoint> breakpoints, List<ZBreakpoint> triggered) {
        ZDebugSnapshot snapshot = new ZDebugSnapshot(
                status,
                reason,
                history.size() + 1,
                frame == null ? null : frame.script(),
                frame == null ? null : frame.function(),
                frame == null ? -1 : frame.line(),
                frame == null ? -1 : frame.pc(),
                frame == null ? 0 : frame.depth(),
                frame == null ? Collections.emptyMap() : frame.variables(),
                frame == null ? "" : frame.stackTrace(),
                breakpoints,
                triggered,
                vm.steps());
        current = snapshot;
        history.add(snapshot);
    }

    /** 最近一次暂停/终态快照；尚未产生事件时为 null */
    public ZDebugSnapshot snapshot() {
        synchronized (lock) {
            return current;
        }
    }

    public List<ZDebugSnapshot> history() {
        synchronized (lock) {
            return Collections.unmodifiableList(new ArrayList<>(history));
        }
    }

    /** 导出会话完整状态（含日志、耗时、VM 步数、快照与历史） */
    public Map<String, Object> export() {
        synchronized (lock) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("sessionId", sessionId);
            out.put("mode", mode);
            out.put("status", status.name());
            out.put("stopReason", stopReason == null ? null : stopReason.name());
            out.put("startedAtMillis", startedAtMillis);
            out.put("finishedAtMillis", finishedAtMillis);
            out.put("durationMillis", durationMillis());
            out.put("steps", vm.steps());
            out.put("current", current == null ? null : current.toMap());
            List<Map<String, Object>> trail = new ArrayList<>();
            for (ZDebugSnapshot snapshot : history) {
                trail.add(snapshot.toMap());
            }
            out.put("history", trail);
            List<Map<String, Object>> logMaps = new ArrayList<>();
            for (ZSessionLog log : logs) {
                logMaps.add(log.toMap());
            }
            out.put("logs", logMaps);
            out.put("result", result);
            out.put("error", error == null ? null : error.getMessage());
            fillExportExtra(out);
            return out;
        }
    }

    protected void fillExportExtra(Map<String, Object> out) {
    }

    public String exportJson() {
        return ZDebugSnapshot.writeJson(export());
    }
}
