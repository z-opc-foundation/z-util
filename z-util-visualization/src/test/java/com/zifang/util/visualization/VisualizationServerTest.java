package com.zifang.util.visualization;

import com.zifang.util.visualization.chart.BarChart;
import com.zifang.util.visualization.chart.Chart;
import com.zifang.util.visualization.chart.LineChart;
import com.zifang.util.visualization.chart.NetworkGraph;
import com.zifang.util.visualization.server.VisualizationServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

class VisualizationServerTest {

    @Test
    void servesRegisteredChartsOverHttp() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        String autoName;
        String url;
        try (VisualizationServer server = new VisualizationServer()) {
            assertTrue(server.port() > 0);
            BarChart bar = new BarChart("销售 <图>", 600, 400);
            bar.addSeries("系列A", java.util.List.of(1.0, 2.0));
            autoName = server.register(bar);
            assertEquals("chart-1", autoName);
            server.register("我的 图表", bar);
            LineChart line = new LineChart("Line");
            line.addSeries("s", java.util.List.of(1.0, 3.0));
            assertEquals("chart-2", server.register(line));
            NetworkGraph net = new NetworkGraph("Net");
            net.addLayer(2, "In");
            assertEquals("chart-3", server.register(net));
            url = server.url();

            HttpResponse<String> health = client.send(
                    HttpRequest.newBuilder(URI.create(url + "health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, health.statusCode());
            assertEquals("ok", health.body());

            HttpResponse<String> index = client.send(
                    HttpRequest.newBuilder(URI.create(url)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, index.statusCode());
            assertTrue(index.headers().firstValue("Content-Type").orElse("").contains("text/html"));
            assertTrue(index.body().contains(autoName));
            assertTrue(index.body().contains("销售 &lt;图&gt;"));
            assertTrue(index.body().contains("/chart/chart-1"));
            assertTrue(index.body().contains("/svg/chart-1"));
            assertTrue(index.body().contains("%E6%88%91%E7%9A%84%20%E5%9B%BE%E8%A1%A8"));

            HttpResponse<String> html = client.send(
                    HttpRequest.newBuilder(URI.create(server.url(autoName))).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, html.statusCode());
            assertTrue(html.headers().firstValue("Content-Type").orElse("").contains("text/html; charset=utf-8"));
            assertEquals("no-store", html.headers().firstValue("Cache-Control").orElse(""));
            assertTrue(html.body().contains("<!DOCTYPE html>"));
            assertTrue(html.body().contains("<svg "));
            assertTrue(html.body().contains("销售 &lt;图&gt;"));

            HttpResponse<String> svg = client.send(
                    HttpRequest.newBuilder(URI.create(server.svgUrl("我的 图表"))).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, svg.statusCode());
            assertTrue(svg.headers().firstValue("Content-Type").orElse("").contains("image/svg+xml"));
            assertTrue(svg.body().startsWith("<svg "));
            assertFalse(svg.body().contains("<!DOCTYPE html>"));

            HttpResponse<String> missing = client.send(
                    HttpRequest.newBuilder(URI.create(url + "chart/nope")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, missing.statusCode());

            HttpResponse<String> badPath = client.send(
                    HttpRequest.newBuilder(URI.create(url + "chart/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(400, badPath.statusCode());

            HttpResponse<String> other = client.send(
                    HttpRequest.newBuilder(URI.create(url + "other")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, other.statusCode());

            HttpResponse<String> post = client.send(
                    HttpRequest.newBuilder(URI.create(url + "chart/chart-1"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(405, post.statusCode());

            HttpResponse<String> head = client.send(
                    HttpRequest.newBuilder(URI.create(url + "health"))
                            .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, head.statusCode());
            assertTrue(head.body().isEmpty());

            assertTrue(server.unregister("我的 图表"));
            HttpResponse<String> gone = client.send(
                    HttpRequest.newBuilder(URI.create(server.svgUrl("我的 图表"))).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, gone.statusCode());
            assertFalse(server.unregister("我的 图表"));

            assertThrows(IllegalArgumentException.class, () -> server.register("a/b", bar));
            assertThrows(IllegalArgumentException.class, () -> server.register("  ", bar));
            assertThrows(NullPointerException.class, () -> server.register("x", (Chart) null));
            assertThrows(IllegalArgumentException.class, () -> new VisualizationServer(70000));
        }
    }

    @Test
    void reflectsDynamicUpdatesAndCloses() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        VisualizationServer server = new VisualizationServer();
        BarChart chart = new BarChart("Dynamic");
        String name = server.register(chart);
        String svgUrl = server.svgUrl(name);

        HttpResponse<String> before = client.send(
                HttpRequest.newBuilder(URI.create(svgUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(before.body().contains("No data"));

        chart.addSeries("A", java.util.List.of(1.0, 5.0));
        HttpResponse<String> after = client.send(
                HttpRequest.newBuilder(URI.create(svgUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertFalse(after.body().contains("No data"));
        assertTrue(after.body().contains(">5<"));

        server.close();
        assertThrows(IOException.class, () -> client.send(
                HttpRequest.newBuilder(URI.create(svgUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofString()));
    }
}
