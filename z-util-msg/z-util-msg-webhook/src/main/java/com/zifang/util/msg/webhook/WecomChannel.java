package com.zifang.util.msg.webhook;

import com.zifang.util.msg.Msg;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 企业微信群机器人通道：?key=xxx 鉴权，text / markdown 两种 msgtype。
 */
public class WecomChannel extends WebhookChannel {

    private final String webhookUrl;

    public WecomChannel(String webhookUrl) {
        this.webhookUrl = webhookUrl;
    }

    @Override
    public String name() {
        return "wecom";
    }

    @Override
    protected String endpoint(Msg message) {
        return webhookUrl;
    }

    @Override
    protected Map<String, Object> body(Msg message) {
        String msgtype = String.valueOf(message.getParams().getOrDefault("msgtype", "text"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("msgtype", msgtype);
        if ("markdown".equals(msgtype)) {
            Map<String, Object> markdown = new LinkedHashMap<>();
            markdown.put("content", message.getContent());
            payload.put("markdown", markdown);
        } else {
            Map<String, Object> text = new LinkedHashMap<>();
            StringBuilder content = new StringBuilder(message.getContent());
            Object mentioned = message.getParams().get("mentioned");
            if (mentioned != null) {
                content.append(' ').append(mentioned);
            }
            text.put("content", content.toString());
            payload.put("text", text);
        }
        return payload;
    }
    @Override
    protected String businessError(String responseBody) {
        return nonZeroBusinessCode(responseBody, "errcode");
    }

}
