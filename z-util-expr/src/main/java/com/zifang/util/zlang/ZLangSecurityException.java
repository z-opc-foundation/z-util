package com.zifang.util.zlang;

/**
 * ZLang 沙箱/能力门禁拦截：危险表达式或未声明能力的操作被拒绝时抛出。
 */
public class ZLangSecurityException extends RuntimeException {

    private final String code;

    public ZLangSecurityException(String message) {
        this("E_SANDBOX", message, null);
    }

    public ZLangSecurityException(String message, Throwable cause) {
        this("E_SANDBOX", message, cause);
    }

    public ZLangSecurityException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code == null ? "E_SANDBOX" : code;
    }

    public String code() {
        return code;
    }
}
