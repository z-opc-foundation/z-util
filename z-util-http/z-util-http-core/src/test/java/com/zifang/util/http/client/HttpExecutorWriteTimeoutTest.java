package com.zifang.util.http.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * writeTimeout 生效路径：写阶段独立计时（订阅开始到 body 完整交给 HttpClient），
 * 快写慢响应不被误判为写超时；真正写不出去（对端不读）才在 writeTimeout 内中断。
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
    public void writeTimeoutDoesNotCutSlowResponseWhenWriteCompletes() {
        HttpExecutor executor = new HttpExecutor(2000, 3000, 150, TimeUnit.MILLISECONDS);
        long start = System.currentTimeMillis();
        HttpExecutionResult result = executor.executeByMethodUrl("POST", url(),
                null, "{\"k\":\"v\"}");
        long elapsed = System.currentTimeMillis() - start;

        assertTrue(result.isSuccess(), "写阶段很快完成，慢响应(400ms)不应被 writeTimeout 误杀: "
                + result.getError());
        assertTrue(elapsed < 2500, "实际 " + elapsed + "ms");
    }

    @Test
    public void writeTimeoutFiresWhenPeerStopsReadingBody() throws Exception {
        try (ServerSocket blackhole = new ServerSocket(0)) {
            Thread acceptor = new Thread(() -> {
                try (Socket socket = blackhole.accept()) {
                    Thread.sleep(4000);
                } catch (Exception ignored) {
                }
            }, "blackhole-accept");
            acceptor.setDaemon(true);
            acceptor.start();

            String big = "x".repeat(16 * 1024 * 1024);
            HttpExecutor executor = new HttpExecutor(2000, 3000, 150, TimeUnit.MILLISECONDS);
            long start = System.currentTimeMillis();
            HttpExecutionResult result = executor.executeByMethodUrl("POST",
                    "http://127.0.0.1:" + blackhole.getLocalPort() + "/upload", null, big);
            long elapsed = System.currentTimeMillis() - start;

            assertFalse(result.isSuccess(), "对端不读 body 时应在 writeTimeout 内失败");
            assertTrue(elapsed < 2000, "应在写超时附近快速失败，实际 " + elapsed + "ms");
            assertTrue(String.valueOf(result.getError()).toLowerCase().contains("write"),
                    "错误应指向写超时: " + result.getError());
        }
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
