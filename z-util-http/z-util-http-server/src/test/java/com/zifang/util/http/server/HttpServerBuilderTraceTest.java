package com.zifang.util.http.server;

import com.zifang.util.core.gray.GrayContext;
import com.zifang.util.core.trace.TraceContextHolder;
import com.zifang.util.http.base.define.GetMapping;
import com.zifang.util.http.base.define.RestController;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 服务端入站追踪传播：解析 traceparent / X-Gray-Tag 绑定线程上下文，
 * 响应回传 X-Trace-Id / X-Span-Id，请求结束清理上下文。
 */
public class HttpServerBuilderTraceTest {

    private static final String UPSTREAM =
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private static HttpServerBuilder builder;
    private static int port;

    @RestController("/trace")
    public static class TraceController {
        @GetMapping("/who")
        public String who() {
            return TraceContextHolder.currentTraceId() + "|"
                    + TraceContextHolder.currentSpanId() + "|"
                    + TraceContextHolder.current().parentSpanId() + "|"
                    + GrayContext.current();
        }
    }

    @BeforeAll
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        builder = HttpServerBuilder.bindPort(port).proxy(new TraceController()).start();
    }

    @AfterAll
    public static void stop() {
        if (builder != null) {
            builder.stop();
        }
    }

    private static HttpURLConnection open(String method, String path, String traceparent, String gray) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(3000);
        conn.setReadTimeout(3000);
        if (traceparent != null) {
            conn.setRequestProperty("traceparent", traceparent);
        }
        if (gray != null) {
            conn.setRequestProperty("X-Gray-Tag", gray);
        }
        return conn;
    }

    private static String body(HttpURLConnection conn) throws Exception {
        java.io.InputStream in = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (in == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    @Test
    public void inboundTraceparentContinuesTraceAndEchoesResponseHeaders() throws Exception {
        HttpURLConnection conn = open("GET", "/trace/who", UPSTREAM, "blue");
        assertEquals(200, conn.getResponseCode());
        String[] parts = body(conn).split("\\|", -1);

        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", parts[0]);
        assertEquals(16, parts[1].length());
        assertNotEquals("00f067aa0ba902b7", parts[1]);
        assertEquals("00f067aa0ba902b7", parts[2]);
        assertEquals("blue", parts[3]);

        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", conn.getHeaderField("X-Trace-Id"));
        assertEquals(parts[1], conn.getHeaderField("X-Span-Id"));
    }

    @Test
    public void missingTraceparentStartsNewTraceAndContextIsCleaned() throws Exception {
        HttpURLConnection first = open("GET", "/trace/who", null, null);
        assertEquals(200, first.getResponseCode());
        String[] parts = body(first).split("\\|", -1);
        assertEquals(32, parts[0].length());
        assertEquals("0000000000000000", parts[2]);

        // 下一请求不带 traceparent 必须是全新 traceId（上一请求上下文已清理，不串味）
        HttpURLConnection second = open("GET", "/trace/who", null, null);
        String[] parts2 = body(second).split("\\|", -1);
        assertNotNull(parts2[0]);
        assertEquals(32, parts2[0].length());
        assertNotEquals(parts[0], parts2[0]);
    }

    @Test
    public void notFoundAlsoCarriesTraceHeaders() throws Exception {
        HttpURLConnection conn = open("GET", "/no-such-path", UPSTREAM, null);
        assertEquals(404, conn.getResponseCode());
        assertEquals("Not Found", body(conn));
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", conn.getHeaderField("X-Trace-Id"));
        assertTrue(conn.getHeaderField("X-Span-Id").length() == 16);
    }
}
