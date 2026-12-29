package com.zifang.util.msg.webhook;

import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgException;
import com.zifang.util.msg.MsgRegistry;
import com.zifang.util.msg.MsgResult;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class WebhookChannelTest {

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

    private String url() {
        return server.url("/hook").toString();
    }

    @Test
    public void genericWebhookPostsJsonBody() throws Exception {
        server.enqueue(new MockResponse().setBody("ok"));
        GenericWebhookChannel channel = new GenericWebhookChannel(url());
        MsgResult result = channel.send(Msg.create().subject("发布完成")
                .to("oncall@z.example").content("z-util-msg 上线"));
        assertTrue(result.isSuccess(), result.toString());
        String recorded = server.takeRequest().getBody().readUtf8();
        assertTrue(recorded.contains("\"content\":\"z-util-msg 上线\""), recorded);
        assertTrue(recorded.contains("\"receivers\":[\"oncall@z.example\"]"), recorded);
    }

    @Test
    public void emptyContentRejected() {
        MsgException e = assertThrows(MsgException.class,
                () -> new GenericWebhookChannel(url()).send(Msg.create()));
        assertTrue(e.getMessage().contains("正文不能为空"));
    }

    @Test
    public void httpFailureBecomesFailResult() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(502).setBody("bad gateway"));
        MsgResult result = new GenericWebhookChannel(url())
                .send(Msg.create().content("x"));
        assertTrue(!result.isSuccess());
        assertTrue(result.getError().contains("502"));
        server.takeRequest(); // 消费请求，避免串到下个测试
    }

    @Test
    public void dingTalkSignAppendsTimestampAndSign() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"errcode\":0}"));
        DingTalkChannel channel = new DingTalkChannel(url() + "?access_token=token", "SECsecret");
        channel.send(Msg.create().content("钉钉通知"));
        String path = server.takeRequest().getPath();
        assertTrue(path.contains("timestamp="), path);
        assertTrue(path.contains("sign="), path);
    }

    @Test
    public void dingTalkBodyUsesTextByDefault() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"errcode\":0}"));
        new DingTalkChannel(url(), null).send(Msg.create().content("hello"));
        String body = server.takeRequest().getBody().readUtf8();
        assertTrue(body.contains("\"msgtype\":\"text\""), body);
        assertTrue(body.contains("hello"), body);
    }

    @Test
    public void feishuBodyCarriesSignFields() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"code\":0}"));
        new FeishuChannel(url(), "SECsecret").send(Msg.create().subject("飞书").content("body"));
        String body = server.takeRequest().getBody().readUtf8();
        assertTrue(body.contains("\"msg_type\":\"text\""), body);
        assertTrue(body.contains("\"timestamp\":\""), body);
        assertTrue(body.contains("\"sign\":\""), body);
    }

    @Test
    public void wecomMarkdownAndText() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"errcode\":0}"));
        new WecomChannel(url()).send(Msg.create().html("<b>md</b>"));
        String body = server.takeRequest().getBody().readUtf8();
        assertTrue(body.contains("msgtype"), body);
    }

    @Test
    public void registryIntegration() throws Exception {
        MsgRegistry.register(new GenericWebhookChannel(url()));
        server.enqueue(new MockResponse().setBody("ok"));
        MsgResult result = MsgRegistry.send("webhook", Msg.create().content("registry path"));
        assertTrue(result.isSuccess());
        server.takeRequest(); // 消费请求，避免串到下个测试
    }
}
