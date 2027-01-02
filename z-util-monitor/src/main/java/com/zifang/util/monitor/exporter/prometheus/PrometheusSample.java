package com.zifang.util.monitor.exporter.prometheus;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一条 Prometheus 样本（中立模型，不绑任何注册表实现）。
 * <p>
 * 收编 z-observer 的 {@code PrometheusTextWriter}/{@code PrometheusTextParser} 时，
 * 那边的写侧绑死自己的 {@code MetricRegistry}/{@code Gauge}/{@code Labels}；
 * 这里退化成「样本列表」这一层 —— 注册表、聚合、Histogram 桶仍由调用方负责，
 * 文本格式的读写才是能复用的部分。
 * <p>
 * 线程安全：不可变（标签表内部拷贝并只读暴露）。
 */
public final class PrometheusSample {

    private final String name;
    private final Map<String, String> labels;
    private final double value;
    private final Long timestampMillis;
    private final String type;
    private final String help;

    public PrometheusSample(String name, Map<String, String> labels, double value,
                            Long timestampMillis, String type, String help) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        this.name = name;
        this.labels = Collections.unmodifiableMap(
                labels == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<>(labels));
        this.value = value;
        this.timestampMillis = timestampMillis;
        this.type = type;
        this.help = help;
    }

    public static PrometheusSample of(String name, Map<String, String> labels, double value) {
        return new PrometheusSample(name, labels, value, null, null, null);
    }

    public String name() {
        return name;
    }

    public Map<String, String> labels() {
        return labels;
    }

    public double value() {
        return value;
    }

    /** 样本自带时间戳；exposition 里没写就是 null（由调用方补采集时刻）。 */
    public Long timestampMillis() {
        return timestampMillis;
    }

    /** {@code # TYPE} 声明的类型；没声明就是 null。 */
    public String type() {
        return type;
    }

    /** {@code # HELP} 声明的说明；没声明就是 null。 */
    public String help() {
        return help;
    }

    /** 时序身份：指标名 + 标签集。 */
    public String seriesKey() {
        if (labels.isEmpty()) {
            return name;
        }
        StringBuilder sb = new StringBuilder(name).append('{');
        boolean first = true;
        for (Map.Entry<String, String> e : labels.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.append('}').toString();
    }

    @Override
    public String toString() {
        return name + labels + " " + value + (timestampMillis == null ? "" : " @" + timestampMillis);
    }
}
