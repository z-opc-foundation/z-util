package com.zifang.util.msg.webhook;

import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.model.JsonObject;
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

    /**
     * 业务码判定：HTTP 2xx 后部分平台（钉钉/飞书/企微）仍会在响应体中返回非 0 业务码。
     * 返回 null 表示业务成功，否则返回失败原因。
     */
    protected String businessError(String responseBody) {
        return null;
    }

    /**
     * 从响应 JSON 中检查指定业务码字段，非 0 即失败。无法解析为 JSON 对象时视为无业务码。
     *
     * @param responseBody 响应体
     * @param codeKeys     业务码字段名（按顺序检查）
     * @return 失败描述；业务成功返回 null
     */
    protected static String nonZeroBusinessCode(String responseBody, String... codeKeys) {
        JsonObject obj = JsonUtil.parseObjectQuietly(responseBody);
        if (obj == null) {
            return null;
        }
        for (String key : codeKeys) {
            if (!obj.containsKey(key)) {
                continue;
            }
            Object raw = obj.get(key);
            if (raw == null || isZeroCode(raw)) {
                continue;
            }
            Object msg = obj.get("errmsg");
            if (msg == null) {
                msg = obj.get("msg");
            }
            if (msg == null) {
                msg = obj.get("StatusMessage");
            }
            return key + "=" + raw + (msg == null ? "" : ", " + msg);
        }
        return null;
    }

    private static boolean isZeroCode(Object raw) {
        if (raw instanceof Number) {
            return ((Number) raw).doubleValue() == 0.0d;
        }
        String text = String.valueOf(raw).trim();
        if (text.isEmpty()) {
            return false;
        }
        try {
            return new java.math.BigDecimal(text).compareTo(java.math.BigDecimal.ZERO) == 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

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
            String businessError = businessError(response.body());
            if (businessError != null) {
                return MsgResult.fail(name(), businessError);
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
