package com.zifang.util.msg.mail;

import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MailChannelTest {

    @Test
    public void channelName() {
        assertEquals("mail", new MailChannel(MailConfig.of163("u@163.com", "p")).name());
    }

    @Test
    public void missingReceiverThrows() {
        MailChannel channel = new MailChannel(MailConfig.of163("u@163.com", "p"));
        MsgException e = assertThrows(MsgException.class,
                () -> channel.send(Msg.create().subject("x").content("y")));
        assertTrue(e.getMessage().contains("缺少接收者"));
    }

    @Test
    public void adapterBuildsMailWithoutSending() {
        // 纯模型路径：Mail 适配校验（缺接收者在 Msg 层就拦下，不触网）
        Mail mail = Mail.create().subject("t").to("a@example.com").content("c");
        mail.validate();
        assertEquals("a@example.com", mail.getTo().get(0));
    }
}
