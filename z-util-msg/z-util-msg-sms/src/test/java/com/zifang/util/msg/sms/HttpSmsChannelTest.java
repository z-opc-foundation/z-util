package com.zifang.util.msg.sms;

import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgResult;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class HttpSmsChannelTest {

    private static MockWebServer server;

    @BeforeAll
    public static void start() throws Exception {
        server = new MockWebServer();
        server.start();
    }

    @AfterAll
    public static void stop() throws Exception {
        server.shutdown();
    }

    @Test
    public void postsMobileAndTemplate() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"code\":0}"));
        HttpSmsChannel channel = HttpSmsChannel.url(server.url("/sms").toString())
                .templateCode("SMS_123")
                .header("Authorization", "Bearer token")
                .build();
        MsgResult result = channel.send(Msg.create().to("13800000000").param("code", "8848"));
        assertTrue(result.isSuccess(), result.toString());
        okhttp3.mockwebserver.RecordedRequest request = server.takeRequest();
        String recorded = request.getBody().readUtf8();
        assertTrue(recorded.contains("\"mobile\":\"13800000000\""), recorded);
        assertTrue(recorded.contains("\"templateCode\":\"SMS_123\""), recorded);
        assertTrue(recorded.contains("8848"), recorded);
        assertTrue("Bearer token".equals(request.getHeader("Authorization")), String.valueOf(request.getHeader("Authorization")));
    }

    @Test
    public void multipleReceiversRejected() {
        HttpSmsChannel channel = HttpSmsChannel.url(server.url("/sms").toString()).build();
        MsgResult result = channel.send(Msg.create().to("a", "b").content("x"));
        assertTrue(!result.isSuccess());
        assertTrue(result.getError().contains("仅支持一个手机号"));
    }

    @Test
    public void plainContentWhenNoParams() throws Exception {
        server.enqueue(new MockResponse().setBody("ok"));
        HttpSmsChannel channel = HttpSmsChannel.url(server.url("/sms").toString()).build();
        channel.send(Msg.create().to("13800000000").content("验证码 8848"));
        String body = server.takeRequest().getBody().readUtf8();
        assertTrue(body.contains("\"params\":\"验证码 8848\""), body);
    }
}
