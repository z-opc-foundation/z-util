package com.zifang.util.monitor.exporter.prometheus;

import com.zifang.util.monitor.MetricsRegistry;
import com.zifang.util.monitor.MetricsSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PrometheusExporter 导出测试。
 */
class PrometheusExporterTest {

    @Test
    void sanitizeMetricNameFollowsPrometheusRules() {
        assertEquals("jvm_memory_heap_used", PrometheusExporter.sanitizeMetricName("jvm.memory.heap.used"));
        assertEquals("a_b_c", PrometheusExporter.sanitizeMetricName("a-b c"));
        assertEquals("_9lives", PrometheusExporter.sanitizeMetricName("9lives"));
        assertEquals("with:colon", PrometheusExporter.sanitizeMetricName("with:colon"));
        assertEquals("", PrometheusExporter.sanitizeMetricName(""));
        assertEquals("", PrometheusExporter.sanitizeMetricName(null));
    }

    @Test
    void convertsSnapshotsToGaugeSamplesAndSkipsNonNumeric() {
        List<MetricsSnapshot> snapshots = Arrays.asList(
                new MetricsSnapshot("app.requests", 5, "请求数", "次", MetricsSnapshot.Category.CUSTOM),
                new MetricsSnapshot("app.ratio", 1.5d, null, null, MetricsSnapshot.Category.JVM),
                new MetricsSnapshot("app.ok", Boolean.TRUE, "健康", null, MetricsSnapshot.Category.OS),
                new MetricsSnapshot("app.numeric_string", "123.5", null, null, MetricsSnapshot.Category.CUSTOM),
                new MetricsSnapshot("app.null", null, null, null, MetricsSnapshot.Category.CUSTOM),
                new MetricsSnapshot("app.error", "ERROR: boom", "坏指标", "ms", MetricsSnapshot.Category.CUSTOM),
                new MetricsSnapshot("app.text", "HotSpot", "JVM 名称", null, MetricsSnapshot.Category.JVM),
                null);

        List<PrometheusSample> samples = PrometheusExporter.toSamples(snapshots);
        Map<String, PrometheusSample> byName = samples.stream()
                .collect(Collectors.toMap(PrometheusSample::name, s -> s));
        assertEquals(4, samples.size());
        assertFalse(byName.containsKey("app_null"));
        assertFalse(byName.containsKey("app_error"));
        assertFalse(byName.containsKey("app_text"));

        PrometheusSample requests = byName.get("app_requests");
        assertEquals(5.0d, requests.value(), 0d);
        assertEquals("gauge", requests.type());
        assertEquals("请求数 (次)", requests.help());
        assertEquals("custom", requests.labels().get("category"));
        assertTrue(requests.timestampMillis() != null && requests.timestampMillis() > 0);

        assertEquals(1.5d, byName.get("app_ratio").value(), 0d);
        assertTrue(byName.get("app_ratio").labels().containsKey("category"));
        assertEquals(1.0d, byName.get("app_ok").value(), 0d);
        assertEquals("健康", byName.get("app_ok").help());
        assertEquals(123.5d, byName.get("app_numeric_string").value(), 0d);
    }

    @Test
    void renderProducesValidPrometheusTextRoundTrip() {
        List<MetricsSnapshot> snapshots = Collections.singletonList(
                new MetricsSnapshot("demo.value", new BigDecimal("42"), "示例值", "ms",
                        MetricsSnapshot.Category.CUSTOM));
        String text = PrometheusExporter.render(snapshots);
        assertTrue(text.contains("# HELP demo_value 示例值 (ms)"), text);
        assertTrue(text.contains("# TYPE demo_value gauge"), text);
        assertTrue(text.contains("demo_value{category=\"custom\"} 42 "), text);

        PrometheusTextParser.ParseResult result = new PrometheusTextParser().parse(text);
        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(1, result.sampleCount());
        PrometheusSample sample = result.samples().get(0);
        assertEquals("demo_value", sample.name());
        assertEquals(42d, sample.value(), 0d);
        assertEquals("示例值 (ms)", sample.help());
        assertEquals("gauge", sample.type());
    }

    @Test
    void exportTextUsesRegistrySnapshotAndToleratesBooleanAndNonFinite() {
        MetricsRegistry registry = MetricsRegistry.getInstance();
        String nameNum = "__prom_test_num__";
        String nameBool = "__prom_test_bool__";
        String nameNaN = "__prom_test_nan__";
        boolean originalEnabled = registry.isEnabled();
        try {
            registry.register(nameNum, MetricsSnapshot.Category.CUSTOM, () -> 7, "数字指标", "个");
            registry.register(nameBool, MetricsSnapshot.Category.CUSTOM, () -> Boolean.FALSE, "布尔指标");
            registry.register(nameNaN, MetricsSnapshot.Category.CUSTOM, () -> Double.NaN, "非数指标");
            String text = new PrometheusExporter(registry).exportText();
            assertTrue(text.contains("__prom_test_num__{category=\"custom\"} 7 "), text);
            assertTrue(text.contains("# HELP __prom_test_num__ 数字指标 (个)"), text);
            assertTrue(text.contains("__prom_test_bool__{category=\"custom\"} 0 "), text);
            assertTrue(text.contains("__prom_test_nan__{category=\"custom\"} NaN "), text);
        } finally {
            registry.unregister(nameNum);
            registry.unregister(nameBool);
            registry.unregister(nameNaN);
            registry.setEnabled(originalEnabled);
        }
    }
}
