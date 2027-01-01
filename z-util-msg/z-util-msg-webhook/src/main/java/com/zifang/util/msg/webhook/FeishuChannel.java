package com.zifang.util.msg.webhook;

import com.zifang.util.msg.Msg;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 飞书群机器人通道：自定义机器人加签安全设置
 * （HmacSHA256(key=secret, data=timestamp + "\n" + secret) → Base64，进 body）。
 * <p>
 * Msg.param 支持 {@code title}。
 */
public class FeishuChannel extends WebhookChannel {

    private final String webhookUrl;
    private final String secret;

    public FeishuChannel(String webhookUrl, String secret) {
        this.webhookUrl = webhookUrl;
        this.secret = secret;
    }

    @Override
    public String name() {
        return "feishu";
    }

    @Override
    protected String endpoint(Msg message) {
        return webhookUrl;
    }

    @Override
    protected Map<String, Object> body(Msg message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("msg_type", "text");
        if (secret != null && !secret.isEmpty()) {
            long timestamp = System.currentTimeMillis();
            payload.put("timestamp", String.valueOf(timestamp));
            payload.put("sign", sign(timestamp));
        }
        Map<String, Object> content = new LinkedHashMap<>();
        String text = message.getContent();
        if (message.getSubject() != null) {
            text = message.getSubject() + "\n" + text;
        }
        content.put("text", text);
        payload.put("content", content);
        return payload;
    }

    /** 飞书加签：HmacSHA256(key=secret, data=timestamp + "\n" + secret) → Base64（不 urlencode） */
    private String sign(long timestamp) {
        try {
            String data = timestamp + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("飞书签名失败", e);
        }
    }
    @Override
    protected String businessError(String responseBody) {
        return nonZeroBusinessCode(responseBody, "code", "StatusCode");
    }

}
