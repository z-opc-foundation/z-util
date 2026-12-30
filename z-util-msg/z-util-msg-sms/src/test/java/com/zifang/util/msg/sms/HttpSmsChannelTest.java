package com.zifang.util.msg.sms;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class HttpSmsChannelTest {

    private static HttpServer server;
    private static final BlockingQueue<Recorded> REQUESTS = new LinkedBlockingQueue<>();

    private record Recorded(String auth, String body) {
    }

    @BeforeAll
    public static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/sms", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            REQUESTS.add(new Recorded(exchange.getRequestHeaders().getFirst("Authorization"),
                    new String(body, StandardCharsets.UTF_8)));
            byte[] resp = "{\"code\":0}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
    }

    @AfterAll
    public static void stop() {
        server.stop(0);
    }

    private String url() {
        return "http://localhost:" + server.getAddress().getPort() + "/sms";
    }

    private Recorded take() throws InterruptedException {
        Recorded r = REQUESTS.poll(5, TimeUnit.SECONDS);
        if (r == null) {
            throw new AssertionError("5s 内未收到请求");
        }
        return r;
    }

    @Test
    public void postsMobileAndTemplate() throws Exception {
        HttpSmsChannel channel = HttpSmsChannel.url(url())
                .templateCode("SMS_123")
                .header("Authorization", "Bearer token")
                .build();
        MsgResult result = channel.send(Msg.create().to("13800000000").param("code", "8848"));
        assertTrue(result.isSuccess(), result.toString());
        Recorded recorded = take();
        assertTrue(recorded.body().contains("\"mobile\":\"13800000000\""), recorded.body());
        assertTrue(recorded.body().contains("\"templateCode\":\"SMS_123\""), recorded.body());
        assertTrue(recorded.body().contains("8848"), recorded.body());
        assertTrue("Bearer token".equals(recorded.auth()), String.valueOf(recorded.auth()));
    }

    @Test
    public void multipleReceiversRejected() {
        HttpSmsChannel channel = HttpSmsChannel.url(url()).build();
        MsgResult result = channel.send(Msg.create().to("a", "b").content("x"));
        assertTrue(!result.isSuccess());
        assertTrue(result.getError().contains("仅支持一个手机号"));
    }

    @Test
    public void plainContentWhenNoParams() throws Exception {
        HttpSmsChannel channel = HttpSmsChannel.url(url()).build();
        channel.send(Msg.create().to("13800000000").content("验证码 8848"));
        Recorded recorded = take();
        assertTrue(recorded.body().contains("\"params\":\"验证码 8848\""), recorded.body());
    }
}
