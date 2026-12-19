package com.zifang.util.core.lang;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ObjectConvertHelperTest {

    @Test
    void 对象转字符串保留null并委托String_valueOf() {
        assertNull(StringUtil.toString(null));
        assertEquals("123", StringUtil.toString(123));
        assertEquals("abc", StringUtil.toString("abc"));
        assertEquals("true", StringUtil.toString(Boolean.TRUE));
    }

    @Test
    void 对象转long支持Number与trim字符串() {
        assertEquals(5L, NumberUtil.toLong(Integer.valueOf(5), -1L));
        assertEquals(5L, NumberUtil.toLong(Double.valueOf(5.9), -1L));
        assertEquals(-1L, NumberUtil.toLong(null, -1L));
        assertEquals(42L, NumberUtil.toLong((Object) " 42 ", -1L));
        assertEquals(-1L, NumberUtil.toLong("abc", -1L));
        assertEquals(-1L, NumberUtil.toLong("", -1L));
    }

    @Test
    void 对象转可空Long与Integer() {
        assertNull(NumberUtil.toLongOrNull(null));
        assertNull(NumberUtil.toLongOrNull("abc"));
        assertEquals(Long.valueOf(12L), NumberUtil.toLongOrNull("12"));
        assertEquals(Long.valueOf(12L), NumberUtil.toLongOrNull(" 12 "));
        assertNull(NumberUtil.toLongOrNull("  "));
        assertEquals(Long.valueOf(7L), NumberUtil.toLongOrNull(Integer.valueOf(7)));
        assertEquals(Long.valueOf(7L), NumberUtil.toLongOrNull(Double.valueOf(7.9)));
        assertNull(NumberUtil.toIntOrNull(null));
        assertNull(NumberUtil.toIntOrNull("abc"));
        assertEquals(Integer.valueOf(12), NumberUtil.toIntOrNull("12"));
        assertEquals(Integer.valueOf(12), NumberUtil.toIntOrNull(" 12 "));
        assertNull(NumberUtil.toIntOrNull("9999999999999"));
        assertEquals(Integer.valueOf(9), NumberUtil.toIntOrNull(Long.valueOf(9L)));
    }
}
