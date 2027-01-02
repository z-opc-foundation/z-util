package com.zifang.util.visualization.chart;

import java.util.Locale;

final class Svg {

    private Svg() {
    }

    static String esc(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    static double finite(double value) {
        return Double.isFinite(value) ? value : 0.0;
    }

    static String num(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        double rounded = Math.rint(value * 100.0) / 100.0;
        if (rounded == 0.0) {
            return "0";
        }
        String s = String.format(Locale.ROOT, "%.2f", rounded);
        if (s.indexOf('.') >= 0) {
            int end = s.length();
            while (end > 0 && s.charAt(end - 1) == '0') {
                end--;
            }
            if (end > 0 && s.charAt(end - 1) == '.') {
                end--;
            }
            s = s.substring(0, end);
        }
        return s;
    }

    static String tickLabel(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        double abs = Math.abs(value);
        if (abs >= 1_000_000 || (abs > 0 && abs < 0.001)) {
            return String.format(Locale.ROOT, "%.2e", value);
        }
        return num(value);
    }
}
