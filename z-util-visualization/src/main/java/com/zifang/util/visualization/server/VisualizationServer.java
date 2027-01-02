package com.zifang.util.visualization.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zifang.util.visualization.chart.Chart;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 基于 JDK 内置 HttpServer 的可视化渲染服务：注册 {@link Chart} 后通过 HTTP 返回 HTML 或 SVG。
 * 默认绑定 127.0.0.1 随机端口，仅本机可访问。
 */
public final class VisualizationServer implements AutoCloseable {

    private final HttpServer server;
    private final ExecutorService executor;
    private final Map<String, Chart> charts = new ConcurrentHashMap<>();
    private final AtomicInteger autoSequence = new AtomicInteger(1);

    public VisualizationServer() throws IOException {
        this(0);
    }

    public VisualizationServer(int port) throws IOException {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port out of range: " + port);
        }
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        this.executor = Executors.newCachedThreadPool(r -> {
            Thread thread = new Thread(r, "z-util-visualization-http");
            thread.setDaemon(true);
            return thread;
        });
        this.server.setExecutor(executor);
        this.server.createContext("/", this::handle);
        this.server.start();
    }

    public String register(Chart chart) {
        String name = "chart-" + autoSequence.getAndIncrement();
        register(name, chart);
        return name;
    }

    public void register(String name, Chart chart) {
        Objects.requireNonNull(chart, "chart");
        charts.put(normalizeName(name), chart);
    }

    public boolean unregister(String name) {
        return charts.remove(normalizeName(name)) != null;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String url() {
        return "http://127.0.0.1:" + port() + "/";
    }

    public String url(String name) {
        return url() + "chart/" + encode(normalizeName(name));
    }

    public String svgUrl(String name) {
        return url() + "svg/" + encode(normalizeName(name));
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            boolean head = "HEAD".equalsIgnoreCase(method);
            if (!"GET".equalsIgnoreCase(method) && !head) {
                respondText(exchange, 405, "text/plain; charset=utf-8", "method not allowed\n", false);
                return;
            }
            String rawPath = exchange.getRequestURI().getRawPath();
            if (rawPath == null || rawPath.isEmpty()) {
                rawPath = "/";
            }
            if ("/".equals(rawPath) || "/index.html".equals(rawPath)) {
                respondText(exchange, 200, "text/html; charset=utf-8", indexHtml(), head);
                return;
            }
            if ("/health".equals(rawPath)) {
                respondText(exchange, 200, "text/plain; charset=utf-8", "ok", head);
                return;
            }
            if (rawPath.startsWith("/chart/") || rawPath.startsWith("/svg/")) {
                boolean svg = rawPath.startsWith("/svg/");
                String encoded = rawPath.substring(svg ? "/svg/".length() : "/chart/".length());
                String name;
                try {
                    name = normalizeName(URLDecoder.decode(encoded, StandardCharsets.UTF_8));
                } catch (IllegalArgumentException e) {
                    respondText(exchange, 400, "text/plain; charset=utf-8",
                            "invalid chart name\n", head);
                    return;
                }
                Chart chart = charts.get(name);
                if (chart == null) {
                    respondText(exchange, 404, "text/plain; charset=utf-8", "chart not found\n", head);
                    return;
                }
                try {
                    if (svg) {
                        respondText(exchange, 200, "image/svg+xml; charset=utf-8", chart.toSvg(), head);
                    } else {
                        respondText(exchange, 200, "text/html; charset=utf-8", chart.toHtml(), head);
                    }
                } catch (RuntimeException e) {
                    respondText(exchange, 500, "text/plain; charset=utf-8",
                            "render failed: " + e.getClass().getSimpleName() + "\n", head);
                }
                return;
            }
            respondText(exchange, 404, "text/plain; charset=utf-8", "not found\n", head);
        } finally {
            exchange.close();
        }
    }

    private String indexHtml() {
        Map<String, Chart> sorted = new TreeMap<>(charts);
        StringBuilder items = new StringBuilder();
        for (Map.Entry<String, Chart> entry : sorted.entrySet()) {
            String encoded = encode(entry.getKey());
            items.append("<li><a href=\"/chart/").append(encoded).append("\">")
                    .append(escape(entry.getKey())).append("</a> — ")
                    .append(escape(entry.getValue().getTitle()))
                    .append(" <a href=\"/svg/").append(encoded).append("\">[svg]</a></li>\n");
        }
        return "<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n<meta charset=\"UTF-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>z-util visualization</title>\n<style>\n"
                + "*{box-sizing:border-box}\n"
                + "body{margin:0;padding:24px;background:#0f172a;color:#e2e8f0;"
                + "font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif}\n"
                + ".card{max-width:960px;margin:0 auto;background:#111827;border-radius:12px;padding:16px}\n"
                + "h1{font-size:20px;margin:8px 0 16px}a{color:#60a5fa;text-decoration:none}\n"
                + "a:hover{text-decoration:underline}li{margin:8px 0;line-height:1.6}\n"
                + ".muted{color:#94a3b8;font-size:14px}\n"
                + "</style>\n</head>\n<body>\n<main class=\"card\">\n"
                + "<h1>z-util visualization</h1>\n"
                + (items.length() == 0
                ? "<p class=\"muted\">No charts registered.</p>\n"
                : "<ul>\n" + items + "</ul>\n")
                + "</main>\n</body>\n</html>\n";
    }

    private void respondText(HttpExchange exchange, int status, String contentType, String body, boolean head)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        if (head) {
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(bytes.length));
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String normalizeName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("chart name must not be null");
        }
        String normalized = name.trim();
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty() || normalized.contains("/")) {
            throw new IllegalArgumentException("invalid chart name: " + name);
        }
        return normalized;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
