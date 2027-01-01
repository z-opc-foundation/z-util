package com.zifang.util.core.encrypt;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Base64;

/**
 * 口令哈希原语（PBKDF2-HMAC，纯 JDK，无第三方依赖）。
 *
 * <p>编码格式：{@code pbkdf2_sha256$<iterations>$<saltBase64>$<hashBase64>}，
 * 也可用 {@code pbkdf2_sha512}。每次 {@link #hash(char[])} 生成独立随机盐，
 * 校验使用常量时间比较；{@link #needsRehash(String)} 供登录成功后按参数升级。</p>
 *
 * <p>口令策略、存储与轮换归业务/秘密管理侧（如 z-mist）；本类只提供通用哈希与派生能力。</p>
 */
public final class PasswordHasher {

    public static final String ALGORITHM_SHA256 = "pbkdf2_sha256";
    public static final String ALGORITHM_SHA512 = "pbkdf2_sha512";

    /** 默认迭代次数（PBKDF2-HMAC-SHA256，OWASP 2023 建议口径）。 */
    public static final int DEFAULT_ITERATIONS = 210_000;
    /** 允许的最低迭代次数，低于此值视为弱参数拒绝。 */
    public static final int MIN_ITERATIONS = 1_000;
    /** 校验时允许的最高迭代次数，防止畸形编码触发 CPU 拒绝服务。 */
    public static final int MAX_ITERATIONS = 10_000_000;

    public static final int SALT_BYTES = 16;
    public static final int HASH_BITS = 256;

    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {
    }

    /** 使用默认参数（SHA-256、默认迭代次数）哈希口令。 */
    public static String hash(char[] password) {
        return hash(password, DEFAULT_ITERATIONS, ALGORITHM_SHA256);
    }

    /** 使用指定迭代次数（SHA-256）哈希口令。 */
    public static String hash(char[] password, int iterations) {
        return hash(password, iterations, ALGORITHM_SHA256);
    }

    /**
     * 使用指定迭代次数与算法哈希口令。
     *
     * @param password   原始口令，不可为 null
     * @param iterations 迭代次数，范围 [MIN_ITERATIONS, MAX_ITERATIONS]
     * @param algorithm  {@link #ALGORITHM_SHA256} 或 {@link #ALGORITHM_SHA512}
     * @return 自描述编码串
     */
    public static String hash(char[] password, int iterations, String algorithm) {
        if (password == null) {
            throw new IllegalArgumentException("password must not be null");
        }
        String prf = prfOf(algorithm);
        validateIterations(iterations);
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] derived = deriveKey(password, salt, iterations, HASH_BITS, prf);
        return algorithm + "$" + iterations + "$"
                + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(derived);
    }

    /**
     * 校验口令与编码串是否匹配。编码非法、算法未知或口令为 null 时返回 false，不抛异常。
     */
    public static boolean verify(char[] password, String encoded) {
        if (password == null || encoded == null) {
            return false;
        }
        String[] parts = encoded.split("\\$", -1);
        if (parts.length != 4) {
            return false;
        }
        String algorithm = parts[0];
        String prf;
        try {
            prf = prfOf(algorithm);
        } catch (IllegalArgumentException e) {
            return false;
        }
        int iterations;
        try {
            iterations = Integer.parseInt(parts[1]);
            validateIterations(iterations);
        } catch (RuntimeException e) {
            return false;
        }
        byte[] salt;
        byte[] expected;
        try {
            salt = Base64.getDecoder().decode(parts[2]);
            expected = Base64.getDecoder().decode(parts[3]);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (salt.length == 0 || expected.length == 0) {
            return false;
        }
        byte[] actual = deriveKey(password, salt, iterations, expected.length * 8, prf);
        return MessageDigest.isEqual(expected, actual);
    }

    /**
     * 已存编码是否需要按当前默认参数重新哈希（算法过旧、迭代不足或编码不合法时返回 true）。
     */
    public static boolean needsRehash(String encoded) {
        if (encoded == null) {
            return true;
        }
        String[] parts = encoded.split("\\$", -1);
        if (parts.length != 4 || !ALGORITHM_SHA256.equals(parts[0])) {
            return true;
        }
        try {
            validateIterations(Integer.parseInt(parts[1]));
            int iterations = Integer.parseInt(parts[1]);
            if (iterations < DEFAULT_ITERATIONS) {
                return true;
            }
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] hash = Base64.getDecoder().decode(parts[3]);
            return salt.length == 0 || hash.length * 8 != HASH_BITS;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /**
     * 通用 PBKDF2 密钥派生。
     *
     * @param password   口令/输入密钥材料，不可为 null
     * @param salt       盐，不可为 null/空
     * @param iterations 迭代次数，范围 [MIN_ITERATIONS, MAX_ITERATIONS]
     * @param keyBits    派生密钥位数，须为正且为 8 的倍数
     * @param prf        JDK SecretKeyFactory 算法名，如 {@code PBKDF2WithHmacSHA256}
     * @return 派生密钥字节
     */
    public static byte[] deriveKey(char[] password, byte[] salt, int iterations,
                                   int keyBits, String prf) {
        if (password == null) {
            throw new IllegalArgumentException("password must not be null");
        }
        if (salt == null || salt.length == 0) {
            throw new IllegalArgumentException("salt must not be null or empty");
        }
        validateIterations(iterations);
        if (keyBits <= 0 || keyBits % 8 != 0) {
            throw new IllegalArgumentException("keyBits must be a positive multiple of 8");
        }
        if (prf == null || prf.isEmpty()) {
            throw new IllegalArgumentException("prf must not be empty");
        }
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyBits);
        try {
            return SecretKeyFactory.getInstance(prf).generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("PBKDF2 derivation failed: " + prf, e);
        } finally {
            spec.clearPassword();
        }
    }

    private static String prfOf(String algorithm) {
        if (ALGORITHM_SHA256.equals(algorithm)) {
            return "PBKDF2WithHmacSHA256";
        }
        if (ALGORITHM_SHA512.equals(algorithm)) {
            return "PBKDF2WithHmacSHA512";
        }
        throw new IllegalArgumentException("Unsupported password hash algorithm: " + algorithm);
    }

    private static void validateIterations(int iterations) {
        if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS) {
            throw new IllegalArgumentException("iterations must be in ["
                    + MIN_ITERATIONS + ", " + MAX_ITERATIONS + "]: " + iterations);
        }
    }
}
