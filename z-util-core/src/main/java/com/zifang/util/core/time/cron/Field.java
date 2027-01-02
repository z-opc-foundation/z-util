package com.zifang.util.core.time.cron;

import java.io.Serializable;
import java.util.Locale;
import java.util.Map;

/**
 * cron 单个字段的解析结果。
 * <p>
 * 支持：{@code *}、{@code ?}（仅 Quartz 方言的日/周字段，等同 {@code *}）、单值、{@code a-b}、
 * {@code a,b,c} 列表、以及任意一段上的 {@code /n} 步长（{@code *}{@code /n}、{@code a-b/n}）。
 * <p>
 * 不支持 {@code L} / {@code W} / {@code #} —— 解析期直接抛错，不做静默降级
 * （收编前 z-schedule 对 {@code #} 也是显式报错，保持同一口径）。
 */
final class Field implements Serializable {

    private static final long serialVersionUID = 1L;

    private final boolean[] allowed;
    private final boolean unlimited;
    private final String raw;

    private Field(boolean[] allowed, boolean unlimited, String raw) {
        this.allowed = allowed;
        this.unlimited = unlimited;
        this.raw = raw;
    }

    boolean isUnlimited() {
        return unlimited;
    }

    boolean allows(int value) {
        return value >= 0 && value < allowed.length && allowed[value];
    }

    String raw() {
        return raw;
    }

    /**
     * @param raw        字段原文
     * @param min        最小值（含）
     * @param max        最大值（含）
     * @param names      名称 → 数值（可为空）
     * @param label      报错用的字段名
     * @param wrapValue  需要回绕的取值（例如 POSIX 周几的 7 → 0）；无则传 -1
     */
    static Field parse(String raw, int min, int max, Map<String, Integer> names, String label, int wrapValue) {
        return parse(raw, min, max, names, label, wrapValue, false);
    }

    /**
     * @param allowQuestion 是否允许整段 {@code ?}（仅 Quartz 的日/周字段为 true；POSIX 一律拒绝）
     */
    static Field parse(String raw, int min, int max, Map<String, Integer> names, String label,
                       int wrapValue, boolean allowQuestion) {
        if (raw == null) {
            throw new IllegalArgumentException(label + " 字段不能为 null");
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(label + " 字段不能为空");
        }
        boolean[] allowed = new boolean[max + 1];
        if ("?".equals(text) && !allowQuestion) {
            throw new IllegalArgumentException(label + " 字段 '?' 仅允许 Quartz 方言的日/周字段: " + raw);
        }
        if ("*".equals(text) || "?".equals(text)) {
            for (int v = min; v <= max; v++) {
                mark(allowed, v, wrapValue);
            }
            return new Field(allowed, true, text);
        }
        if (text.indexOf('?') >= 0) {
            throw new IllegalArgumentException(label + " 字段 '?' 只允许整段使用: " + raw);
        }

        for (String item : text.split(",")) {
            parseItem(item.trim(), allowed, min, max, names, label, wrapValue);
        }
        return new Field(allowed, false, text);
    }

    private static void parseItem(String item, boolean[] allowed, int min, int max,
                                  Map<String, Integer> names, String label, int wrapValue) {
        if (item.isEmpty()) {
            throw new IllegalArgumentException(label + " 字段含空项: " + item);
        }
        int step = 1;
        String range = item;
        int slash = item.indexOf('/');
        boolean stepped = slash >= 0;
        if (slash >= 0) {
            range = item.substring(0, slash);
            String stepText = item.substring(slash + 1);
            try {
                step = Integer.parseInt(stepText.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(label + " 字段步长非法: " + item);
            }
            if (step <= 0) {
                throw new IllegalArgumentException(label + " 字段步长必须 > 0: " + item);
            }
        }

        int from;
        int to;
        if ("*".equals(range) || "?".equals(range)) {
            from = min;
            to = max;
        } else {
            int dash = range.indexOf('-');
            if (dash > 0) {
                from = value(range.substring(0, dash), names, label, item);
                to = value(range.substring(dash + 1), names, label, item);
            } else {
                from = value(range, names, label, item);
                // Quartz 语义: "5/2" 表示从 5 起按步长走到上界，不是只匹配 5
                to = stepped ? max : from;
            }
            if (from < min || from > max || to < min || to > max) {
                throw new IllegalArgumentException(label + " 字段取值越界（允许 " + min + "-" + max + "）: " + item);
            }
            if (from > to) {
                throw new IllegalArgumentException(label + " 字段区间起点大于终点: " + item);
            }
        }
        for (int v = from; v <= to; v += step) {
            mark(allowed, v, wrapValue);
        }
    }

    private static int value(String text, Map<String, Integer> names, String label, String item) {
        String key = text.trim();
        if (names != null) {
            Integer named = names.get(key.toUpperCase(Locale.ROOT));
            if (named != null) {
                return named;
            }
        }
        // 名称没命中才判 L/W/#：否则 JUL（WED 同理）会被误判成不支持的符号
        for (char c : key.toCharArray()) {
            if (c == 'L' || c == 'W' || c == '#') {
                throw new IllegalArgumentException(
                        label + " 字段不支持 '" + c + "'（L/W/# 未实现，解析期直接报错，不静默降级）: " + item);
            }
        }
        try {
            return Integer.parseInt(key);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " 字段取值非法: " + item);
        }
    }

    /**
     * Quartz 星期字段：1=SUN..7=SAT，同时兼容 POSIX 写法 0=SUN。
     * 解析时把 0 别名到 1，后续匹配仍只用 1..7。
     */
    static Field parseQuartzDayOfWeek(String raw, Map<String, Integer> names) {
        Field field = parse(raw, 0, 7, names, "周", -1, true);
        if (field.allowed[0]) {
            field.allowed[1] = true;
        }
        return field;
    }

    /**
     * Spring 星期字段：0=SUN..6=SAT，同时兼容 0/7=SUN。
     * 解析时把 7 别名到 0，后续匹配只用 0..6。
     */
    static Field parseSpringDayOfWeek(String raw, Map<String, Integer> names) {
        Field field = parse(raw, 0, 7, names, "周", -1, true);
        if (field.allowed[7]) {
            field.allowed[0] = true;
        }
        return field;
    }

    private static void mark(boolean[] allowed, int value, int wrapValue) {
        int target = (wrapValue >= 0 && value == wrapValue) ? 0 : value;
        if (target >= 0 && target < allowed.length) {
            allowed[target] = true;
        }
    }
}
