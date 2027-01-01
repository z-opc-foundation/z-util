package com.zifang.util.core.metrics;

import java.util.Objects;

/**
 * 指标标签（key=value），不可变、可作为 Map 键参与相等比较。
 */
public final class MetricTag {

    private final String key;
    private final String value;

    private MetricTag(String key, String value) {
        this.key = key;
        this.value = value;
    }

    public static MetricTag of(String key, String value) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("metric tag key must not be empty");
        }
        return new MetricTag(key, value == null ? "" : value);
    }

    public String getKey() {
        return key;
    }

    public String getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MetricTag)) return false;
        MetricTag that = (MetricTag) o;
        return key.equals(that.key) && value.equals(that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, value);
    }

    @Override
    public String toString() {
        return key + "=" + value;
    }
}
