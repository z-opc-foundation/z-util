package com.zifang.util.msg;

/**
 * 外联通道 SPI：mail / sms / 钉钉 / 企微 / 飞书 / 自建网关等统一入口。
 * <p>
 * 实现 {@link #name()} 与 {@link #send(Msg)} 即可接入 {@link MsgRegistry}，
 * 消费方按名字投递，不感知通道细节。
 */
public interface MsgChannel {

    /**
     * 通道名（注册表键）：如 {@code mail} / {@code dingtalk} / {@code sms-http}。
     */
    String name();

    /**
     * 发送消息；实现内部应吞掉传输异常并以 {@link MsgResult#fail} 返回，
     * 仅在模型非法（如缺接收者）时抛 {@link MsgException}。
     */
    MsgResult send(Msg message);
}
