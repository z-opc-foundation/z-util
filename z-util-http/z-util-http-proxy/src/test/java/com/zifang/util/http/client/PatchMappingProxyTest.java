package com.zifang.util.http.client;

import com.sun.net.httpserver.HttpServer;
import com.zifang.util.http.base.define.PatchMapping;
import com.zifang.util.http.base.define.PathVariable;
import com.zifang.util.http.base.define.RequestBody;
import com.zifang.util.http.base.define.RestController;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代理层 PATCH 支持：@PatchMapping 应生成 PATCH 请求并正确替换路径变量、序列化请求体。
 */
public class PatchMappingProxyTest {

    private static HttpServer server;
    private static final AtomicReference<String> METHOD = new AtomicReference<>();
    private static final AtomicReference<String> PATH = new AtomicReference<>();
    private static final AtomicReference<String> BODY = new AtomicReference<>();

    @BeforeAll
    public static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            METHOD.set(exchange.getRequestMethod());
            PATH.set(exchange.getRequestURI().getPath());
            BODY.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = "patched".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
    }

    @AfterAll
    public static void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void patchMappingInvokesPatchWithPathVariableAndBody() {
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("baseUrl", "http://127.0.0.1:" + server.getAddress().getPort());
        HttpRequestInvocationHandler handler = new HttpRequestInvocationHandler(PatchApi.class, ctx);
        PatchApi api = (PatchApi) Proxy.newProxyInstance(
                PatchApi.class.getClassLoader(), new Class<?>[]{PatchApi.class}, handler);

        Map<String, Object> payload = new HashMap<>();
        payload.put("name", "apple");
        String result = api.patch(42, payload);

        assertEquals("patched", result);
        assertEquals("PATCH", METHOD.get());
        assertEquals("/api/items/42", PATH.get());
        assertTrue(BODY.get().contains("\"name\""), BODY.get());
        assertTrue(BODY.get().contains("apple"), BODY.get());
    }

    @RestController("/api")
    public interface PatchApi {
        @PatchMapping("/items/{id}")
        String patch(@PathVariable("id") long id, @RequestBody Map<String, Object> body);
    }
}
