package com.zifang.util.monitor;

import com.zifang.util.monitor.sampling.MetricDefinition;
import com.zifang.util.monitor.sampling.MetricsSampler;
import com.zifang.util.monitor.sampling.Monitor;
import com.zifang.util.monitor.sampling.SampleSink;
import com.zifang.util.monitor.sampling.store.InMemorySampleStore;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 监控服务器测试。
 */
class MonitorServerTest {

    private static final class FakeSampler implements MetricsSampler {

        @Override
        public String id() {
            return "fake";
        }

        @Override
        public Collection<MetricDefinition> definitions() {
            return Collections.singletonList(new MetricDefinition(
                    "fake.counter", MetricDefinition.Category.CUSTOM, "count",
                    MetricDefinition.Type.COUNTER, "自增计数器"));
        }

        @Override
        public void sample(SampleSink sink) {
            sink.put("fake.counter", 42);
        }
    }

    private static MonitorServer startServer() throws Exception {
        Monitor monitor = Monitor.builder()
                .sampler(new FakeSampler())
                .store(InMemorySampleStore.builder().build())
                .build();
        monitor.sampleNow();
        monitor.sampleNow();

        MonitorServer server = MonitorServer.builder()
                .port(0)
                .registerDefaultMonitor()
                .monitor(monitor)
                .build()
                .start();
        return server;
    }

    private static String fetch(String path) throws Exception {
        URL url = new URL("http://127.0.0.1:" + CURRENT_PORT + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("GET");
        try (InputStream in = connection.getInputStream();
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } finally {
            connection.disconnect();
        }
    }

    private static int CURRENT_PORT;

    @Test
    /**
     * testTrendEndpoints方法。
     */
    void testTrendEndpoints() throws Exception {
        MonitorServer server = startServer();
        CURRENT_PORT = server.getPort();
        try {
            String charts = fetch("/charts");
            assertTrue(charts.contains("fake.counter"));
            assertTrue(charts.contains("Z-Util Monitor 趋势"));

            String svg = fetch("/chart.svg?metric=fake.counter&window=60");
            assertTrue(svg.contains("<svg"));
            assertTrue(svg.contains("polyline"));

            String series = fetch("/series?metric=fake.counter&window=60");
            assertTrue(series.contains("\"metric\":\"fake.counter\""));
            assertTrue(series.contains("\"v\":42.0"));

            String json = fetch("/json");
            assertTrue(json.contains("\"metrics\""));

            String prometheus = fetch("/prometheus");
            assertTrue(prometheus.contains("# TYPE jvm_memory_heap_used gauge"), prometheus);
            assertTrue(prometheus.contains("# HELP jvm_memory_heap_used"), prometheus);
            assertTrue(prometheus.contains("jvm_memory_heap_used{category=\"jvm\"}"), prometheus);
            assertTrue(prometheus.contains("jvm_thread_count{category=\"thread\"}"), prometheus);
        } finally {
            server.stop();
            CURRENT_PORT = 0;
        }
    }

    @Test
    /**
     * testSeriesRequiresMetric方法。
     */
    void testSeriesRequiresMetric() throws Exception {
        MonitorServer server = startServer();
        CURRENT_PORT = server.getPort();
        try {
            URL url = new URL("http://127.0.0.1:" + CURRENT_PORT + "/series");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            assertEquals(400, connection.getResponseCode());
            connection.disconnect();
        } finally {
            server.stop();
            CURRENT_PORT = 0;
        }
    }
    @Test
    void testAuthTokenProtectsEndpoints() throws Exception {
        MonitorServer server = MonitorServer.builder()
                .port(0)
                .authToken("s3cret")
                .build()
                .start();
        int port = server.getPort();
        try {
            assertEquals(401, status(port, "/health", null));
            assertEquals(200, status(port, "/health", "Bearer s3cret"));
            assertEquals(200, status(port, "/health?token=s3cret", null));
            assertEquals(401, status(port, "/health?token=wrong", null));
        } finally {
            server.stop();
        }
    }

    private static int status(int port, String path, String authHeader) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "http://127.0.0.1:" + port + path).openConnection();
        connection.setRequestMethod("GET");
        if (authHeader != null) {
            connection.setRequestProperty("Authorization", authHeader);
        }
        int code = connection.getResponseCode();
        connection.disconnect();
        return code;
    }

    @Test
    void testRestartReleasesExecutorAndServesAgain() throws Exception {
        MonitorServer server = MonitorServer.builder()
                .port(0)
                .monitor(Monitor.builder()
                        .sampler(new FakeSampler())
                        .store(InMemorySampleStore.builder().build())
                        .build())
                .build()
                .start();
        int firstPort = server.getPort();
        try {
            assertTrue(fetchOn(firstPort, "/health").contains("UP"));
            server.restart();
            int secondPort = server.getPort();
            assertTrue(secondPort > 0);
            assertTrue(fetchOn(secondPort, "/health").contains("UP"));
        } finally {
            server.stop();
        }
    }

    private static String fetchOn(int port, String path) throws Exception {
        URL url = new URL("http://127.0.0.1:" + port + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        try (InputStream in = connection.getInputStream();
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } finally {
            connection.disconnect();
        }
    }

    @Test
    void testSeriesEscapesMetricInJson() throws Exception {
        Monitor monitor = Monitor.builder()
                .sampler(new FakeSampler())
                .store(InMemorySampleStore.builder().build())
                .build();
        MonitorServer server = MonitorServer.builder()
                .port(0)
                .monitor(monitor)
                .build()
                .start();
        int port = server.getPort();
        try {
            String rawMetric = "a\"b\nc";
            String response = fetchOn(port, "/series?metric=" + URLEncoder.encode(rawMetric, "UTF-8"));
            com.zifang.util.json.model.JsonObject parsed =
                    com.zifang.util.json.JsonUtil.parseObject(response);
            assertEquals(rawMetric, parsed.getString("metric"));
        } finally {
            server.stop();
        }
    }

}
