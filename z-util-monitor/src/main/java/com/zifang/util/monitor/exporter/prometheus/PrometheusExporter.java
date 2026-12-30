package com.zifang.util.monitor.exporter.prometheus;

import com.zifang.util.monitor.MetricsRegistry;
import com.zifang.util.monitor.MetricsSnapshot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把 {@link MetricsRegistry} 的指标快照导出为 Prometheus 文本格式（0.0.4）。
 * <p>
 * 口径：
 * <ul>
 *   <li>指标名按 Prometheus 命名规则清洗：非法字符替换成 {@code _}，首字符为数字时前置 {@code _}；</li>
 *   <li>所有指标导出为 {@code gauge}；</li>
 *   <li>值支持 Number / Boolean（1/0）/ 可解析为数字的字符串；空值、错误文本、非数字字符串跳过；</li>
 *   <li>HELP 取 description（有 unit 时附在括号里），样本时间戳取快照时间；</li>
 *   <li>分类非空时附加 {@code category} 标签（小写枚举名）。</li>
 * </ul>
 * 不依赖任何第三方 Prometheus 客户端库。
 */
public final class PrometheusExporter {

    /** Prometheus 文本格式 0.0.4 的 Content-Type。 */
    public static final String CONTENT_TYPE = "text/plain; version=0.0.4; charset=utf-8";

    private final MetricsRegistry registry;

    /**
     * 使用全局 {@link MetricsRegistry#getInstance()} 构造。
     */
    public PrometheusExporter() {
        this(MetricsRegistry.getInstance());
    }

    /**
     * 指定注册表构造。
     */
    public PrometheusExporter(MetricsRegistry registry) {
        this.registry = registry != null ? registry : MetricsRegistry.getInstance();
    }

    /**
     * 采集并转换为 Prometheus 样本列表。
     */
    public List<PrometheusSample> export() {
        return toSamples(registry.collect());
    }

    /**
     * 采集并渲染为 Prometheus 文本。
     */
    public String exportText() {
        return PrometheusTextWriter.render(export());
    }

    /**
     * 直接把快照列表渲染为 Prometheus 文本。
     */
    public static String render(List<MetricsSnapshot> snapshots) {
        return PrometheusTextWriter.render(toSamples(snapshots));
    }

    /**
     * 把指标快照转换为 Prometheus 样本；无法数值化的快照会被跳过（不产出非法值）。
     */
    public static List<PrometheusSample> toSamples(List<MetricsSnapshot> snapshots) {
        List<PrometheusSample> samples = new ArrayList<>();
        if (snapshots == null) {
            return samples;
        }
        for (MetricsSnapshot snapshot : snapshots) {
            if (snapshot == null || snapshot.getName() == null) {
                continue;
            }
            Double value = toDoubleValue(snapshot.getValue());
            if (value == null) {
                continue;
            }
            String metricName = sanitizeMetricName(snapshot.getName());
            if (metricName.isEmpty()) {
                continue;
            }
            Map<String, String> labels = new LinkedHashMap<>();
            if (snapshot.getCategory() != null) {
                labels.put("category", snapshot.getCategory().name().toLowerCase(Locale.ROOT));
            }
            samples.add(new PrometheusSample(
                    metricName,
                    labels,
                    value,
                    snapshot.getTimestamp(),
                    "gauge",
                    buildHelp(snapshot)
            ));
        }
        return samples;
    }

    /**
     * 清洗指标名：{@code [^a-zA-Z0-9_:]} → {@code _}，首字符为数字时前置 {@code _}。
     * 非法或空名称返回空串（调用方跳过）。
     */
    public static String sanitizeMetricName(String name) {
        if (name == null) {
            return "";
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(trimmed.length() + 1);
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean valid = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == ':';
            sb.append(valid ? c : '_');
        }
        char first = sb.charAt(0);
        if (first >= '0' && first <= '9') {
            sb.insert(0, '_');
        }
        return sb.toString();
    }

    /**
     * 快照值转 double：Number / Boolean / 数字字符串；null、ERROR 文本或非数字返回 null。
     */
    static Double toDoubleValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        if (value instanceof Boolean) {
            return ((Boolean) value) ? 1.0d : 0.0d;
        }
        if (value instanceof CharSequence) {
            String text = value.toString().trim();
            if (text.isEmpty() || text.startsWith("ERROR:")) {
                return null;
            }
            try {
                return Double.parseDouble(text);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static String buildHelp(MetricsSnapshot snapshot) {
        String help = snapshot.getDescription();
        if (help == null || help.isEmpty()) {
            help = snapshot.getName();
        }
        String unit = snapshot.getUnit();
        if (unit != null && !unit.isEmpty()) {
            help = help + " (" + unit + ")";
        }
        return help;
    }
}
