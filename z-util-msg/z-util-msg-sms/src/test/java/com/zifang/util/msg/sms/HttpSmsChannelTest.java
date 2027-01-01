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
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HttpSmsChannelTest {

    private static HttpServer server;
    private static final BlockingQueue<Recorded> REQUESTS = new LinkedBlockingQueue<>();
    private static final AtomicInteger FLAKY_COUNTER = new AtomicInteger();
    private static final AtomicInteger BAD_REQUEST_COUNTER = new AtomicInteger();
    private static final AtomicInteger RETRY_AFTER_COUNTER = new AtomicInteger();

    private record Recorded(String auth, String body) {
    }

    @BeforeAll
    public static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/sms", exchange -> recordAndRespond(exchange, 200, "{\"code\":0}"));
        server.createContext("/flaky", exchange -> {
            record(exchange);
            int n = FLAKY_COUNTER.incrementAndGet();
            if (n == 1) {
                respond(exchange, 500, "{\"code\":500}");
            } else {
                respond(exchange, 200, "{\"code\":0}");
            }
        });
        server.createContext("/fail", exchange -> recordAndRespond(exchange, 503, "gateway down"));
        server.createContext("/selective", exchange -> {
            String body = record(exchange);
            int status = body.contains("\"mobile\":\"bad\"") ? 500 : 200;
            respond(exchange, status, status == 200 ? "{\"code\":0}" : "bad mobile");
        });
        server.createContext("/retryafter", exchange -> {
            record(exchange);
            int n = RETRY_AFTER_COUNTER.incrementAndGet();
            if (n == 1) {
                exchange.getResponseHeaders().add("Retry-After", "0");
                respond(exchange, 429, "too many requests");
            } else {
                respond(exchange, 200, "{\"code\":0}");
            }
        });
        server.createContext("/badrequest", exchange -> {
            record(exchange);
            BAD_REQUEST_COUNTER.incrementAndGet();
            respond(exchange, 400, "invalid request");
        });
        server.start();
    }

    private static String record(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readAllBytes();
        String bodyStr = new String(body, StandardCharsets.UTF_8);
        REQUESTS.add(new Recorded(exchange.getRequestHeaders().getFirst("Authorization"), bodyStr));
        return bodyStr;
    }

    private static void recordAndRespond(HttpExchange exchange, int status, String respBody) throws IOException {
        record(exchange);
        respond(exchange, status, respBody);
    }

    private static void respond(HttpExchange exchange, int status, String respBody) throws IOException {
        byte[] resp = respBody.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, resp.length);
        exchange.getResponseBody().write(resp);
        exchange.close();
    }

    @AfterAll
    public static void stop() {
        server.stop(0);
    }

    private String url(String path) {
        return "http://localhost:" + server.getAddress().getPort() + path;
    }

    private String url() {
        return url("/sms");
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
    public void sendsEachMobileFromListAndCommaSeparated() throws Exception {
        HttpSmsChannel channel = HttpSmsChannel.url(url()).maxRetries(0).build();
        MsgResult result = channel.send(Msg.create()
                .to("13800000001", "13800000002, 13800000003，13800000001")
                .param("code", "8848"));
        assertTrue(result.isSuccess(), result.toString());

        String first = take().body();
        String second = take().body();
        String third = take().body();
        assertTrue(first.contains("\"mobile\":\"13800000001\""), first);
        assertTrue(second.contains("\"mobile\":\"13800000002\""), second);
        assertTrue(third.contains("\"mobile\":\"13800000003\""), third);
        assertTrue(first.contains("8848"), first);
        // 去重后仅 3 次请求
        assertNull(REQUESTS.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void retriesTransientHttpFailureUntilSuccess() throws Exception {
        FLAKY_COUNTER.set(0);
        HttpSmsChannel channel = HttpSmsChannel.url(url("/flaky"))
                .maxRetries(2)
                .retryBackoff(Duration.ZERO)
                .build();

        MsgResult result = channel.send(Msg.create().to("13800000000").content("验证码 8848"));

        assertTrue(result.isSuccess(), result.toString());
        assertEquals(2, FLAKY_COUNTER.get());
        take();
        take();
        assertNull(REQUESTS.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void exhaustsRetriesAndAggregatesFailuresForAllMobiles() throws Exception {
        HttpSmsChannel channel = HttpSmsChannel.url(url("/fail"))
                .maxRetries(1)
                .retryBackoff(Duration.ZERO)
                .build();

        MsgResult result = channel.send(Msg.create().to("13800000001", "13800000002").content("x"));

        assertFalse(result.isSuccess());
        assertTrue(result.getError().contains("2/2 发送失败"), result.getError());
        assertTrue(result.getError().contains("13800000001"), result.getError());
        assertTrue(result.getError().contains("13800000002"), result.getError());
        assertTrue(result.getError().contains("HTTP 503"), result.getError());
        // 每个手机号 1 次初始 + 1 次重试 = 4 次请求
        Recorded r1 = take();
        Recorded r2 = take();
        Recorded r3 = take();
        Recorded r4 = take();
        assertTrue(r1.body().contains("13800000001"));
        assertTrue(r2.body().contains("13800000001"));
        assertTrue(r3.body().contains("13800000002"));
        assertTrue(r4.body().contains("13800000002"));
        assertNull(REQUESTS.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void partialFailureStillSendsOthersAndAggregatesOnlyFailedMobile() throws Exception {
        HttpSmsChannel channel = HttpSmsChannel.url(url("/selective")).maxRetries(0).build();

        MsgResult result = channel.send(Msg.create().to("good1", "bad", "good2").content("x"));

        assertFalse(result.isSuccess());
        assertTrue(result.getError().contains("1/3 发送失败"), result.getError());
        assertTrue(result.getError().contains("bad"), result.getError());
        assertTrue(result.getError().contains("HTTP 500"), result.getError());
        assertFalse(result.getError().contains("good1"), result.getError());
        assertFalse(result.getError().contains("good2"), result.getError());
        take();
        take();
        take();
    }

    @Test
    public void nonRetryableClientErrorIsNotRetried() throws Exception {
        BAD_REQUEST_COUNTER.set(0);
        HttpSmsChannel channel = HttpSmsChannel.url(url("/badrequest"))
                .maxRetries(3)
                .retryBackoff(Duration.ZERO)
                .build();

        MsgResult result = channel.send(Msg.create().to("13800000000").content("x"));

        assertFalse(result.isSuccess());
        assertTrue(result.getError().contains("HTTP 400"), result.getError());
        assertEquals(1, BAD_REQUEST_COUNTER.get());
        take();
        assertNull(REQUESTS.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void emptyReceiversRejectedWithoutRequest() throws Exception {
        HttpSmsChannel channel = HttpSmsChannel.url(url()).maxRetries(0).build();
        MsgResult result = channel.send(Msg.create().content("x"));
        assertFalse(result.isSuccess());
        assertTrue(result.getError().contains("至少需要一个手机号"), result.getError());
        assertNull(REQUESTS.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void plainContentWhenNoParams() throws Exception {
        HttpSmsChannel channel = HttpSmsChannel.url(url()).maxRetries(0).build();
        channel.send(Msg.create().to("13800000000").content("验证码 8848"));
        Recorded recorded = take();
        assertTrue(recorded.body().contains("\"params\":\"验证码 8848\""), recorded.body());
    }

    @Test
    public void builderValidatesRetrySettings() {
        assertThrows(IllegalArgumentException.class, () -> HttpSmsChannel.url(url()).maxRetries(-1));
        assertThrows(IllegalArgumentException.class, () -> HttpSmsChannel.url(url()).retryBackoff(null));
        assertThrows(IllegalArgumentException.class,
                () -> HttpSmsChannel.url(url()).retryBackoff(Duration.ofMillis(-1)));
    }
    @Test
    public void honors429RetryAfterHeader() throws Exception {
        RETRY_AFTER_COUNTER.set(0);
        HttpSmsChannel channel = HttpSmsChannel.url(url("/retryafter"))
                .maxRetries(1)
                .retryBackoff(Duration.ofSeconds(5))
                .build();
        long start = System.currentTimeMillis();
        MsgResult result = channel.send(Msg.create().to("13800000000").content("x"));
        long elapsed = System.currentTimeMillis() - start;
        assertTrue(result.isSuccess(), result.toString());
        assertEquals(2, RETRY_AFTER_COUNTER.get());
        assertTrue(elapsed < 2000, "Retry-After: 0 应立即重试而不是等 5s，elapsed=" + elapsed);
        take();
        take();
    }

    @Test
    public void parseRetryAfterSupportsSecondsDateAndCaps() {
        assertEquals(Duration.ofSeconds(0), HttpSmsChannel.parseRetryAfter("0"));
        assertEquals(Duration.ofSeconds(3), HttpSmsChannel.parseRetryAfter(" 3 "));
        assertEquals(Duration.ofSeconds(60), HttpSmsChannel.parseRetryAfter("3600"));
        assertEquals(Duration.ofSeconds(60), HttpSmsChannel.parseRetryAfter("999999"));
        assertNull(HttpSmsChannel.parseRetryAfter(null));
        assertNull(HttpSmsChannel.parseRetryAfter(""));
        assertNull(HttpSmsChannel.parseRetryAfter("-1"));
        assertNull(HttpSmsChannel.parseRetryAfter("not-a-date"));
        String future = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(
                java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).plusSeconds(2));
        Duration parsed = HttpSmsChannel.parseRetryAfter(future);
        assertNotNull(parsed);
        assertTrue(parsed.getSeconds() >= 0 && parsed.getSeconds() <= 60);
    }

}
