package com.zifang.util.zlang;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ZLang 公共沙箱（z-util-expr-zlang 提供，供 z-script 等消费方统一接入）：
 * <ul>
 *   <li>{@link #eval(String, Map)}：表达式模式，{@code hostAccess=false}，禁止类型引用、
 *       构造器、宿主反射访问，仅保留只读数据访问与常用集合/字符串方法；</li>
 *   <li>{@link #runScript(String, Map)}：脚本模式，由语言层 {@code caps} 能力声明门禁约束；</li>
 *   <li>两类执行均支持墙钟超时，超时中断并抛 {@link ZLangTimeoutException}；</li>
 *   <li>沙箱/能力拦截统一抛 {@link ZLangSecurityException}。</li>
 * </ul>
 */
public final class ZLangSandbox {

    private static final AtomicInteger THREAD_SEQ = new AtomicInteger();

    private final boolean hostAccess;

    /** 表达式沙箱：默认禁止宿主访问。 */
    public ZLangSandbox() {
        this(false);
    }

    public ZLangSandbox(boolean hostAccess) {
        this.hostAccess = hostAccess;
    }

    /** 表达式模式求值（无超时）。 */
    public Object eval(String sourceCode, Map<String, Object> params) {
        try {
            return new ZEvaluator(hostAccess).eval(sourceCode, params == null ? new HashMap<>() : params);
        } catch (RuntimeException e) {
            throw translate(e);
        }
    }

    /** 表达式模式求值（带墙钟超时，毫秒；<=0 表示不限制）。 */
    public Object eval(String sourceCode, Map<String, Object> params, long timeoutMs) {
        return executeWithTimeout(() -> eval(sourceCode, params), timeoutMs);
    }

    /** 脚本模式执行（无超时，caps 能力门禁由 VM 强制执行）。 */
    public Object runScript(String sourceCode, Map<String, Object> params) {
        try {
            return ZLang.of(params == null ? new HashMap<>() : params).eval(sourceCode);
        } catch (RuntimeException e) {
            throw translate(e);
        }
    }

    /** 脚本模式执行（带执行预算超时，毫秒；<=0 表示不限制）。 */
    public Object runScript(String sourceCode, Map<String, Object> params, long timeoutMs) {
        try {
            ZLang lang = ZLang.of(params == null ? new HashMap<>() : params);
            if (timeoutMs > 0) {
                lang.timeoutMillis(timeoutMs);
            }
            return lang.eval(sourceCode);
        } catch (RuntimeException e) {
            throw translate(e);
        }
    }

    private Object executeWithTimeout(java.util.concurrent.Callable<Object> task, long timeoutMs) {
        if (timeoutMs <= 0) {
            try {
                return task.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e.getMessage(), e);
            }
        }
        final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "zlang-sandbox-" + THREAD_SEQ.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        try {
            Future<Object> future = executor.submit(task);
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new ZLangTimeoutException("ZLang 执行超时(" + timeoutMs + "ms)，已强制中断", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ZLangTimeoutException("ZLang 执行被中断", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new RuntimeException(cause.getMessage(), cause);
        } finally {
            executor.shutdownNow();
        }
    }

    private static RuntimeException translate(RuntimeException e) {
        ZLangException primary = null;
        for (Throwable cur = e; cur != null; cur = cur.getCause() == cur ? null : cur.getCause()) {
            if (!(cur instanceof ZLangException)) {
                continue;
            }
            ZLangException zle = (ZLangException) cur;
            if (primary == null) {
                primary = zle;
            }
            if ("E_LIMIT".equals(zle.code()) && zle.rawMessage() != null
                    && zle.rawMessage().contains("超时")) {
                return new ZLangTimeoutException("ZLang 执行超时: " + zle.rawMessage(), zle);
            }
            String reason = sandboxReason(zle);
            if ("E_CAP".equals(zle.code()) || reason != null) {
                return new ZLangSecurityException("E_SANDBOX",
                        "ZLang 被沙箱拦截: " + (reason != null ? reason : zle.rawMessage()), zle);
            }
        }
        return primary != null ? primary : e;
    }

    /** 表达式模式下由 ZLang 抛出的沙箱拒绝原因归类。 */
    private static String sandboxReason(ZLangException e) {
        String msg = e.rawMessage();
        if (msg == null) {
            msg = e.getMessage();
        }
        if (msg != null && (msg.contains("ZLang sandbox") || msg.contains("not allowed")
                || msg.contains("Host bean") || msg.contains("未定义函数")
                || msg.contains("语法错误") || msg.contains("not allowed in ZLang")
                || msg.startsWith("未知能力") || msg.startsWith("能力未声明"))) {
            return msg;
        }
        return null;
    }
}
