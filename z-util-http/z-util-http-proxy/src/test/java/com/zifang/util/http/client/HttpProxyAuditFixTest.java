package com.zifang.util.http.client;

import com.sun.net.httpserver.HttpServer;
import com.zifang.util.http.base.define.GetMapping;
import com.zifang.util.http.base.define.RestController;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：代理拦截 Object 方法，失败/非 2xx 抛异常而不是静默吞错。 */
class HttpProxyAuditFixTest {

    private static HttpServer server;
    private static int port;

    @RestController("/api")
    public interface Api {
        @GetMapping("/ok")
        String ok();

        @GetMapping("/fail")
        String fail();
    }

    @BeforeAll
    static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/api/ok", ex -> {
            byte[] body = "ok-body".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.createContext("/api/fail", ex -> {
            byte[] body = "server-error".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(500, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
    }

    @AfterAll
    static void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void objectMethodsAreInterceptedWithoutHttpCall() {
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("baseUrl", "http://127.0.0.1:1"); // 不可达，若发请求必失败
        Api api = HttpClientFactory.create(Api.class, ctx);
        Object obj = api;
        assertTrue(obj.toString().contains("HttpProxy"), obj.toString());
        assertEquals(obj.hashCode(), obj.hashCode());
        assertTrue(obj.equals(obj));
        assertFalse(obj.equals(new Object()));
    }

    @Test
    void successReturnsBodyAndServerErrorThrows() {
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("baseUrl", "http://127.0.0.1:" + port);
        Api api = HttpClientFactory.create(Api.class, ctx);
        assertEquals("ok-body", api.ok());

        RuntimeException ex = assertThrows(RuntimeException.class, api::fail);
        assertTrue(ex.getMessage().contains("500"), ex.getMessage());
        assertTrue(ex.getMessage().contains("server-error"), ex.getMessage());
    }

    @Test
    void transportFailureThrows() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("baseUrl", "http://127.0.0.1:" + closedPort);
        Api api = HttpClientFactory.create(Api.class, ctx);
        RuntimeException ex = assertThrows(RuntimeException.class, api::ok);
        assertTrue(ex.getMessage().contains("HTTP request failed"), ex.getMessage());
    }
}
