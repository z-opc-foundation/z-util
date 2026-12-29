package com.zifang.util.core.encrypt;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ConstantTime} 的正反两侧：相等的必须相等、不相等的必须不等（含 null / 长度不同）。
 */
public class ConstantTimeTest {

    @Test
    public void byteArray_equalsAndNotEquals() {
        assertTrue(ConstantTime.equals(new byte[]{1, 2, 3}, new byte[]{1, 2, 3}));
        assertFalse(ConstantTime.equals(new byte[]{1, 2, 3}, new byte[]{1, 2, 4}));
        assertFalse(ConstantTime.equals(new byte[]{1, 2, 3}, new byte[]{1, 2}));
        assertFalse(ConstantTime.equals(new byte[0], new byte[]{1}));
        assertTrue(ConstantTime.equals(new byte[0], new byte[0]));
    }

    @Test
    public void byteArray_nullNeverEqual() {
        assertFalse(ConstantTime.equals(null, new byte[]{1}));
        assertFalse(ConstantTime.equals(new byte[]{1}, null));
        assertFalse(ConstantTime.equals((byte[]) null, null));
    }

    @Test
    public void string_equalsAndNotEquals() {
        assertTrue(ConstantTime.equals("abc", "abc"));
        assertFalse(ConstantTime.equals("abc", "abd"));
        assertFalse(ConstantTime.equals("abc", "ab"));
        assertFalse(ConstantTime.equals(null, "abc"));
        assertFalse(ConstantTime.equals("abc", null));
        assertFalse(ConstantTime.equals((String) null, null));
    }

    @Test
    public void charArray_equalsAndNotEquals() {
        assertTrue(ConstantTime.equals("secret".toCharArray(), "secret".toCharArray()));
        assertFalse(ConstantTime.equals("secret".toCharArray(), "secreT".toCharArray()));
        assertFalse(ConstantTime.equals("secret".toCharArray(), "secre".toCharArray()));
        assertFalse(ConstantTime.equals((char[]) null, "x".toCharArray()));
    }
}
