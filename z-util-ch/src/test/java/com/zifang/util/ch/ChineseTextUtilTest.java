package com.zifang.util.ch;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ChineseTextUtil 测试类
 */
public class ChineseTextUtilTest {

    @Test
    public void testIsChineseByREG() {
        assertTrue(ChineseTextUtil.isChineseByREG("中国"));
        assertTrue(ChineseTextUtil.isChineseByREG("hello中国"));
        assertFalse(ChineseTextUtil.isChineseByREG("hello"));
        assertFalse(ChineseTextUtil.isChineseByREG(null));
        assertFalse(ChineseTextUtil.isChineseByREG(""));
    }

    @Test
    public void testIsChinese() {
        assertTrue(ChineseTextUtil.isChinese("中国"));
        assertFalse(ChineseTextUtil.isChinese("hello"));
    }

    @Test
    public void testIsChineseChar() {
        assertTrue(ChineseTextUtil.isChinese('中'));
        assertFalse(ChineseTextUtil.isChinese('a'));
        assertFalse(ChineseTextUtil.isChinese('1'));
    }

    @Test
    public void testChineseLength() {
        assertEquals(2, ChineseTextUtil.ChineseLength("中国"));
        assertEquals(3, ChineseTextUtil.ChineseLength("中国人"));
        assertEquals(0, ChineseTextUtil.ChineseLength("hello"));
    }

    @Test
    public void testTransIDCard15to18() {
        // 15位身份证：110105490311123 -> 18位
        String idcard15 = "110105490311123";
        String idcard18 = ChineseTextUtil.transIDCard15to18(idcard15);
        assertNotNull(idcard18);
        assertEquals(18, idcard18.length());
        assertTrue(idcard18.startsWith("1101051949"));

        // 无效输入返回null
        assertNull(ChineseTextUtil.transIDCard15to18(null));
        assertNull(ChineseTextUtil.transIDCard15to18("123")); // 长度不足
    }
}
