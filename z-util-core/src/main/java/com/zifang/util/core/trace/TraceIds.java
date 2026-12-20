package com.zifang.util.core.trace;

import java.security.SecureRandom;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 自研轻量 traceId/spanId 生成器（无 OpenTelemetry / Brave / Zipkin 依赖）。
 * <p>
 * 与 W3C Trace Context（{@code traceparent}）的宽度对齐：
 * <ul>
 *   <li>traceId：32 hex（128-bit），全链路唯一</li>
 *   <li>spanId：16 hex（64-bit），单个操作唯一</li>
 *   <li>parentSpanId：16 hex（全 0 表示无父）</li>
 * </ul>
 * <p>
 * 宽度必须与 {@link #parseTraceparent(String)} / {@link #formatTraceparent(TraceContext)} 一致：
 * W3C 规定 trace-id 为 32 hex、parent-id 为 16 hex，生成器若产 16/8 hex，
 * 透传出去的 traceparent 会被标准接收端判为非法而丢弃，链路在网关/服务边界断开。
 */
public final class TraceIds {

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 进程内递增 spanId 计数器（备选；用 counter 而非 random 也行）。
     */
    private static final AtomicLong COUNTER = new AtomicLong();

    private TraceIds() {
    }

    /**
     * 生成新 traceId（32 hex = 128-bit）。
     */
    public static String newTraceId() {
        return bytesToHex(randomBytes(16));
    }

    /**
     * 生成新 spanId（16 hex = 64-bit）。
     */
    public static String newSpanId() {
        return bytesToHex(randomBytes(8));
    }

    /**
     * 用相同 traceId 创建子 span。
     */
    public static String childSpanId(String parentSpanId) {
        return newSpanId();
    }

    public static String sequentialSpanId() {
        return String.format("%016x", COUNTER.incrementAndGet());
    }

    // ===== W3C traceparent 解析 =====
    // 格式：<version>-<traceId>-<parentSpanId>-<flags>
    // 例：00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01

    /**
     * 解析 traceparent header；格式非法返回 null（不抛异常，调用方回退到新建 trace）。
     */
    public static TraceContext parseTraceparent(String header) {
        if (header == null || header.isEmpty()) return null;
        String[] parts = header.split("-");
        if (parts.length != 4) return null;
        if (parts[0].length() != 2 || parts[1].length() != 32 || parts[2].length() != 16
                || parts[3].length() != 2) {
            return null;
        }
        if (!isHex(parts[0]) || !isHex(parts[1]) || !isHex(parts[2]) || !isHex(parts[3])) return null;
        // 全 0 的 traceId / parent-id 在 W3C 规范里是非法值
        if (isAllZero(parts[1]) || isAllZero(parts[2])) return null;
        return new TraceContext(parts[1], newSpanId(), parts[2]);
    }

    /**
     * 格式化为 traceparent header。
     */
    public static String formatTraceparent(TraceContext ctx) {
        if (ctx == null) return null;
        return "00-" + ctx.traceId + "-" + ctx.spanId + "-01";
    }

    private static byte[] randomBytes(int len) {
        byte[] buf = new byte[len];
        RANDOM.nextBytes(buf);
        return buf;
    }

    private static String bytesToHex(byte[] buf) {
        char[] hex = "0123456789abcdef".toCharArray();
        char[] out = new char[buf.length * 2];
        for (int i = 0; i < buf.length; i++) {
            int v = buf[i] & 0xFF;
            out[i * 2] = hex[v >>> 4];
            out[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(out);
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    private static boolean isAllZero(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != '0') return false;
        }
        return true;
    }

    /** 保留旧私有工具（老代码内部调用过），不再依赖 UUID 碰撞形态。 */
    @SuppressWarnings("unused")
    private static long randomLong() {
        return UUID.randomUUID().getLeastSignificantBits() ^ UUID.randomUUID().getMostSignificantBits();
    }
}
