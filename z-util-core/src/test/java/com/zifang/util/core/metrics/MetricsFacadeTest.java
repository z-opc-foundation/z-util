package com.zifang.util.core.metrics;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MetricsFacadeTest {

    @AfterEach
    void restoreBackend() {
        Metrics.setBackend(null);
    }

    @Test
    void defaultBackendIsNoopAndZeroValue() {
        Counter c = Metrics.counter("requests");
        c.increment();
        c.add(5);
        assertEquals(0L, c.count());
        Timer t = Metrics.timer("latency");
        t.recordNanos(100);
        assertEquals(0L, t.count());
        assertEquals(0L, t.totalNanos());
        assertEquals("noop", Metrics.backend().name());
    }

    @Test
    void simpleBackendAggregatesCountersTimersAndGauges() {
        SimpleMetricsBackend backend = new SimpleMetricsBackend();
        Metrics.setBackend(backend);

        MetricTag route = MetricTag.of("route", "/orders");
        Metrics.counter("http.requests", route).increment();
        Metrics.counter("http.requests", route).add(4);
        Metrics.counter("http.requests", MetricTag.of("route", "/users")).add(2);
        assertEquals(5L, Metrics.counter("http.requests", route).count());
        assertEquals(2L, Metrics.counter("http.requests", MetricTag.of("route", "/users")).count());

        Timer timer = Metrics.timer("http.latency", route);
        timer.recordNanos(150);
        String result = timer.record(() -> "ok");
        assertEquals("ok", result);
        timer.record(() -> {
        });
        assertEquals(3L, timer.count());
        assertTrue(timer.totalNanos() >= 150L);

        Metrics.gauge("queue.depth", () -> 9.0);
        assertEquals(9.0, backend.gaugeValue("queue.depth", java.util.Collections.emptyList()));
        assertNull(backend.gaugeValue("missing", java.util.Collections.emptyList()));

        backend.clear();
        assertEquals(0L, Metrics.counter("http.requests", route).count());
    }

    @Test
    void invalidNamesAndTagsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> Metrics.counter(""));
        assertThrows(IllegalArgumentException.class, () -> Metrics.counter(null));
        assertThrows(IllegalArgumentException.class, () -> MetricTag.of("", "v"));
        assertThrows(IllegalArgumentException.class, () -> MetricTag.of(null, "v"));
        MetricTag t = MetricTag.of("k", null);
        assertEquals("", t.getValue());
        assertEquals(t, MetricTag.of("k", ""));
        assertEquals(t.hashCode(), MetricTag.of("k", "").hashCode());
        assertEquals("k=", t.toString());
        SimpleMetricsBackend backend = new SimpleMetricsBackend();
        assertThrows(IllegalArgumentException.class, () -> backend.gauge("g", null, null));
    }

    @Test
    void tagOrderDoesNotChangeIdentity() {
        SimpleMetricsBackend backend = new SimpleMetricsBackend();
        Metrics.setBackend(backend);
        Metrics.counter("m", MetricTag.of("a", "1"), MetricTag.of("b", "2")).increment();
        Metrics.counter("m", MetricTag.of("b", "2"), MetricTag.of("a", "1")).increment();
        assertEquals(2L, Metrics.counter("m", MetricTag.of("a", "1"), MetricTag.of("b", "2")).count());
        assertThrows(IllegalArgumentException.class,
                () -> Metrics.counter("m", (MetricTag[]) new MetricTag[]{null}));
    }
}
