package com.zifang.util.monitor.chart;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * ChartFormatter 单位换算测试。
 */
public class ChartFormatterTest {

    @Test
    public void durationStepsUsePerUnitFactors() {
        assertEquals("500 ms", ChartFormatter.duration(500));
        assertEquals("5.00 s", ChartFormatter.duration(5_000));
        assertEquals("1.00 min", ChartFormatter.duration(60_000));
        assertEquals("1.00 h", ChartFormatter.duration(3_600_000));
        assertEquals("1.00 d", ChartFormatter.duration(86_400_000));
    }

    @Test
    public void durationNegativeAndBytes() {
        assertEquals("-", ChartFormatter.duration(-1));
        assertEquals("1.00 KB", ChartFormatter.bytes(1024));
    }
}
