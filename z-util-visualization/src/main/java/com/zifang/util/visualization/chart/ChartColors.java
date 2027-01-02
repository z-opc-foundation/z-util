package com.zifang.util.visualization.chart;

/**
 * 图表调色板（CSS 十六进制色值，零 AWT 依赖）。
 */
public final class ChartColors {

    public static final String[] PALETTE = {
            "#2563eb", "#dc2626", "#16a34a", "#ca8a04", "#7c3aed",
            "#0891b2", "#ea580c", "#db2777", "#4f46e5", "#059669"
    };

    private ChartColors() {
    }

    public static String getColor(int index) {
        return PALETTE[Math.floorMod(index, PALETTE.length)];
    }
}
