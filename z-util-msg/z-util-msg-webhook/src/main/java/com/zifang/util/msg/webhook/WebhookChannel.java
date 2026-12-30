package com.zifang.util.msg.webhook;

import com.zifang.util.json.JsonUtil;
import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgChannel;
import com.zifang.util.msg.MsgException;
import com.zifang.util.msg.MsgResult;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * IM 机器人通道基类：POST JSON 到机器人 webhook 地址。
 * <p>
 * 子类只需产出「最终 URL（含签名参数）」与「请求体 Map」；HTTP、超时、
 * 结果归一由本类统一处理。receiver 在机器人通道通常无意义，群由 webhook
 * 地址决定；如需 @ 某人，经 {@link Msg#param} 传通道专有键。
 */
public abstract class WebhookChannel implements MsgChannel {

    /** 共享 HttpClient：连接超时 5s；请求级总超时 10s（send 时设置） */
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    protected WebhookChannel() {
    }

    /** 组装最终请求地址（含 timestamp/sign 等签名参数，按各平台口径） */
    protected abstract String endpoint(Msg message);

    /** 组装请求体（各平台 JSON 口径），返回的 Map 会经自研 JSON 序列化 */
    protected abstract Map<String, Object> body(Msg message);

    @Override
    public MsgResult send(Msg message) {
        if (message.getContent() == null || message.getContent().isEmpty()) {
            throw new MsgException(name() + " 通道消息正文不能为空");
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>(body(message));
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint(message)))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JsonUtil.toJson(payload)))
                    .build();
            HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return MsgResult.fail(name(), "HTTP " + response.statusCode() + ": " + response.body());
            }
            return MsgResult.ok(name());
        } catch (MsgException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return MsgResult.fail(name(), "发送被中断");
        } catch (IOException e) {
            return MsgResult.fail(name(), e.getMessage());
        } catch (RuntimeException e) {
            return MsgResult.fail(name(), e.getMessage());
        }
    }
}
