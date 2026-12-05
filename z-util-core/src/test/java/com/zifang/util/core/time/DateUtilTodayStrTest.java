package com.zifang.util.core.time;

import org.junit.Test;

import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * 回归钉：{@code getTodayStartStr()} / {@code getTodayEndStr()} 必须真的返回「今天的起止」，
 * 而不是当前时刻（历史上两者实现相同，都返回 {@code format(new Date())}）。
 */
public class DateUtilTodayStrTest {

    @Test
    public void startAndEndAreDifferentAndAtDayBoundaries() {
        String start = DateUtil.getTodayStartStr();
        String end = DateUtil.getTodayEndStr();

        assertNotEquals("起止字符串不得相同（历史 bug：两者都返回当前时刻）", start, end);
        assertTrue("当天开始应为 00:00:00，实际 " + start, start.endsWith(" 00:00:00"));
        assertTrue("当天结束应为 23:59:59，实际 " + end, end.endsWith(" 23:59:59"));
    }

    @Test
    public void startMatchesTodayStartAndEndMatchesTodayEnd() {
        assertTrue(DateUtil.getTodayStartStr().equals(DateUtil.format(DateUtil.todayStart())));
        assertTrue(DateUtil.getTodayEndStr().equals(DateUtil.format(DateUtil.todayEnd())));
    }
}
