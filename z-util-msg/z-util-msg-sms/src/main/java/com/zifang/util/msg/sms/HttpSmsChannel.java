package com.zifang.util.msg.sms;

import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgChannel;
import com.zifang.util.msg.MsgResult;
import com.zifang.util.json.JsonUtil;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 通用短信网关通道：POST JSON 到自建/聚合短信网关。
 * <p>
 * 口径（可经构造器定制模板）：
 * <pre>{@code { "mobile": "<receiver>", "templateCode": "...", "params": {<Msg.params>} }}</pre>
 * 鉴权头经 {@link Builder#header} 注入（如 {@code Authorization: Bearer xxx}）。
 * 阿里云/腾讯云等带签名的厂商 API 实现自有 SPI 扩展即可，不走本类。
 */
public class HttpSmsChannel implements MsgChannel {

    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");

    private final String gatewayUrl;
    private final String templateCode;
    private final Map<String, String> headers;
    private final OkHttpClient client;

    private HttpSmsChannel(Builder builder) {
        this.gatewayUrl = builder.gatewayUrl;
        this.templateCode = builder.templateCode;
        this.headers = builder.headers;
        this.client = new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build();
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

            Request.Builder request = new Request.Builder()
                    .url(gatewayUrl)
                    .post(RequestBody.create(JsonUtil.toJson(payload), JSON_TYPE));
            headers.forEach(request::header);
            try (Response response = client.newCall(request.build()).execute()) {
                if (!response.isSuccessful()) {
                    return MsgResult.fail(name(), "HTTP " + response.code() + ": " + response.body().string());
                }
                return MsgResult.ok(name());
            }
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
