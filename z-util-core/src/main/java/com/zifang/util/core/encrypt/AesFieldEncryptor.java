package com.zifang.util.core.encrypt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 带版本前缀的字段级 AES 加解密。
 * <p>
 * 新密文使用 {@code {GCM}} 前缀 + AES-GCM（随机 96-bit IV，认证加密）；
 * 历史数据 {@code {ENC}} 前缀为 AES/ECB/PKCS5Padding，只保留解密兼容，不再写入新数据。
 * 密钥为 UTF-8 编码的 16/24/32 字节；未配置或非法时沿用历史兼容口径：
 * 加密回退原文，已加密数据解密返回空串。无前缀的值按明文原样返回。
 */
public final class AesFieldEncryptor {

    private static final Logger log = LoggerFactory.getLogger(AesFieldEncryptor.class);

    private static final String ALGORITHM = "AES";
    private static final String LEGACY_TRANSFORMATION = "AES/ECB/PKCS5Padding";
    private static final String GCM_PREFIX = "{GCM}";
    private static final String LEGACY_PREFIX = "{ENC}";

    private AesFieldEncryptor() {
    }

    /**
     * 加密明文。密钥缺失/非法/加密失败时返回原明文（兼容旧数据）。
     */
    public static String encrypt(String plainText, String key) {
        if (plainText == null || plainText.isEmpty()) {
            return plainText;
        }
        byte[] keyBytes = keyBytes(key);
        if (keyBytes == null) {
            return plainText;
        }
        try {
            return GCM_PREFIX + AesUtil.encryptGcmToBase64(plainText, keyBytes);
        } catch (Exception e) {
            log.warn("[AesFieldEncryptor] encrypt failed: {}", e.toString());
            return plainText;
        }
    }

    /**
     * 解密密文。无前缀按明文返回；{@code {GCM}} 走 AES-GCM；
     * 历史 {@code {ENC}} 走 AES/ECB 兼容解密。密钥缺失或解密失败返回空串。
     */
    public static String decrypt(String cipherText, String key) {
        if (cipherText == null || cipherText.isEmpty()) {
            return cipherText;
        }
        boolean gcm = cipherText.startsWith(GCM_PREFIX);
        boolean legacy = !gcm && cipherText.startsWith(LEGACY_PREFIX);
        if (!gcm && !legacy) {
            return cipherText;
        }
        byte[] keyBytes = keyBytes(key);
        if (keyBytes == null) {
            log.warn("[AesFieldEncryptor] encrypted data found but no valid key configured");
            return "";
        }
        try {
            if (gcm) {
                return AesUtil.decryptGcmFromBase64(
                        cipherText.substring(GCM_PREFIX.length()), keyBytes);
            }
            return decryptLegacyEcb(cipherText.substring(LEGACY_PREFIX.length()), keyBytes);
        } catch (Exception e) {
            log.warn("[AesFieldEncryptor] decrypt failed: {}", e.toString());
            return "";
        }
    }

    /** 生成历史 {ENC} 格式密文，仅供迁移前测试与兼容验证，禁止用于新数据。 */
    static String encryptLegacyEcb(String plainText, String key) {
        byte[] keyBytes = keyBytes(key);
        if (keyBytes == null) {
            return plainText;
        }
        try {
            Cipher cipher = Cipher.getInstance(LEGACY_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, ALGORITHM));
            byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            return LEGACY_PREFIX + Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            return plainText;
        }
    }

    private static String decryptLegacyEcb(String base64, byte[] keyBytes) throws Exception {
        Cipher cipher = Cipher.getInstance(LEGACY_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, ALGORITHM));
        byte[] decrypted = cipher.doFinal(Base64.getDecoder().decode(base64));
        return new String(decrypted, StandardCharsets.UTF_8);
    }

    private static byte[] keyBytes(String key) {
        if (key == null || key.trim().isEmpty()) {
            return null;
        }
        byte[] bytes = key.getBytes(StandardCharsets.UTF_8);
        if (bytes.length != 16 && bytes.length != 24 && bytes.length != 32) {
            log.warn("[AesFieldEncryptor] key length must be 16/24/32 bytes, current={}", bytes.length);
            return null;
        }
        return bytes;
    }
}
