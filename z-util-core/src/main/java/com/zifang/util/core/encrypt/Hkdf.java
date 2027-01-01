package com.zifang.util.core.encrypt;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;

/**
 * RFC 5869 HKDF（HMAC-SHA256）密钥派生：extract + expand。
 *
 * <p>适合从高熵主密钥/共享秘密派生用途隔离的子密钥（如加密、MAC、会话密钥），
 * 与口令哈希（{@link PasswordHasher}，面向低熵口令）分工不同。</p>
 */
public final class Hkdf {

    private static final String HMAC_SHA256 = "HmacSHA256";
    private static final int HASH_LEN = 32;

    private Hkdf() {
    }

    /** HKDF-Extract：PRK = HMAC-Hash(salt, IKM)。salt 为 null/空时按规范使用 32 字节全 0。 */
    public static byte[] extract(byte[] salt, byte[] ikm) {
        if (ikm == null) {
            throw new IllegalArgumentException("ikm must not be null");
        }
        byte[] actualSalt = (salt == null || salt.length == 0) ? new byte[HASH_LEN] : salt;
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(actualSalt, HMAC_SHA256));
            return mac.doFinal(ikm);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HKDF extract failed", e);
        }
    }

    /**
     * HKDF-Expand：按 info 扩展 PRK 到指定长度。
     *
     * @param prk    伪随机密钥，至少 32 字节
     * @param info   上下文/标签，可为 null 或空
     * @param length 输出字节数，范围 [1, 255 * 32]
     */
    public static byte[] expand(byte[] prk, byte[] info, int length) {
        if (prk == null || prk.length < HASH_LEN) {
            throw new IllegalArgumentException("prk must be at least " + HASH_LEN + " bytes");
        }
        if (length <= 0 || length > 255 * HASH_LEN) {
            throw new IllegalArgumentException("length must be in [1, " + (255 * HASH_LEN) + "]: " + length);
        }
        byte[] safeInfo = info == null ? new byte[0] : info;
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(prk, HMAC_SHA256));
            byte[] out = new byte[length];
            byte[] previous = new byte[0];
            int offset = 0;
            int counter = 1;
            while (offset < length) {
                mac.reset();
                mac.update(previous);
                mac.update(safeInfo);
                mac.update((byte) counter);
                previous = mac.doFinal();
                int copy = Math.min(previous.length, length - offset);
                System.arraycopy(previous, 0, out, offset, copy);
                offset += copy;
                counter++;
            }
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HKDF expand failed", e);
        }
    }

    /** 一步完成 HKDF-Extract + Expand。 */
    public static byte[] deriveKey(byte[] ikm, byte[] salt, byte[] info, int length) {
        return expand(extract(salt, ikm), info, length);
    }
}
