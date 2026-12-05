package com.zifang.util.distributes.bizno;

/**
 * Base62 编码（单号场景用：把 64 位 ID 压成短串）。
 * <p>
 * 字母表与 z-util-core 的 {@code encrypt.Base62} 一致；这里单独放一份是为了不让
 * z-util-distribute 依赖 z-util-core（保持它零内部依赖的叶子地位）。
 */
final class Base62 {

    private static final char[] ALPHABET =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz".toCharArray();
    private static final int BASE = ALPHABET.length;

    private Base62() {
    }

    static String encode(long value) {
        if (value < 0) {
            throw new IllegalArgumentException("value must be >= 0, got " + value);
        }
        if (value == 0) {
            return String.valueOf(ALPHABET[0]);
        }
        StringBuilder out = new StringBuilder();
        long remaining = value;
        while (remaining > 0) {
            out.append(ALPHABET[(int) (remaining % BASE)]);
            remaining /= BASE;
        }
        return out.reverse().toString();
    }
}
