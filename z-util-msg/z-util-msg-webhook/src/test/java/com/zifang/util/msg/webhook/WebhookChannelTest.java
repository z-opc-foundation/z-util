package com.zifang.util.msg.webhook;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgException;
import com.zifang.util.msg.MsgRegistry;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class WebhookChannelTest {

    private static HttpServer server;
    private static final BlockingQueue<Recorded> REQUESTS = new LinkedBlockingQueue<>();

    /** 录制的请求（路径 + body） */
    private record Recorded(String path, String body) {
    }

    @BeforeAll
    public static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/hookfail", exchange -> {
            exchange.sendResponseHeaders(502, 11);
            exchange.getResponseBody().write("bad gateway".getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });
        server.createContext("/bizfail", exchange -> {
            byte[] resp = "{\"errcode\":310000,\"errmsg\":\"sign not match\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.createContext("/feishufail", exchange -> {
            byte[] resp = "{\"code\":19001,\"msg\":\"bad request\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.createContext("/", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            REQUESTS.add(new Recorded(exchange.getRequestURI().toString(),
                    new String(body, StandardCharsets.UTF_8)));
            byte[] resp = "{\"errcode\":0}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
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
        return "http://localhost:" + server.getAddress().getPort() + "/hook";
    }

    private String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    private Recorded take() throws InterruptedException {
        Recorded r = REQUESTS.poll(5, TimeUnit.SECONDS);
        if (r == null) {
            throw new AssertionError("5s 内未收到请求");
        }
        return r;
    }

    @Test
    public void genericWebhookPostsJsonBody() throws Exception {
        GenericWebhookChannel channel = new GenericWebhookChannel(url());
        MsgResult result = channel.send(Msg.create().subject("发布完成")
                .to("oncall@z.example").content("z-util-msg 上线"));
        assertTrue(result.isSuccess(), result.toString());
        Recorded recorded = take();
        assertTrue(recorded.body().contains("\"content\":\"z-util-msg 上线\""), recorded.body());
        assertTrue(recorded.body().contains("\"receivers\":[\"oncall@z.example\"]"), recorded.body());
    }

    @Test
    public void emptyContentRejected() {
        MsgException e = assertThrows(MsgException.class,
                () -> new GenericWebhookChannel(url()).send(Msg.create()));
        assertTrue(e.getMessage().contains("正文不能为空"));
    }

    @Test
    public void httpFailureBecomesFailResult() throws Exception {
        MsgResult result = new GenericWebhookChannel(url() + "fail")
                .send(Msg.create().content("x"));
        assertTrue(!result.isSuccess());
        assertTrue(result.getError().contains("502"), result.getError());
    }

    @Test
    public void dingTalkSignAppendsTimestampAndSign() throws Exception {
        DingTalkChannel channel = new DingTalkChannel(url() + "?access_token=token", "SECsecret");
        channel.send(Msg.create().content("钉钉通知"));
        Recorded recorded = take();
        assertTrue(recorded.path().contains("timestamp="), recorded.path());
        assertTrue(recorded.path().contains("sign="), recorded.path());
    }

    @Test
    public void dingTalkBodyUsesTextByDefault() throws Exception {
        new DingTalkChannel(url(), null).send(Msg.create().content("hello"));
        Recorded recorded = take();
        assertTrue(recorded.body().contains("\"msgtype\":\"text\""), recorded.body());
        assertTrue(recorded.body().contains("hello"), recorded.body());
    }

    @Test
    public void feishuBodyCarriesSignFields() throws Exception {
        new FeishuChannel(url(), "SECsecret").send(Msg.create().subject("飞书").content("body"));
        Recorded recorded = take();
        assertTrue(recorded.body().contains("\"msg_type\":\"text\""), recorded.body());
        assertTrue(recorded.body().contains("\"timestamp\":\""), recorded.body());
        assertTrue(recorded.body().contains("\"sign\":\""), recorded.body());
    }

    @Test
    public void wecomMarkdownAndText() throws Exception {
        new WecomChannel(url()).send(Msg.create().html("<b>md</b>"));
        Recorded recorded = take();
        assertTrue(recorded.body().contains("msgtype"), recorded.body());
    }

    @Test
    public void registryIntegration() throws Exception {
        MsgRegistry.register(new GenericWebhookChannel(url()));
        MsgResult result = MsgRegistry.send("webhook", Msg.create().content("registry path"));
        assertTrue(result.isSuccess());
        Recorded recorded = take();
        assertTrue(recorded.body().contains("registry path"), recorded.body());
    }
    @Test
    public void dingTalkBusinessErrorCodeBecomesFail() {
        MsgResult result = new DingTalkChannel(baseUrl() + "/bizfail", null)
                .send(Msg.create().content("hello"));
        assertTrue(!result.isSuccess(), result.toString());
        assertTrue(result.getError().contains("errcode=310000"), result.getError());
        assertTrue(result.getError().contains("sign not match"), result.getError());
    }

    @Test
    public void wecomBusinessErrorCodeBecomesFail() {
        MsgResult result = new WecomChannel(baseUrl() + "/bizfail")
                .send(Msg.create().content("hello"));
        assertTrue(!result.isSuccess(), result.toString());
        assertTrue(result.getError().contains("errcode=310000"), result.getError());
    }

    @Test
    public void feishuBusinessErrorCodeBecomesFail() {
        MsgResult result = new FeishuChannel(baseUrl() + "/feishufail", null)
                .send(Msg.create().content("hello"));
        assertTrue(!result.isSuccess(), result.toString());
        assertTrue(result.getError().contains("code=19001"), result.getError());
    }

    @Test
    public void dingTalkSignUsesQuestionMarkWhenUrlHasNoQuery() throws Exception {
        DingTalkChannel channel = new DingTalkChannel(url(), "SECsecret");
        MsgResult result = channel.send(Msg.create().content("钉钉通知"));
        assertTrue(result.isSuccess(), result.toString());
        Recorded recorded = take();
        assertTrue(recorded.path().contains("/hook?timestamp="), recorded.path());
        assertTrue(recorded.path().contains("&sign="), recorded.path());
    }

}
