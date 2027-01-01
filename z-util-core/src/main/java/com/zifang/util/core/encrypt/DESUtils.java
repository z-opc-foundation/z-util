package com.zifang.util.core.encrypt;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 对称加解密工具类（历史命名保留）。
 * <p>
 * 因 DES/ECB 已不安全，内部改用 AES-GCM 认证加密：密钥由传入口令经 SHA-256 派生，
 * 每次加密生成随机 96-bit IV 并前置在密文中，密文整体 Base64 编码。
 * </p>
 */
class DESUtils {
    /**
     * 兼容旧调用方的默认 key（已不推荐使用硬编码密钥）。
     */
    @Deprecated
    protected final static String KEY = "ScAKC0XhadTHT3Al0QIDAQAB";

    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 使用口令加密字符串（UTF-8 明文），返回 Base64 密文。
     */
    protected static String encrypt(String data, String key) {
        if (data == null || key == null) {
            throw new IllegalArgumentException("data and key must not be null");
        }
        try {
            byte[] keyBytes = sha256(key.getBytes(StandardCharsets.UTF_8));
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(data.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new RuntimeException("加密错误，错误信息：", e);
        }
    }

    /**
     * 解密 Base64 密文，返回 UTF-8 明文。
     */
    protected static String decrypt(String cryptData, String key) {
        if (cryptData == null || key == null) {
            throw new IllegalArgumentException("cryptData and key must not be null");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(cryptData);
            if (combined.length <= IV_LENGTH) {
                throw new IllegalArgumentException("ciphertext too short");
            }
            byte[] keyBytes = sha256(key.getBytes(StandardCharsets.UTF_8));
            byte[] iv = new byte[IV_LENGTH];
            byte[] encrypted = new byte[combined.length - IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);
            System.arraycopy(combined, IV_LENGTH, encrypted, 0, encrypted.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException("解密错误，错误信息：", e);
        }
    }

    private static byte[] sha256(byte[] input) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(input);
    }
}
