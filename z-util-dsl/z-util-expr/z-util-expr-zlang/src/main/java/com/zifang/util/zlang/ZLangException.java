package com.zifang.util.zlang;

/**
 * ZScript 统一异常：词法、语法、运行时错误共用，携带行号。
 */
public class ZLangException extends RuntimeException {

    private final int line;

    public ZLangException(String message) {
        this(message, -1);
    }

    public ZLangException(String message, int line) {
        super(line >= 0 ? "第 " + line + " 行: " + message : message);
        this.line = line;
    }

    public ZLangException(String message, Throwable cause) {
        super(message, cause);
        this.line = -1;
    }

    public int line() {
        return line;
    }
}
