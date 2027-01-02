package com.zifang.util.core.time.cron;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * cron 收编的正反两侧：两种方言各自算对、日/周「或」语义成立、
 * 永不匹配的表达式必须返回空（不是死循环也不是抛异常）、非法输入必须报错。
 */
public class CronExpressionTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 2026-12-05 是星期六。 */
    private static final ZonedDateTime BASE =
            ZonedDateTime.of(2026, 12, 5, 10, 7, 30, 0, ZONE);

    private static ZonedDateTime at(int y, int m, int d, int h, int mi, int s) {
        return ZonedDateTime.of(y, m, d, h, mi, s, 0, ZONE);
    }

    // ---------------- POSIX 5 段 ----------------

    @Test
    public void posixEveryFiveMinutes() {
        assertEquals(at(2026, 12, 5, 10, 10, 0),
                CronExpression.parsePosix("*/5 * * * *").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void posixDailyAtNine() {
        assertEquals(at(2026, 12, 6, 9, 0, 0),
                CronExpression.parsePosix("0 9 * * *").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void posixDayOfWeekOneIsMonday() {
        assertEquals(at(2026, 12, 7, 9, 0, 0),
                CronExpression.parsePosix("0 9 * * 1").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void posixDayOfWeekSevenWrapsToSunday() {
        assertEquals(
                CronExpression.parsePosix("0 0 * * 0").nextFireAfter(BASE).orElseThrow(AssertionError::new),
                CronExpression.parsePosix("0 0 * * 7").nextFireAfter(BASE).orElseThrow(AssertionError::new));
        assertEquals(at(2026, 12, 6, 0, 0, 0),
                CronExpression.parsePosix("0 0 * * 7").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void posixDayAndWeekBothLimitedMeansOr() {
        // 15 号 或 周一 —— 两者都受限取或：下一个是 12-07（周一），不是 12-15
        assertEquals(at(2026, 12, 7, 0, 0, 0),
                CronExpression.parsePosix("0 0 15 * 1").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void posixMonthNamesSupported() {
        assertEquals(at(2027, 1, 1, 0, 0, 0),
                CronExpression.parsePosix("0 0 1 JAN *").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void posixNamesContainingLAndWAreNotRejected() {
        // JUL 含 L、WED 含 W：不能被「不支持 L/W/#」的判据误杀
        CronExpression cron = CronExpression.parsePosix("0 0 * JUL WED");
        ZonedDateTime next = cron.nextFireAfter(BASE).orElseThrow(AssertionError::new);
        assertEquals(7, next.getMonthValue());
        assertEquals(java.time.DayOfWeek.WEDNESDAY, next.getDayOfWeek());
    }

    @Test
    public void startValueWithStepRunsToFieldMax() {
        CronExpression cron = CronExpression.parsePosix("5/10 * * * *");
        assertTrue(cron.matches(at(2026, 12, 5, 10, 5, 0)));
        assertTrue(cron.matches(at(2026, 12, 5, 10, 15, 0)));
        assertTrue(cron.matches(at(2026, 12, 5, 10, 55, 0)));
        assertFalse(cron.matches(at(2026, 12, 5, 10, 10, 0)));

        CronExpression quartz = CronExpression.parseQuartz("0/15 * * * * ?");
        assertTrue(quartz.matches(at(2026, 12, 5, 10, 0, 0)));
        assertTrue(quartz.matches(at(2026, 12, 5, 10, 0, 45)));
        assertFalse(quartz.matches(at(2026, 12, 5, 10, 0, 10)));
    }

    @Test
    public void posixRangeWithStep() {
        CronExpression cron = CronExpression.parsePosix("0-30/10 * * * *");
        assertTrue(cron.matches(at(2026, 12, 5, 10, 10, 0)));
        assertTrue(cron.matches(at(2026, 12, 5, 10, 30, 0)));
        assertFalse(cron.matches(at(2026, 12, 5, 10, 5, 0)));
        assertFalse(cron.matches(at(2026, 12, 5, 10, 40, 0)));
    }

    // ---------------- Quartz 6/7 段 ----------------

    @Test
    public void quartzDailyNoon() {
        assertEquals(at(2026, 12, 5, 12, 0, 0),
                CronExpression.parseQuartz("0 0 12 * * ?").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void quartzWeekdayRange() {
        assertEquals(at(2026, 12, 7, 10, 15, 0),
                CronExpression.parseQuartz("0 15 10 ? * MON-FRI").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void quartzYearFieldRestricts() {
        assertEquals(at(2027, 1, 1, 0, 0, 0),
                CronExpression.parseQuartz("0 0 0 1 1 ? 2027").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void quartzSecondsField() {
        assertEquals(at(2026, 12, 5, 10, 8, 0),
                CronExpression.parseQuartz("*/30 * * * * ?").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void quartzDayOfWeekNumberingIsCalendarStyle() {
        // Quartz 1=SUN：下一个周日是 12-06
        assertEquals(at(2026, 12, 6, 0, 0, 0),
                CronExpression.parseQuartz("0 0 0 ? * 1").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void quartzDayOfWeekZeroAlsoMeansSunday() {
        // 兼容 POSIX 写法：0 与 1 同为周日
        assertEquals(at(2026, 12, 6, 12, 0, 0),
                CronExpression.parseQuartz("0 0 12 ? * 0").nextFireAfter(BASE).orElseThrow(AssertionError::new));
        assertEquals(
                CronExpression.parseQuartz("0 0 12 ? * 0").nextFireAfter(BASE).orElseThrow(AssertionError::new),
                CronExpression.parseQuartz("0 0 12 ? * 1").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void quartzFarYearBeyondFiveYearHorizon() {
        // 原 z-schedule 支持到 2299；不能因为搜索窗口只有 5 年就把远期年份当"无未来时间"
        assertEquals(at(2035, 1, 1, 0, 0, 0),
                CronExpression.parseQuartz("0 0 0 1 1 ? 2035").nextFireAfter(BASE).orElseThrow(AssertionError::new));
        assertEquals(at(2299, 1, 1, 0, 0, 0),
                CronExpression.parseQuartz("0 0 0 1 1 ? 2299").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    // ---------------- 通用语义 ----------------

    @Test
    public void nextFireIsStrictlyAfterInput() {
        ZonedDateTime next = CronExpression.parsePosix("* * * * *").nextFireAfter(BASE).orElseThrow(AssertionError::new);
        assertTrue(next.isAfter(BASE));
        assertEquals(at(2026, 12, 5, 10, 8, 0), next);
    }

    @Test
    public void matchesAgreesWithNextFire() {
        CronExpression cron = CronExpression.parsePosix("0 9 * * *");
        assertFalse(cron.matches(BASE));
        ZonedDateTime next = cron.nextFireAfter(BASE).orElseThrow(AssertionError::new);
        assertTrue(cron.matches(next));
    }

    @Test
    public void neverMatchingExpressionReturnsEmpty() {
        // 2 月 30 日不存在
        assertFalse(CronExpression.parsePosix("0 0 30 2 *").nextFireAfter(BASE).isPresent());
    }

    @Test
    public void dialectAndExpressionAreExposed() {
        CronExpression cron = CronExpression.parse("0 9 * * *", Dialect.POSIX_5);
        assertEquals(Dialect.POSIX_5, cron.dialect());
        assertEquals("0 9 * * *", cron.expression());
    }

    // ---------------- 非法输入必须报错 ----------------

    @Test
    public void wrongFieldCountRejected() {
        try {
            CronExpression.parsePosix("0 9 * *");
            fail("POSIX 必须是 5 段");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            CronExpression.parseQuartz("0 9 * * *");
            fail("Quartz 必须是 6/7 段");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
    }

    @Test
    public void outOfRangeValueRejected() {
        try {
            CronExpression.parsePosix("0 99 * * *");
            fail("时字段越界必须拒");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            CronExpression.parsePosix("0 9 * * 9");
            fail("周字段越界必须拒");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
    }

    @Test
    public void unsupportedSymbolsRejected() {
        for (String expr : new String[]{"0 0 L * *", "0 0 * * 6#3", "0 0 15W * *"}) {
            try {
                CronExpression.parsePosix(expr);
                fail("不支持的符号必须报错而不是静默降级: " + expr);
            } catch (IllegalArgumentException expected) {
                // 期望
            }
        }
    }

    @Test
    public void blankOrNullRejected() {
        try {
            CronExpression.parse(null, Dialect.POSIX_5);
            fail("null 必须拒");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            CronExpression.parse("   ", Dialect.POSIX_5);
            fail("空串必须拒");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            CronExpression.parse("0 9 * * *", null);
            fail("dialect 为 null 必须拒");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
    }

    @Test
    public void invalidStepRejected() {
        try {
            CronExpression.parsePosix("*/0 * * * *");
            fail("步长必须 > 0");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            CronExpression.parsePosix("*/x * * * *");
            fail("步长必须是数字");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
    }

    @Test
    public void reversedRangeRejected() {
        try {
            CronExpression.parsePosix("30-10 * * * *");
            fail("区间起点大于终点必须拒");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
    }

    @Test
    public void embeddedQuestionMarkRejected() {
        try {
            CronExpression.parseQuartz("0 0 12 1? * *");
            fail("'?' 只能整段出现");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("?"));
        }
    }
    @Test
    public void posixRejectsQuestionMark() {
        for (String expr : new String[]{"? * * * *", "0 ? * * *", "0 0 ? * *", "0 0 * ? *", "0 0 * * ?"}) {
            try {
                CronExpression.parsePosix(expr);
                fail("POSIX 不允许 '?': " + expr);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("?"), expected.getMessage());
            }
        }
    }

    @Test
    public void quartzAllowsQuestionOnlyInDayFields() {
        // 日/周字段（第 4/6 段）允许 '?'
        for (String expr : new String[]{"* * * ? * ?", "* * * * * ?", "0 0 0 ? * *"}) {
            try {
                CronExpression.parseQuartz(expr);
            } catch (IllegalArgumentException e) {
                fail("Quartz 日/周字段应允许 '?': " + expr + " -> " + e.getMessage());
            }
        }
        // 秒/分/时/月字段不允许 '?'
        for (String expr : new String[]{"? * * * * *", "* ? * * * *", "* * ? * * *", "* * * * ? *"}) {
            try {
                CronExpression.parseQuartz(expr);
                fail("Quartz 非日/周字段不允许 '?': " + expr);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("?"), expected.getMessage());
            }
        }
    }


    // ---------------- Spring 6 段 ----------------

    @Test
    public void springNextFireAndQuestionMark() {
        assertEquals(at(2026, 12, 5, 10, 15, 0),
                CronExpression.parseSpring("0 15 10 * * ?").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void springWeekdayRangeAndSevenAsSunday() {
        // 2026-12-05 是周六，MON-FRI 下一个是周一
        assertEquals(at(2026, 12, 7, 9, 0, 0),
                CronExpression.parseSpring("0 0 9 ? * MON-FRI").nextFireAfter(BASE).orElseThrow(AssertionError::new));
        assertEquals(at(2026, 12, 6, 9, 0, 0),
                CronExpression.parseSpring("0 0 9 * * 7").nextFireAfter(BASE).orElseThrow(AssertionError::new));
        assertEquals(at(2026, 12, 6, 9, 0, 0),
                CronExpression.parseSpring("0 0 9 * * 0").nextFireAfter(BASE).orElseThrow(AssertionError::new));
    }

    @Test
    public void springRequiresSixSegments() {
        try {
            CronExpression.parseSpring("*/5 * * * *");
            fail("Spring cron 必须 6 段");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("6"), expected.getMessage());
        }
    }

}
