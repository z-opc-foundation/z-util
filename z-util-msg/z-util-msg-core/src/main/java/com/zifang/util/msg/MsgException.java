package com.zifang.util.msg;

/**
 * 消息模型/使用错误（如缺接收者、通道未注册）。
 */
public class MsgException extends RuntimeException {

    public MsgException(String message) {
        super(message);
    }

    public MsgException(String message, Throwable cause) {
        super(message, cause);
    }
}
