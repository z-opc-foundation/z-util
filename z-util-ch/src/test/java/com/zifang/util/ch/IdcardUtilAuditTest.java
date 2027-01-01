package com.zifang.util.ch;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

public class IdcardUtilAuditTest {

    @Test
    public void is18IdcardRejectsPipeAndNull() {
        assertFalse(IdcardUtil.is18Idcard(null));
        assertFalse(IdcardUtil.is18Idcard("11010519491001001|"));
        assertFalse(IdcardUtil.is18Idcard("110105194910|10011"));
    }

    @Test
    public void getUserSexHandlesLength16And17AndNonDigitWithoutThrowing() {
        // 16/17 位不再 substring 越界
        assertEquals(1, IdcardUtil.getUserSex("1101051949100100"));
        assertEquals(1, IdcardUtil.getUserSex("11010519491001001"));
        // 第17位非数字不再抛 NumberFormatException，沿用默认值
        assertEquals(1, IdcardUtil.getUserSex("1101051949100100a1"));
    }
}
