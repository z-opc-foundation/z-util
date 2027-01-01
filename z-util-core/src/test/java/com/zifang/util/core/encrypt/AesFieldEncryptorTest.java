package com.zifang.util.core.encrypt;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AesFieldEncryptorTest {

    private static final String KEY = "0123456789abcdef";

    @Test
    void roundTripUsesGcmPrefix() {
        String cipher = AesFieldEncryptor.encrypt("s3cret-value", KEY);
        assertTrue(cipher.startsWith("{GCM}"), cipher);
        assertFalse(cipher.contains("s3cret-value"));
        assertEquals("s3cret-value", AesFieldEncryptor.decrypt(cipher, KEY));
        // 随机 IV：同明文两次密文不同
        assertFalse(cipher.equals(AesFieldEncryptor.encrypt("s3cret-value", KEY)));
    }

    @Test
    void legacyEcbCipherStillDecrypts() {
        String legacy = AesFieldEncryptor.encryptLegacyEcb("old-password", KEY);
        assertTrue(legacy.startsWith("{ENC}"), legacy);
        assertEquals("old-password", AesFieldEncryptor.decrypt(legacy, KEY));
    }

    @Test
    void plaintextAndFailureFallbacks() {
        assertEquals("plain", AesFieldEncryptor.decrypt("plain", KEY));
        assertEquals("plain", AesFieldEncryptor.encrypt("plain", ""));
        assertEquals("", AesFieldEncryptor.decrypt("{GCM}whatever", ""));
        assertEquals("", AesFieldEncryptor.decrypt("{GCM}whatever", KEY));
        assertEquals("", AesFieldEncryptor.decrypt("{ENC}whatever", KEY));
        assertEquals("", AesFieldEncryptor.encrypt("", KEY));
        assertEquals(null, AesFieldEncryptor.encrypt(null, KEY));
        assertEquals(null, AesFieldEncryptor.decrypt(null, KEY));
    }

    @Test
    void invalidKeyLengthFallsBack() {
        assertEquals("plain", AesFieldEncryptor.encrypt("plain", "short-key"));
    }
}
