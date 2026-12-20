package com.zifang.util.core.gray;

import org.slf4j.MDC;

import java.util.concurrent.Callable;

/**
 * 全链路灰度上下文（轻量 ThreadLocal + MDC）。
 * <p>
 * 网关按灰度规则给请求打上 {@code X-Gray-Tag} 头后，下游服务通过 Servlet 过滤器把标签写入本上下文与 MDC，
 * 出站 HTTP 客户端（z-util-http-core 的 HttpExecutor）从 MDC 的 {@code grayTag} 自动回填
 * {@code X-Gray-Tag} 头，子线程经由 {@link #withTag(String, Runnable)} 或显式取值传递，
 * 形成「网关判定 → 下游消费 → 再出站透传」的完整链路。
 */
public final class GrayContext {

    public static final String HEADER = "X-Gray-Tag";
    public static final String MDC_KEY = "grayTag";

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private GrayContext() {
    }

    /** 当前线程的灰度标签，无则返回 null。 */
    public static String current() {
        return CURRENT.get();
    }

    /** 设置灰度标签；标签为空视同清除。 */
    public static void set(String tag) {
        if (tag == null || tag.isEmpty()) {
            clear();
            return;
        }
        CURRENT.set(tag);
        MDC.put(MDC_KEY, tag);
    }

    /** 清除当前线程的灰度标签与 MDC。 */
    public static void clear() {
        CURRENT.remove();
        MDC.remove(MDC_KEY);
    }

    public static <T> T withTag(String tag, Callable<T> task) throws Exception {
        String previous = CURRENT.get();
        set(tag);
        try {
            return task.call();
        } finally {
            set(previous);
        }
    }

    public static void withTag(String tag, Runnable task) {
        try {
            withTag(tag, () -> {
                task.run();
                return null;
            });
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
