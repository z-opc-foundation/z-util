package com.zifang.util.core.encrypt;

/**
 * 常量时间比较（防时序攻击）。
 * <p>
 * 为什么单独一个类：签名校验、令牌比对、webhook 验签这些地方都要「比较两个值是否相等」，
 * 而 {@code String.equals} / {@code Arrays.equals} 会在第一个不同字节处提前返回，
 * 攻击者可以靠响应时间逐字节爆破。收口到一处后，全站只写 {@code ConstantTime.equals(a, b)}。
 * <p>
 * 口径说明：长度不同直接返回 {@code false} —— 长度本身不是秘密（摘要长度固定、令牌长度可从
 * 报文读出），提前返回不构成时序泄漏；逐字节比较部分不提前返回。
 * <p>
 * 线程安全：无状态，线程安全。
 */
public final class ConstantTime {

    private ConstantTime() {
    }

    /**
     * 常量时间比较两个字节数组。
     *
     * @param a 字节数组 A（null 视为不相等）
     * @param b 字节数组 B（null 视为不相等）
     * @return 相等返回 true
     */
    public static boolean equals(byte[] a, byte[] b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.length != b.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= a[i] ^ b[i];
        }
        return diff == 0;
    }

    /**
     * 常量时间比较两个字符串（按 {@code char} 逐位异或）。
     *
     * @param a 字符串 A（null 视为不相等）
     * @param b 字符串 B（null 视为不相等）
     * @return 相等返回 true
     */
    public static boolean equals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.length() != b.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= a.charAt(i) ^ b.charAt(i);
        }
        return diff == 0;
    }

    /**
     * 常量时间比较两个字符数组（口令/密钥这类本身就是 {@code char[]} 的场景）。
     *
     * @param a 字符数组 A（null 视为不相等）
     * @param b 字符数组 B（null 视为不相等）
     * @return 相等返回 true
     */
    public static boolean equals(char[] a, char[] b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.length != b.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= a[i] ^ b[i];
        }
        return diff == 0;
    }
}
