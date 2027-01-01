package com.zifang.util.http.client;

import com.sun.net.httpserver.HttpServer;
import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestLine;
import com.zifang.util.http.sse.SseStreamHandle;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HttpExecutor 全能力遍历（自建本地 server，零出网）：
 * PATCH / 查询串 / 302 重定向跟随 / 响应头读取 / OPTIONS / multipart 上传回显 / SSE 全事件流。
 * 与 HttpExecutorTest 互补——那边覆盖基础入口，这边覆盖方法与协议能力面。
 */
public class HttpExecutorFullLoopTest {

    private static final HttpExecutor executor = HttpExecutor.getDefault();
    private static HttpServer server;
    private static int port;
    private static File uploadFile;

    @BeforeAll
    public static void startServer() throws Exception {
        uploadFile = File.createTempFile("z-util-http-upload", ".txt");
        try (FileOutputStream out = new FileOutputStream(uploadFile)) {
            out.write("hello-upload-content".getBytes(StandardCharsets.UTF_8));
        }

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();

        // PATCH /patch —— 回显实际收到的方法
        server.createContext("/patch", ex -> {
            readAll(ex.getRequestBody());
            byte[] resp = "{\"method\":\"PATCH\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, resp.length);
            ex.getResponseBody().write(resp);
            ex.close();
        });

        // GET /query —— 回显原始查询串
        server.createContext("/query", ex -> {
            byte[] resp = ex.getRequestURI().getRawQuery().getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, resp.length);
            ex.getResponseBody().write(resp);
            ex.close();
        });

        // GET /redirect —— 302 跳 /target
        server.createContext("/redirect", ex -> {
            ex.getResponseHeaders().add("Location", "/target");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        server.createContext("/target", ex -> {
            byte[] resp = "target-ok".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, resp.length);
            ex.getResponseBody().write(resp);
            ex.close();
        });

        // GET /resp-header —— 带自定义响应头
        server.createContext("/resp-header", ex -> {
            ex.getResponseHeaders().add("X-Custom-Resp", "z-util-42");
            byte[] resp = "ok".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, resp.length);
            ex.getResponseBody().write(resp);
            ex.close();
        });

        // OPTIONS /options —— 204 无 body
        server.createContext("/options", ex -> {
            ex.getResponseHeaders().add("Allow", "GET,POST,PATCH,OPTIONS");
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });

        // POST /upload-echo —— 原样回显请求体（multipart 原文）
        server.createContext("/upload-echo", ex -> {
            byte[] body = readAll(ex.getRequestBody());
            ex.sendResponseHeaders(200, body.length == 0 ? 0 : body.length);
            if (body.length > 0) ex.getResponseBody().write(body);
            ex.close();
        });

        // GET /sse —— 两个事件后自然收流
        server.createContext("/sse", ex -> {
            ex.getResponseHeaders().add("Content-Type", "text/event-stream");
            ex.sendResponseHeaders(200, 0);
            java.io.OutputStream os = ex.getResponseBody();
            os.write("event: msg\ndata: alpha-1\n\n".getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.write("data: alpha-2\n\n".getBytes(StandardCharsets.UTF_8));
            os.flush();
            ex.close();
        });

        server.start();
    }

    @AfterAll
    public static void stopServer() {
        if (server != null) server.stop(0);
        if (uploadFile != null) uploadFile.delete();
    }

    private static String base() {
        return "http://127.0.0.1:" + port;
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    @Test
    public void patchRoundTrip() {
        HttpExecutionResult r = executor.executeByMethodUrl("PATCH", base() + "/patch", null, "{\"x\":1}");
        assertTrue(r.isSuccess(), r.getError());
        assertEquals(200, r.getStatus());
        assertTrue(r.getBody().contains("\"method\":\"PATCH\""), r.getBody());
    }

    @Test
    public void queryStringIsPreserved() {
        HttpExecutionResult r = executor.executeByMethodUrl("GET", base() + "/query?a=1&b=two", null, null);
        assertTrue(r.isSuccess(), r.getError());
        assertEquals("a=1&b=two", r.getBody());
    }

    @Test
    public void redirectIsFollowedToFinalResponse() {
        // Redirect.NORMAL：同源 302 自动跟随，拿到的是最终响应而非 302 本身
        HttpExecutionResult r = executor.executeByMethodUrl("GET", base() + "/redirect", null, null);
        assertTrue(r.isSuccess(), r.getError());
        assertEquals(200, r.getStatus());
        assertEquals("target-ok", r.getBody());
    }

    @Test
    public void responseHeadersAreExposed() {
        HttpExecutionResult r = executor.executeByMethodUrl("GET", base() + "/resp-header", null, null);
        assertTrue(r.isSuccess(), r.getError());
        Map<String, String> headers = r.getHeaders();
        assertNotNull(headers);
        boolean found = headers.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("X-Custom-Resp"));
        assertTrue(found, "响应头应可读取，实际键集: " + headers.keySet());
    }

    @Test
    public void optionsRequestSucceedsWithoutBody() {
        HttpExecutionResult r = executor.executeByMethodUrl("OPTIONS", base() + "/options", null, null);
        assertTrue(r.isSuccess(), r.getError());
        assertEquals(204, r.getStatus());
    }

    @Test
    public void uploadEchoesMultipartBody() {
        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine rl = new HttpRequestLine();
        rl.setRequestMethod(RequestMethod.POST);
        rl.setUrl(base() + "/upload-echo");
        def.setHttpRequestLine(rl);

        HttpExecutionResult r = executor.sendUpload(def, "file", uploadFile);

        assertTrue(r.isSuccess(), r.getError());
        assertTrue(r.getBody().contains("name=\"file\"; filename=\"" + uploadFile.getName() + "\""), r.getBody());
        assertTrue(r.getBody().contains("hello-upload-content"), "文件字节应原样到达: " + r.getBody());
        assertTrue(r.getBody().contains("Content-Type: application/octet-stream"), r.getBody());
    }

    @Test
    public void sendSseReceivesAllEventsUntilClose() throws Exception {
        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine rl = new HttpRequestLine();
        rl.setRequestMethod(RequestMethod.GET);
        rl.setUrl(base() + "/sse");
        def.setHttpRequestLine(rl);

        CountDownLatch latch = new CountDownLatch(2);
        StringBuilder names = new StringBuilder();
        java.util.List<String> payloads = new java.util.ArrayList<>();
        SseStreamHandle handle = executor.sendSse(def, ev -> {
            payloads.add(ev.getBody());
            names.append(ev.getSource()).append(',');
            latch.countDown();
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS), "5s 内应收齐 2 个事件: " + payloads);
        assertEquals("alpha-1", payloads.get(0));
        assertEquals("alpha-2", payloads.get(1));
        assertTrue(names.toString().contains("SSE"), names.toString());
        handle.cancel();
    }
}
