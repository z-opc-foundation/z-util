package com.zifang.util.msg.webhook;

import com.zifang.util.msg.Msg;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 通用 webhook 通道：任意 URL 的 POST JSON（自建网关、n8n、Zapier、
 * z-ops 回调等）。body 口径：{@code {content, subject, receivers}}，
 * 通道扩展字段经 {@link Msg#param} 原样并入顶层。
 */
public class GenericWebhookChannel extends WebhookChannel {

    private final String webhookUrl;

    public GenericWebhookChannel(String webhookUrl) {
        this.webhookUrl = webhookUrl;
    }

    @Override
    public String name() {
        return "webhook";
    }

    @Override
    protected String endpoint(Msg message) {
        return webhookUrl;
    }

    @Override
    protected Map<String, Object> body(Msg message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("content", message.getContent());
        if (message.getSubject() != null) {
            payload.put("subject", message.getSubject());
        }
        if (!message.getReceivers().isEmpty()) {
            payload.put("receivers", message.getReceivers());
        }
        for (Map.Entry<String, Object> e : message.getParams().entrySet()) {
            payload.put(e.getKey(), e.getValue());
        }
        return payload;
    }
}
