package com.zifang.util.core.metrics;

import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * 指标门面后端 SPI（无框架依赖）。采集/存储/告警由外部系统（z-observer/z-beat 或 Micrometer）承接。
 */
public interface MetricsBackend {

    /** 后端标识（日志/诊断用）。 */
    String name();

    /** 获取或创建计数器。 */
    Counter counter(String name, List<MetricTag> tags);

    /** 获取或创建耗时统计器。 */
    Timer timer(String name, List<MetricTag> tags);

    /** 注册/更新瞬时值回调。 */
    void gauge(String name, List<MetricTag> tags, DoubleSupplier supplier);
}
