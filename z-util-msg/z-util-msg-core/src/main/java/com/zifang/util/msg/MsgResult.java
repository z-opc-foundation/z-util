package com.zifang.util.msg;

/**
 * 发送结果：成功与否 + 通道名 + 失败原因（失败不抛异常，由结果携带）。
 */
public class MsgResult {

    private final boolean success;
    private final String channel;
    private final String error;

    private MsgResult(boolean success, String channel, String error) {
        this.success = success;
        this.channel = channel;
        this.error = error;
    }

    public static MsgResult ok(String channel) {
        return new MsgResult(true, channel, null);
    }

    public static MsgResult fail(String channel, String error) {
        return new MsgResult(false, channel, error);
    }

    public boolean isSuccess() {
        return success;
    }

    public String getChannel() {
        return channel;
    }

    public String getError() {
        return error;
    }

    @Override
    public String toString() {
        return success ? "ok[" + channel + "]" : "fail[" + channel + "]: " + error;
    }
}
