package com.zifang.util.msg;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 跨通道外联消息模型：邮件/短信/IM webhook 共用的最小字段集 + 通道扩展参数。
 */
public class Msg {

    private String subject;
    private String content;
    private boolean html = false;
    private final List<String> receivers = new ArrayList<>();
    private final Map<String, Object> params = new LinkedHashMap<>();

    public static Msg create() {
        return new Msg();
    }

    public Msg subject(String subject) {
        this.subject = subject;
        return this;
    }

    public Msg content(String content) {
        this.content = content;
        return this;
    }

    public Msg html(String htmlContent) {
        this.content = htmlContent;
        this.html = true;
        return this;
    }

    public Msg to(String... receivers) {
        for (String r : receivers) {
            this.receivers.add(r);
        }
        return this;
    }

    public Msg to(List<String> receivers) {
        this.receivers.addAll(receivers);
        return this;
    }

    public Msg param(String key, Object value) {
        this.params.put(key, value);
        return this;
    }

    public String getSubject() {
        return subject;
    }

    public String getContent() {
        return content;
    }

    public boolean isHtml() {
        return html;
    }

    public List<String> getReceivers() {
        return receivers;
    }

    public Map<String, Object> getParams() {
        return params;
    }
}
