package com.zifang.util.zlang;

/**
 * ZLang 沙箱执行超过墙钟时限时抛出。
 */
public class ZLangTimeoutException extends RuntimeException {

    public ZLangTimeoutException(String message) {
        super(message);
    }

    public ZLangTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
