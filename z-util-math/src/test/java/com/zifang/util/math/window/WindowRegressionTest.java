package com.zifang.util.math.window;

import com.zifang.util.math.series.Series;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for Rolling/Expanding/EWM pandas semantics.
 */
class WindowRegressionTest {

    @Test
    void testRollingStdUsesDdofOne() {
        Series s = new Series(new double[]{1, 2, 3, 4});
        Series std = new Rolling(s, 3).std();
        assertTrue(Double.isNaN(std.get(0)));
        assertTrue(Double.isNaN(std.get(1)));
        assertEquals(1.0, std.get(2), 1e-9); // std([1,2,3], ddof=1)
        assertEquals(1.0, std.get(3), 1e-9); // std([2,3,4], ddof=1)
    }

    @Test
    void testExpandingStdUsesDdofOne() {
        Series s = new Series(new double[]{1, 2, 3, 4});
        Series std = new Expanding(s).std();
        assertTrue(Double.isNaN(std.get(0)));
        assertEquals(Math.sqrt(0.5), std.get(1), 1e-9);
        assertEquals(1.0, std.get(2), 1e-9);
        assertEquals(Math.sqrt(5.0 / 3.0), std.get(3), 1e-9);
    }

    @Test
    void testRollingCenterOddWindow() {
        Series s = new Series(new double[]{1, 2, 3, 4, 5});
        Series mean = new Rolling(s, 3, 3, true).mean();
        assertTrue(Double.isNaN(mean.get(0)));
        assertEquals(2.0, mean.get(1), 1e-9);
        assertEquals(3.0, mean.get(2), 1e-9);
        assertEquals(4.0, mean.get(3), 1e-9);
        assertTrue(Double.isNaN(mean.get(4)));
    }

    @Test
    void testRollingEvenCenterDoesNotUseWindowPlusOnePoints() {
        Series s = new Series(new double[]{1, 2, 3, 4, 5});
        // min_periods=1 to expose window sizes through count()
        Series count = new Rolling(s, 2, 1, true).count();
        for (int i = 0; i < 5; i++) {
            assertTrue(count.get(i) <= 2.0, "even center window must not contain window+1 points at " + i);
            assertTrue(count.get(i) >= 1.0);
        }
    }

    @Test
    void testRollingInvalidWindowRejected() {
        Series s = new Series(new double[]{1, 2, 3});
        assertThrows(IllegalArgumentException.class, () -> new Rolling(s, 0));
        assertThrows(IllegalArgumentException.class, () -> new Rolling(s, -1));
    }

    @Test
    void testEwmAdjustTrueAndFalse() {
        Series s = new Series(new double[]{1, 2, 3});
        Series adjTrue = new EWM(s, 0.5, -1, -1, -1, true, false, 0).mean();
        assertEquals(1.0, adjTrue.get(0), 1e-9);
        assertEquals(5.0 / 3.0, adjTrue.get(1), 1e-9);
        assertEquals(17.0 / 7.0, adjTrue.get(2), 1e-9);

        Series adjFalse = new EWM(s, 0.5, -1, -1, -1, false, false, 0).mean();
        assertEquals(1.0, adjFalse.get(0), 1e-9);
        assertEquals(1.5, adjFalse.get(1), 1e-9);
        assertEquals(2.25, adjFalse.get(2), 1e-9);
    }

    @Test
    void testEwmMinPeriods() {
        Series s = new Series(new double[]{1, 2, 3});
        Series res = new EWM(s, 0.5, -1, -1, -1, true, false, 2).mean();
        assertTrue(Double.isNaN(res.get(0)));
        assertEquals(5.0 / 3.0, res.get(1), 1e-9);
        assertEquals(17.0 / 7.0, res.get(2), 1e-9);
    }

    @Test
    void testEwmNaNIgnoreNaNSemantics() {
        Series s = new Series(new double[]{1, Double.NaN, 3});
        Series ignoreFalse = new EWM(s, 0.5, -1, -1, -1, true, false, 0).mean();
        assertEquals(1.0, ignoreFalse.get(0), 1e-9);
        assertTrue(Double.isNaN(ignoreFalse.get(1)));
        assertEquals(3.25 / 1.25, ignoreFalse.get(2), 1e-9);

        Series ignoreTrue = new EWM(s, 0.5, -1, -1, -1, true, true, 0).mean();
        assertEquals(1.0, ignoreTrue.get(0), 1e-9);
        assertTrue(Double.isNaN(ignoreTrue.get(1)));
        assertEquals(3.5 / 1.5, ignoreTrue.get(2), 1e-9);
    }
}
