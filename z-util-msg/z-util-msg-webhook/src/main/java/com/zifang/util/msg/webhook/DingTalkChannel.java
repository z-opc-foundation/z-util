package com.zifang.util.msg.webhook;

import com.zifang.util.msg.Msg;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 钉钉群机器人通道：加签安全设置（timestamp + HMAC-SHA256 sign）。
 * <p>
 * Msg.param 支持 {@code title}（markdown 标题）、{@code msgtype}
 * （text / markdown，默认 text）。@ 人经 params 传钉钉原生键（atMobiles 等）。
 */
public class DingTalkChannel extends WebhookChannel {

    private final String webhookUrl;
    private final String secret;

    public DingTalkChannel(String webhookUrl, String secret) {
        this.webhookUrl = webhookUrl;
        this.secret = secret;
    }

    @Override
    public String name() {
        return "dingtalk";
    }

    @Override
    protected String endpoint(Msg message) {
        if (secret == null || secret.isEmpty()) {
            return webhookUrl;
        }
        long timestamp = System.currentTimeMillis();
        String separator = webhookUrl != null && webhookUrl.contains("?") ? "&" : "?";
        return webhookUrl + separator + "timestamp=" + timestamp + "&sign=" + sign(timestamp);
    }

    @Override
    protected Map<String, Object> body(Msg message) {
        String msgtype = String.valueOf(message.getParams().getOrDefault("msgtype", "text"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("msgtype", msgtype);
        if ("markdown".equals(msgtype)) {
            Map<String, Object> markdown = new LinkedHashMap<>();
            markdown.put("title", message.getSubject() == null ? "通知" : message.getSubject());
            markdown.put("text", message.getContent());
            payload.put("markdown", markdown);
        } else {
            Map<String, Object> text = new LinkedHashMap<>();
            text.put("content", message.getContent());
            payload.put("text", text);
        }
        copyParam(payload, message, "atMobiles");
        copyParam(payload, message, "atUserIds");
        return payload;
    }

    private void copyParam(Map<String, Object> payload, Msg message, String key) {
        Object v = message.getParams().get(key);
        if (v != null) {
            Map<String, Object> at = (Map<String, Object>) payload.computeIfAbsent("at", k -> new LinkedHashMap<String, Object>());
            at.put(key, v);
        }
    }

    /** 钉钉加签：HmacSHA256(secret, timestamp + "\n" + secret) → Base64 → URL encode */
    private String sign(long timestamp) {
        try {
            String data = timestamp + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signed = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return URLEncoder.encode(Base64.getEncoder().encodeToString(signed), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("钉钉签名失败", e);
        }
    }
    @Override
    protected String businessError(String responseBody) {
        return nonZeroBusinessCode(responseBody, "errcode");
    }

}
