package com.zifang.util.monitor.exporter.prometheus;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Prometheus 文本格式（text format 0.0.4）写侧（收编 z-observer 同名实现）。
 * <p>
 * 格式：
 * <pre>
 * # HELP http_requests_total 说明
 * # TYPE http_requests_total counter
 * http_requests_total{method="GET",code="200"} 3
 * </pre>
 * <p>
 * 口径与被收编实现逐条对齐：
 * <ul>
 *   <li>整数值去掉小数点（{@code 3} 而不是 {@code 3.0}）—— 时序存储里整数与小数编码不同，
 *       写成 3.0 既多占字节又让文本 diff 全是噪声；</li>
 *   <li>{@code NaN} / {@code +Inf} / {@code -Inf} 用字面量；</li>
 *   <li>标签值转义 {@code \\} {@code \"} {@code \n}，HELP 转义 {@code \\} {@code \n}
 *       —— 与 {@link PrometheusTextParser} 严格对称，漏掉反斜杠会让转义序列被二次解释。</li>
 * </ul>
 * <p>
 * 线程安全：无状态，线程安全。
 */
public final class PrometheusTextWriter {

    private PrometheusTextWriter() {
    }

    /**
     * 渲染成字符串。
     */
    public static String render(List<PrometheusSample> samples) {
        StringBuilder out = new StringBuilder(1024);
        writeTo(out, samples);
        return out.toString();
    }

    /**
     * 渲染并写出。
     */
    public static void write(Writer out, List<PrometheusSample> samples) throws IOException {
        out.write(render(samples));
        out.flush();
    }

    private static void writeTo(StringBuilder out, List<PrometheusSample> samples) {
        if (samples == null || samples.isEmpty()) {
            return;
        }
        // 每个指标名的 HELP/TYPE 只写一次，且按首次出现顺序
        Map<String, String> helps = new LinkedHashMap<>();
        Map<String, String> types = new LinkedHashMap<>();
        for (PrometheusSample sample : samples) {
            if (sample == null) {
                continue;
            }
            if (sample.help() != null && !sample.help().isEmpty()) {
                helps.putIfAbsent(sample.name(), sample.help());
            }
            if (sample.type() != null && !sample.type().isEmpty()) {
                types.putIfAbsent(sample.name(), sample.type());
            }
        }
        for (Map.Entry<String, String> e : helps.entrySet()) {
            out.append("# HELP ").append(e.getKey()).append(' ').append(escapeHelp(e.getValue())).append('\n');
        }
        for (Map.Entry<String, String> e : types.entrySet()) {
            out.append("# TYPE ").append(e.getKey()).append(' ').append(e.getValue()).append('\n');
        }
        for (PrometheusSample sample : samples) {
            if (sample != null) {
                writeSample(out, sample);
            }
        }
    }

    private static void writeSample(StringBuilder out, PrometheusSample sample) {
        out.append(sample.name());
        Map<String, String> labels = sample.labels();
        if (!labels.isEmpty()) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<String, String> e : labels.entrySet()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(e.getKey()).append("=\"").append(escapeLabelValue(e.getValue())).append('"');
            }
            out.append('}');
        }
        out.append(' ').append(formatValue(sample.value()));
        if (sample.timestampMillis() != null) {
            out.append(' ').append(sample.timestampMillis());
        }
        out.append('\n');
    }

    /** 整数值去掉小数点；非有限值用字面量。 */
    static String formatValue(double v) {
        if (Double.isNaN(v)) {
            return "NaN";
        }
        if (v == Double.POSITIVE_INFINITY) {
            return "+Inf";
        }
        if (v == Double.NEGATIVE_INFINITY) {
            return "-Inf";
        }
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return Long.toString((long) v);
        }
        return Double.toString(v);
    }

    static String escapeLabelValue(String v) {
        if (v == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(v.length() + 8);
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\') {
                out.append("\\\\");
            } else if (c == '"') {
                out.append("\\\"");
            } else if (c == '\n') {
                out.append("\\n");
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    static String escapeHelp(String v) {
        if (v == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(v.length() + 8);
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\') {
                out.append("\\\\");
            } else if (c == '\n') {
                out.append("\\n");
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** 便于调用方把「名字 + 标签 + 值」批量组装。 */
    public static List<PrometheusSample> list() {
        return new ArrayList<>();
    }
}
