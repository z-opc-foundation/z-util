package com.zifang.util.core.encrypt;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RsaUtilTest类。
 */
public class RsaUtilTest {

    private static String publicKey;
    private static String privateKey;

    @BeforeAll
    public static void setUpKeyPair() throws Exception {
        Map<String, Object> keyMap = RsaUtil.genKeyPair();
        RSAPublicKey pub = (RSAPublicKey) keyMap.get("RSAPublicKey");
        assertEquals(2048, pub.getModulus().bitLength(), "生成的密钥应为 2048 位");
        publicKey = RsaUtil.getPublicKey(keyMap);
        privateKey = RsaUtil.getPrivateKey(keyMap);
    }

    @Test
    public void testSignatureAlgorithmIsSha256WithRsa() {
        assertEquals("SHA256withRSA", RsaUtil.SIGNATURE_ALGORITHM);
    }

    @Test
    public void testSignAndVerify() throws Exception {
        byte[] data = "待签名的内容 hello".getBytes(StandardCharsets.UTF_8);
        String sign = RsaUtil.sign(data, privateKey);
        assertTrue(RsaUtil.verify(data, publicKey, sign));
        assertFalse(RsaUtil.verify("tampered".getBytes(StandardCharsets.UTF_8), publicKey, sign));
    }

    @Test
    public void testEncryptDecryptRoundTripWith2048Key() throws Exception {
        // 长度超过单块 245 字节（2048 位）以覆盖分块加解密
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            sb.append((char) ('a' + (i % 26)));
        }
        byte[] plain = sb.toString().getBytes(StandardCharsets.UTF_8);

        byte[] encrypted = RsaUtil.encryptByPublicKey(plain, publicKey);
        byte[] decrypted = RsaUtil.decryptByPrivateKey(encrypted, privateKey);
        assertArrayEquals(plain, decrypted);

        byte[] encrypted2 = RsaUtil.encryptByPrivateKey(plain, privateKey);
        byte[] decrypted2 = RsaUtil.decryptByPublicKey(encrypted2, publicKey);
        assertArrayEquals(plain, decrypted2);
    }

    @Test
    public void testStringHelpersUseUtf8() throws Exception {
        String text = "中文内容 with emoji-encodable text";
        String encrypted = RsaUtil.encryptedDataWithPubKey(text, publicKey);
        assertEquals(text, RsaUtil.decryptDataWithPriKey(encrypted, privateKey));

        String encrypted2 = RsaUtil.encryptedDataWithPriKey(text, privateKey);
        assertEquals(text, RsaUtil.decryptDataWithPubKey(encrypted2, publicKey));
    }
}
