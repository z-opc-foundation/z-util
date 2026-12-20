package com.zifang.util.db.sharding.algorithm;

/**
 * 从物理目标名（{@code t_order_3} / {@code ds_1}）中拆出数字后缀与分隔符前部分。
 */
final class SuffixUtils {

    private SuffixUtils() {
    }

    static String suffix(String targetName) {
        if (targetName == null) {
            return null;
        }
        int idx = targetName.lastIndexOf('_');
        return idx < 0 ? targetName : targetName.substring(idx + 1);
    }

    static Integer numericSuffix(String targetName) {
        String suffix = suffix(targetName);
        if (suffix == null || suffix.isEmpty()) {
            return null;
        }
        for (int i = 0; i < suffix.length(); i++) {
            if (!Character.isDigit(suffix.charAt(i))) {
                return null;
            }
        }
        try {
            return Integer.parseInt(suffix);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String prefix(String targetName) {
        int idx = targetName.lastIndexOf('_');
        return idx < 0 ? targetName : targetName.substring(0, idx);
    }
}
