package com.zifang.util.monitor.exporter.prometheus;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文本格式读写的正反两侧：写出去再读回来必须逐字段相等（转义严格对称），
 * 坏行只记账不连坐好样本。
 */
public class PrometheusTextTest {

    private final PrometheusTextParser parser = new PrometheusTextParser();

    private static Map<String, String> labels(String... kv) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(kv[i], kv[i + 1]);
        }
        return map;
    }

    @Test
    public void roundTripKeepsNameLabelsValueMetaAndTimestamp() {
        List<PrometheusSample> samples = new ArrayList<>();
        samples.add(new PrometheusSample("http_requests_total", labels("method", "GET", "code", "200"),
                3d, 1730000000000L, "counter", "请求总数"));
        samples.add(PrometheusSample.of("jvm_memory_used_bytes", labels("area", "heap"), 12345.5d));

        String text = PrometheusTextWriter.render(samples);
        PrometheusTextParser.ParseResult result = parser.parse(text);

        assertFalse( result.hasErrors(), "写出去再读回来不应有坏行: " + result.errors());
        assertEquals(2, result.sampleCount());

        PrometheusSample first = result.samples().get(0);
        assertEquals("http_requests_total", first.name());
        assertEquals("GET", first.labels().get("method"));
        assertEquals("200", first.labels().get("code"));
        assertEquals(3d, first.value(), 0d);
        assertEquals(Long.valueOf(1730000000000L), first.timestampMillis());
        assertEquals("counter", first.type());
        assertEquals("请求总数", first.help());

        PrometheusSample second = result.samples().get(1);
        assertEquals(12345.5d, second.value(), 0d);
    }

    @Test
    public void seriesKeyCombinesNameAndLabels() {
        PrometheusSample sample = PrometheusSample.of("http_requests_total",
                labels("method", "GET", "code", "200"), 3d);
        assertEquals("http_requests_total{method=GET,code=200}", sample.seriesKey());
        assertEquals("up", PrometheusSample.of("up", null, 1d).seriesKey());
    }

    @Test
    public void escapesAreSymmetric() {
        String tricky = "a\\b\"c\nd";
        List<PrometheusSample> samples = new ArrayList<>();
        samples.add(new PrometheusSample("m", labels("k", tricky), 1d, null, "gauge", "help\\with\nnewline"));

        String text = PrometheusTextWriter.render(samples);
        PrometheusTextParser.ParseResult result = parser.parse(text);

        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(tricky, result.samples().get(0).labels().get("k"));
        assertEquals("help\\with\nnewline", result.samples().get(0).help());
    }

    @Test
    public void specialValuesSurviveRoundTrip() {
        List<PrometheusSample> samples = new ArrayList<>();
        samples.add(PrometheusSample.of("a", null, Double.NaN));
        samples.add(PrometheusSample.of("b", null, Double.POSITIVE_INFINITY));
        samples.add(PrometheusSample.of("c", null, Double.NEGATIVE_INFINITY));

        PrometheusTextParser.ParseResult result = parser.parse(PrometheusTextWriter.render(samples));

        assertFalse(result.hasErrors(), result.errors().toString());
        assertTrue(Double.isNaN(result.samples().get(0).value()));
        assertEquals(Double.POSITIVE_INFINITY, result.samples().get(1).value(), 0d);
        assertEquals(Double.NEGATIVE_INFINITY, result.samples().get(2).value(), 0d);
    }

    @Test
    public void integerValuesDropDecimalPoint() {
        String text = PrometheusTextWriter.render(
                java.util.Collections.singletonList(PrometheusSample.of("m", null, 3d)));
        assertTrue( text.contains("m 3\n"), "整数值不应写成 3.0: " + text);
    }

    @Test
    public void badLinesAreAccountedAndGoodSamplesSurvive() {
        String text = "# TYPE ok counter\n"
                + "ok 1\n"
                + "broken{unclosed=\"x\" 2\n"
                + "novalue\n"
                + "bad_value abc\n"
                + "ok 2\n";

        PrometheusTextParser.ParseResult result = parser.parse(text);

        assertEquals( 2,  result.sampleCount(), "好样本必须照收");
        assertEquals( 3,  result.errorCount(), "坏行必须记账");
        assertEquals(2, result.samples().get(1).value(), 0d);
    }

    @Test
    public void nullAndEmptyAreSafe() {
        assertEquals(0, parser.parse(null).sampleCount());
        assertEquals(0, parser.parse("").sampleCount());
        assertFalse(parser.parse(null).hasErrors());
        assertEquals("", PrometheusTextWriter.render(null));
    }

    @Test
    public void unknownCommentsAreIgnored() {
        PrometheusTextParser.ParseResult result = parser.parse("# 随便什么注释\nm 1\n");
        assertEquals(1, result.sampleCount());
        assertFalse(result.hasErrors());
    }

    @Test
    public void labelValueMustBeQuoted() {
        PrometheusTextParser.ParseResult result = parser.parse("m{k=v} 1\n");
        assertEquals(0, result.sampleCount());
        assertEquals(1, result.errorCount());
        assertTrue(result.errors().get(0).reason().contains("双引号"));
    }

    @Test
    public void trailingGarbageIsRejected() {
        PrometheusTextParser.ParseResult result = parser.parse("m 1 2 3\n");
        assertEquals(1, result.errorCount());
    }

    @Test
    public void emptyLabelBlockIsFine() {
        PrometheusTextParser.ParseResult result = parser.parse("m{} 1\n");
        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(1, result.sampleCount());
        assertTrue(result.samples().get(0).labels().isEmpty());
    }
}
