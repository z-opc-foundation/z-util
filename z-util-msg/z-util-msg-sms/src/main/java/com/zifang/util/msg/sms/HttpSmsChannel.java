package com.zifang.util.msg.sms;

import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgChannel;
import com.zifang.util.msg.MsgResult;
import com.zifang.util.json.JsonUtil;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 通用短信网关通道：POST JSON 到自建/聚合短信网关。
 * <p>
 * 口径（可经构造器定制模板）：
 * <pre>{@code { "mobile": "<receiver>", "templateCode": "...", "params": {<Msg.params>} }}</pre>
 * 鉴权头经 {@link Builder#header} 注入（如 {@code Authorization: Bearer xxx}）。
 * 阿里云/腾讯云等带签名的厂商 API 实现自有 SPI 扩展即可，不走本类。
 */
public class HttpSmsChannel implements MsgChannel {

    /** 共享 HttpClient：连接超时 5s；请求级总超时 10s（send 时设置） */
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final String gatewayUrl;
    private final String templateCode;
    private final Map<String, String> headers;

    private HttpSmsChannel(Builder builder) {
        this.gatewayUrl = builder.gatewayUrl;
        this.templateCode = builder.templateCode;
        this.headers = builder.headers;
    }

    public static Builder url(String gatewayUrl) {
        return new Builder(gatewayUrl);
    }

    @Override
    public String name() {
        return "sms-http";
    }

    @Override
    public MsgResult send(Msg message) {
        if (message.getReceivers().size() != 1) {
            return MsgResult.fail(name(), "短信通道每次仅支持一个手机号，实际 " + message.getReceivers().size());
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("mobile", message.getReceivers().get(0));
            if (templateCode != null) {
                payload.put("templateCode", templateCode);
            }
            payload.put("params", message.getParams().isEmpty() ? message.getContent() : message.getParams());

            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(gatewayUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JsonUtil.toJson(payload)));
            headers.forEach(request::header);
            HttpResponse<String> response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return MsgResult.fail(name(), "HTTP " + response.statusCode() + ": " + response.body());
            }
            return MsgResult.ok(name());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return MsgResult.fail(name(), "发送被中断");
        } catch (IOException e) {
            return MsgResult.fail(name(), e.getMessage());
        } catch (RuntimeException e) {
            return MsgResult.fail(name(), e.getMessage());
        }
    }

    public static final class Builder {
        private final String gatewayUrl;
        private String templateCode;
        private final Map<String, String> headers = new LinkedHashMap<>();

        private Builder(String gatewayUrl) {
            if (gatewayUrl == null || gatewayUrl.isEmpty()) {
                throw new IllegalArgumentException("网关地址不能为空");
            }
            this.gatewayUrl = gatewayUrl;
        }

        public Builder templateCode(String templateCode) {
            this.templateCode = templateCode;
            return this;
        }

        public Builder header(String name, String value) {
            this.headers.put(name, value);
            return this;
        }

        public HttpSmsChannel build() {
            return new HttpSmsChannel(this);
        }
    }
}
