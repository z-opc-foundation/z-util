package com.zifang.util.msg.mail;

import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgChannel;
import com.zifang.util.msg.MsgResult;

/**
 * 邮件通道：把跨通道 {@link Msg} 适配到 SMTP 发送。
 * receivers 即收件人（To），抄送/密送等邮件专有字段经 {@link Msg#param} 传入
 * （键 {@code cc} / {@code bcc}，值为字符串或字符串列表）。
 */
public class MailChannel implements MsgChannel {

    private final MailConfig config;

    public MailChannel(MailConfig config) {
        this.config = config;
    }

    @Override
    public String name() {
        return "mail";
    }

    @Override
    public MsgResult send(Msg message) {
        if (message.getReceivers().isEmpty()) {
            throw new com.zifang.util.msg.MsgException("邮件通道缺少接收者");
        }
        try {
            Mail mail = Mail.create()
                    .subject(message.getSubject())
                    .to(message.getReceivers());
            Object cc = message.getParams().get("cc");
            if (cc instanceof String) {
                mail.cc((String) cc);
            } else if (cc instanceof java.util.List) {
                mail.cc((java.util.List<String>) cc);
            }
            Object bcc = message.getParams().get("bcc");
            if (bcc instanceof String) {
                mail.bcc((String) bcc);
            } else if (bcc instanceof java.util.List) {
                mail.bcc((java.util.List<String>) bcc);
            }
            if (message.isHtml()) {
                mail.html(message.getContent());
            } else {
                mail.content(message.getContent());
            }
            SendMailUtil.send(config, mail);
            return MsgResult.ok(name());
        } catch (com.zifang.util.msg.MsgException e) {
            throw e;
        } catch (Exception e) {
            return MsgResult.fail(name(), e.getMessage());
        }
    }
}
