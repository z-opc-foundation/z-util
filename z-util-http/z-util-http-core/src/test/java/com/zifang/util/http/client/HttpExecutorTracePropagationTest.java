package com.zifang.util.http.client;

import com.sun.net.httpserver.HttpServer;
import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestLine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 出站追踪传播：MDC 中的 traceparent / grayTag 自动注入请求头（execute / upload / async），
 * 调用方显式传入的头优先。
 */
public class HttpExecutorTracePropagationTest {

    private static final String TRACE = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private static HttpServer server;
    private static int port;
    private static File uploadFile;

    @BeforeAll
    public static void startServer() throws Exception {
        uploadFile = File.createTempFile("z-util-http-trace", ".txt");
        try (FileOutputStream out = new FileOutputStream(uploadFile)) {
            out.write("hello".getBytes(StandardCharsets.UTF_8));
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/echo-headers", ex -> {
            try {
                readAll(ex.getRequestBody());
                StringBuilder sb = new StringBuilder();
                sb.append("traceparent=").append(ex.getRequestHeaders().getFirst("traceparent")).append('\n');
                sb.append("gray=").append(ex.getRequestHeaders().getFirst("X-Gray-Tag")).append('\n');
                byte[] resp = sb.toString().getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "text/plain;charset=UTF-8");
                ex.sendResponseHeaders(200, resp.length);
                ex.getResponseBody().write(resp);
            } finally {
                ex.close();
            }
        });
        server.start();
    }

    @AfterAll
    public static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
        if (uploadFile != null) {
            uploadFile.delete();
        }
    }

    @AfterEach
    public void clearMdc() {
        MDC.clear();
    }

    private static String base() {
        return "http://127.0.0.1:" + port + "/echo-headers";
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    @Test
    public void syncExecuteInjectsTraceparentAndGrayFromMdc() {
        MDC.put("traceparent", TRACE);
        MDC.put("grayTag", "blue");

        HttpExecutionResult r = HttpExecutor.getDefault().executeByMethodUrl("GET", base(), null, null);

        assertTrue(r.isSuccess());
        assertTrue(r.getBody().contains("traceparent=" + TRACE));
        assertTrue(r.getBody().contains("gray=blue"));
    }

    @Test
    public void explicitHeadersTakePrecedenceOverMdc() {
        MDC.put("traceparent", TRACE);
        MDC.put("grayTag", "blue");
        Map<String, String> headers = new HashMap<>();
        headers.put("traceparent", "00-11111111111111111111111111111111-2222222222222222-01");
        headers.put("X-Gray-Tag", "green");

        HttpExecutionResult r = HttpExecutor.getDefault().executeByMethodUrl("GET", base(), headers, null);

        assertTrue(r.isSuccess());
        assertTrue(r.getBody().contains("traceparent=00-11111111111111111111111111111111-2222222222222222-01"));
        assertTrue(r.getBody().contains("gray=green"));
        assertFalse(r.getBody().contains(TRACE));
    }

    @Test
    public void uploadInjectsTraceHeaders() throws Exception {
        MDC.put("traceparent", TRACE);
        MDC.put("grayTag", "blue");

        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine rl = new HttpRequestLine();
        rl.setRequestMethod(RequestMethod.POST);
        rl.setUrl(base());
        def.setHttpRequestLine(rl);

        HttpExecutionResult r = HttpExecutor.getDefault().sendUpload(def, "file", uploadFile);

        assertTrue(r.isSuccess());
        assertTrue( r.getBody().contains("traceparent=" + TRACE), "upload 请求应透传 traceparent: " + r.getBody());
        assertTrue( r.getBody().contains("gray=blue"), "upload 请求应透传灰度标签: " + r.getBody());
    }

    @Test
    public void asyncCapturesMdcAtSubmitTime() throws Exception {
        MDC.put("traceparent", TRACE);
        MDC.put("grayTag", "blue");

        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine rl = new HttpRequestLine();
        rl.setRequestMethod(RequestMethod.GET);
        rl.setUrl(base());
        def.setHttpRequestLine(rl);

        CompletableFuture<HttpExecutionResult> future = HttpExecutor.getDefault().sendAsync(def);
        // 调用线程立刻清空 MDC：异步任务应使用提交时捕获的上下文
        MDC.clear();

        HttpExecutionResult r = future.get(5, TimeUnit.SECONDS);
        assertNotNull(r);
        assertTrue(r.isSuccess());
        assertTrue(r.getBody().contains("traceparent=" + TRACE));
        assertTrue(r.getBody().contains("gray=blue"));
        assertEquals(null, MDC.get("traceparent"));
    }
}
