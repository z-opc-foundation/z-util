package com.zifang.util.http.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * writeTimeout 生效路径：JDK HttpClient 无独立写超时，本实现把带 body 请求的
 * 请求级 timeout 收紧为 min(readTimeout, writeTimeout)，无 body 请求仍用 readTimeout。
 */
public class HttpExecutorWriteTimeoutTest {

    private static HttpServer server;
    private static int port;

    @BeforeAll
    public static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/delay", exchange -> {
            try {
                Thread.sleep(400);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] resp = "done".getBytes(StandardCharsets.UTF_8);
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

    private String url() {
        return "http://127.0.0.1:" + port + "/delay";
    }

    @Test
    public void writeTimeoutTightensRequestTimeoutWhenBodyPresent() {
        HttpExecutor executor = new HttpExecutor(2000, 3000, 150, TimeUnit.MILLISECONDS);
        long start = System.currentTimeMillis();
        HttpExecutionResult result = executor.executeByMethodUrl("POST", url(),
                null, "{\"k\":\"v\"}");
        long elapsed = System.currentTimeMillis() - start;

        assertFalse(result.isSuccess(), "带 body 的请求应被 writeTimeout(150ms) 超时中断");
        assertTrue(elapsed < 2500, "应在远小于 readTimeout 的时间内失败，实际 " + elapsed + "ms");
    }

    @Test
    public void requestWithoutBodyStillUsesReadTimeout() {
        HttpExecutor executor = new HttpExecutor(2000, 3000, 150, TimeUnit.MILLISECONDS);
        HttpExecutionResult result = executor.executeByMethodUrl("GET", url(), null, null);
        assertTrue(result.isSuccess(), "无 body 请求不应受 writeTimeout 约束: " + result.getError());
        assertTrue(result.getBody().contains("done"));
    }

    @Test
    public void nonPositiveTimeoutStillRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new HttpExecutor(1, 1, 0, TimeUnit.SECONDS));
    }
}
