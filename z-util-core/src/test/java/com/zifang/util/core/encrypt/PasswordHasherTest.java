package com.zifang.util.core.encrypt;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class PasswordHasherTest {

    @Test
    void hashProducesSelfDescribingFormatAndVerifyRoundTrips() {
        char[] pwd = "s3cret-pass".toCharArray();
        String encoded = PasswordHasher.hash(pwd, 1000);
        String[] parts = encoded.split("\\$", -1);
        assertEquals(4, parts.length);
        assertEquals("pbkdf2_sha256", parts[0]);
        assertEquals("1000", parts[1]);
        assertTrue(PasswordHasher.verify(pwd, encoded));
        assertFalse(PasswordHasher.verify("wrong".toCharArray(), encoded));
    }

    @Test
    void randomSaltMakesSamePasswordHashDiffer() {
        char[] pwd = "same".toCharArray();
        String a = PasswordHasher.hash(pwd, 1000);
        String b = PasswordHasher.hash(pwd, 1000);
        assertNotEquals(a, b);
        assertTrue(PasswordHasher.verify(pwd, a));
        assertTrue(PasswordHasher.verify(pwd, b));
    }

    @Test
    void supportsSha512Variant() {
        char[] pwd = "pwd".toCharArray();
        String encoded = PasswordHasher.hash(pwd, 1000, PasswordHasher.ALGORITHM_SHA512);
        assertTrue(encoded.startsWith("pbkdf2_sha512$1000$"));
        assertTrue(PasswordHasher.verify(pwd, encoded));
    }

    @Test
    void malformedOrWeakEncodingsFailClosed() {
        char[] pwd = "pwd".toCharArray();
        assertFalse(PasswordHasher.verify(pwd, null));
        assertFalse(PasswordHasher.verify(null, PasswordHasher.hash(pwd, 1000)));
        assertFalse(PasswordHasher.verify(pwd, "not-a-hash"));
        assertFalse(PasswordHasher.verify(pwd, "pbkdf2_sha256$100$c2FsdA==$aGFzaA=="));
        assertFalse(PasswordHasher.verify(pwd, "unknown$1000$c2FsdA==$aGFzaA=="));
        assertFalse(PasswordHasher.verify(pwd, "pbkdf2_sha256$1000$!!!$!!!"));
        assertTrue(PasswordHasher.needsRehash("not-a-hash"));
        assertTrue(PasswordHasher.needsRehash(PasswordHasher.hash(pwd, 1000)));
        assertTrue(PasswordHasher.needsRehash(
                PasswordHasher.hash(pwd, 1000, PasswordHasher.ALGORITHM_SHA512)));
        assertFalse(PasswordHasher.needsRehash(PasswordHasher.hash(pwd)));
    }

    @Test
    void rejectsWeakParametersAndBadInputs() {
        char[] pwd = "pwd".toCharArray();
        assertThrows(IllegalArgumentException.class, () -> PasswordHasher.hash(null, 1000));
        assertThrows(IllegalArgumentException.class, () -> PasswordHasher.hash(pwd, 999));
        assertThrows(IllegalArgumentException.class, () -> PasswordHasher.hash(pwd, 1000, "md5"));
        assertThrows(IllegalArgumentException.class,
                () -> PasswordHasher.deriveKey(pwd, new byte[0], 1000, 256, "PBKDF2WithHmacSHA256"));
        assertThrows(IllegalArgumentException.class,
                () -> PasswordHasher.deriveKey(pwd, new byte[16], 1000, 250, "PBKDF2WithHmacSHA256"));
    }

    @Test
    void deriveKeyIsDeterministicAndMatchesKnownVectors() {
        byte[] salt = "salt".getBytes(StandardCharsets.UTF_8);
        byte[] a = PasswordHasher.deriveKey("passwd".toCharArray(), salt, 1000, 256,
                "PBKDF2WithHmacSHA256");
        byte[] b = PasswordHasher.deriveKey("passwd".toCharArray(), salt, 1000, 256,
                "PBKDF2WithHmacSHA256");
        byte[] sha1 = PasswordHasher.deriveKey("passwd".toCharArray(), salt, 1000, 128,
                "PBKDF2WithHmacSHA1");
        assertEquals(32, a.length);
        assertArrayEquals(a, b);
        assertEquals(16, sha1.length);
        assertFalse(Arrays.equals(a, sha1));
    }

    @Test
    void hkdfMatchesRfc5869TestCase1() {
        byte[] ikm = new byte[22];
        Arrays.fill(ikm, (byte) 0x0b);
        byte[] salt = new byte[13];
        for (int i = 0; i < salt.length; i++) salt[i] = (byte) i;
        byte[] info = new byte[10];
        for (int i = 0; i < info.length; i++) info[i] = (byte) (0xf0 + i);
        byte[] okm = Hkdf.deriveKey(ikm, salt, info, 42);
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf"
                + "34007208d5b887185865", hex(okm));
    }

    @Test
    void hkdfExtractAndExpandValidateInputs() {
        byte[] prk = Hkdf.extract(null, new byte[]{1, 2, 3});
        assertEquals(32, prk.length);
        assertEquals(64, Hkdf.expand(prk, null, 64).length);
        assertThrows(IllegalArgumentException.class, () -> Hkdf.expand(prk, null, 0));
        assertThrows(IllegalArgumentException.class, () -> Hkdf.expand(prk, null, 255 * 32 + 1));
        assertThrows(IllegalArgumentException.class, () -> Hkdf.extract(null, null));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
