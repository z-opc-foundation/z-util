package com.zifang.util.core.metrics;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * 无框架依赖的指标门面。
 *
 * <p>默认使用 {@link NoopMetricsBackend}（零开销）；宿主可调用 {@link #setBackend(MetricsBackend)}
 * 接入自己的采集适配（例如 Micrometer、z-observer）。业务代码只依赖本类与
 * {@link Counter}/{@link Timer}，不直接绑定监控 SDK。</p>
 */
public final class Metrics {

    private static volatile MetricsBackend backend = NoopMetricsBackend.INSTANCE;

    private Metrics() {
    }

    /** 替换全局后端；null 恢复为空后端。 */
    public static void setBackend(MetricsBackend newBackend) {
        backend = newBackend == null ? NoopMetricsBackend.INSTANCE : newBackend;
    }

    public static MetricsBackend backend() {
        return backend;
    }

    public static Counter counter(String name, MetricTag... tags) {
        return backend.counter(requireName(name), tagList(tags));
    }

    public static Timer timer(String name, MetricTag... tags) {
        return backend.timer(requireName(name), tagList(tags));
    }

    public static void gauge(String name, DoubleSupplier supplier, MetricTag... tags) {
        backend.gauge(requireName(name), tagList(tags), supplier);
    }

    private static String requireName(String name) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("metric name must not be empty");
        }
        return name;
    }

    private static List<MetricTag> tagList(MetricTag... tags) {
        if (tags == null || tags.length == 0) {
            return Collections.emptyList();
        }
        return Arrays.asList(tags);
    }
}
