package com.zifang.util.core.meta;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import java.util.UUID;

/**
 * 框架无关的幂等键原语：业务域（scope）+ 调用方幂等键（value）的规范化与存储键推导。
 *
 * <p>约束集中在原语里而不是散在各仓的切面/服务里：
 * <ul>
 *   <li>value 去首尾空白后非空、长度不超过 {@value #MAX_VALUE_LENGTH}、不含空白与控制字符；</li>
 *   <li>scope 非空、长度不超过 {@value #MAX_SCOPE_LENGTH}，仅允许字母/数字/下划线/点/冒号/连字符；</li>
 *   <li>{@link #getStorageKey()} 对 scope+value 做 SHA-256，输出固定长度、仅含安全字符的存储键
 *       （{@code idem:<scope>:<hex>}），可直接用作 Redis SET NX / 数据库唯一键，
 *       既不把调用方原始报文透进存储，也不受其长度影响；</li>
 *   <li>{@link #generate(String)} 供服务端生成幂等键（32 位十六进制）。</li>
 * </ul>
 * 本类只负责「键」的规范化，不承担存储/租约/状态机（那属于各仓的幂等存储实现）。
 */
public final class IdempotencyKey implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final int MAX_SCOPE_LENGTH = 64;
    public static final int MAX_VALUE_LENGTH = 128;

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private final String scope;
    private final String value;
    private final String key;

    private IdempotencyKey(String scope, String value) {
        this.scope = scope;
        this.value = value;
        this.key = "idem:" + scope + ":" + sha256Hex(scope + ":" + value);
    }

    /**
     * 由业务域与调用方幂等键构造。
     *
     * @throws IllegalArgumentException scope/value 不合法时
     */
    public static IdempotencyKey of(String scope, String value) {
        String normalizedScope = normalizeScope(scope);
        String normalizedValue = normalizeValue(value);
        return new IdempotencyKey(normalizedScope, normalizedValue);
    }

    /**
     * 由业务域生成服务端幂等键（32 位十六进制）。
     */
    public static IdempotencyKey generate(String scope) {
        String normalizedScope = normalizeScope(scope);
        String generated = UUID.randomUUID().toString().replace("-", "");
        return new IdempotencyKey(normalizedScope, generated);
    }

    /**
     * 推导存储键，不抛异常：输入不合法时返回 null。
     */
    public static String storageKey(String scope, String value) {
        if (!isValid(scope, value)) {
            return null;
        }
        return new IdempotencyKey(scope.trim(), value.trim()).key;
    }

    /**
     * 校验 scope/value 是否满足幂等键约束（不抛异常）。
     */
    public static boolean isValid(String scope, String value) {
        try {
            normalizeScope(scope);
            normalizeValue(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String normalizeScope(String scope) {
        if (scope == null) {
            throw new IllegalArgumentException("幂等键 scope 不能为空");
        }
        String s = scope.trim();
        if (s.isEmpty()) {
            throw new IllegalArgumentException("幂等键 scope 不能为空");
        }
        if (s.length() > MAX_SCOPE_LENGTH) {
            throw new IllegalArgumentException("幂等键 scope 长度不能超过 " + MAX_SCOPE_LENGTH);
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == ':' || c == '-';
            if (!ok) {
                throw new IllegalArgumentException("幂等键 scope 含非法字符: " + c);
            }
        }
        return s;
    }

    private static String normalizeValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("幂等键不能为空");
        }
        String v = value.trim();
        if (v.isEmpty()) {
            throw new IllegalArgumentException("幂等键不能为空");
        }
        if (v.length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("幂等键长度不能超过 " + MAX_VALUE_LENGTH);
        }
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c <= ' ' || c == 0x7F) {
                throw new IllegalArgumentException("幂等键不能包含空白或控制字符");
            }
        }
        return v;
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            char[] out = new char[bytes.length * 2];
            for (int i = 0; i < bytes.length; i++) {
                int v = bytes[i] & 0xFF;
                out[i * 2] = HEX[v >>> 4];
                out[i * 2 + 1] = HEX[v & 0x0F];
            }
            return new String(out);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-256 实现", e);
        }
    }

    /** 业务域，例如 order.create */
    public String getScope() {
        return scope;
    }

    /** 规范化后的调用方幂等键 */
    public String getValue() {
        return value;
    }

    /** 固定长度安全存储键：idem:<scope>:<sha256-hex> */
    public String getStorageKey() {
        return key;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof IdempotencyKey)) {
            return false;
        }
        IdempotencyKey that = (IdempotencyKey) o;
        return scope.equals(that.scope) && value.equals(that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(scope, value);
    }

    @Override
    public String toString() {
        return "IdempotencyKey{scope='" + scope + "', storageKey='" + key + "'}";
    }
}
