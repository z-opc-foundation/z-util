package com.zifang.util.db.sharding.algorithm;

import com.zifang.util.db.sharding.ShardingException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 分片值：支持单列值/IN/区间，以及多列分片（复杂分片）的列值映射。
 */
public final class ShardingValue {

    private final String column;
    private final List<Object> values;
    private final Object lower;
    private final Object upper;
    private final boolean lowerInclusive;
    private final boolean upperInclusive;
    private final boolean range;
    private final Map<String, List<Object>> columns;

    private ShardingValue(String column, List<Object> values, Object lower, Object upper,
                          boolean lowerInclusive, boolean upperInclusive, boolean range,
                          Map<String, List<Object>> columns) {
        this.column = column;
        this.values = values;
        this.lower = lower;
        this.upper = upper;
        this.lowerInclusive = lowerInclusive;
        this.upperInclusive = upperInclusive;
        this.range = range;
        this.columns = columns;
    }

    public static ShardingValue ofValues(String column, Collection<?> values) {
        List<Object> copy = values == null ? Collections.emptyList() : new ArrayList<Object>(values);
        return new ShardingValue(column, Collections.unmodifiableList(copy), null, null, false, false, false, null);
    }

    public static ShardingValue ofValue(String column, Object value) {
        return ofValues(column, Collections.singletonList(value));
    }

    public static ShardingValue ofRange(String column, Object lower, boolean lowerInclusive,
                                        Object upper, boolean upperInclusive) {
        return new ShardingValue(column, Collections.emptyList(), lower, upper, lowerInclusive, upperInclusive,
                true, null);
    }

    /**
     * 多列分片值：{@code columns} 为该行/该查询涉及的多个分片列取值集合。
     */
    public static ShardingValue ofColumns(Map<String, List<Object>> columns) {
        List<Object> all = new ArrayList<Object>();
        String first = null;
        if (columns != null) {
            for (Map.Entry<String, List<Object>> e : columns.entrySet()) {
                if (first == null) {
                    first = e.getKey();
                }
                if (e.getValue() != null) {
                    all.addAll(e.getValue());
                }
            }
        }
        return new ShardingValue(first, Collections.unmodifiableList(all), null, null, false, false, false,
                columns == null ? Collections.emptyMap() : columns);
    }

    public String getColumn() {
        return column;
    }

    public List<Object> getValues() {
        return values;
    }

    public Object getLower() {
        return lower;
    }

    public Object getUpper() {
        return upper;
    }

    public boolean isLowerInclusive() {
        return lowerInclusive;
    }

    public boolean isUpperInclusive() {
        return upperInclusive;
    }

    public boolean isRange() {
        return range;
    }

    public Map<String, List<Object>> getColumns() {
        return columns;
    }

    public List<Object> valuesOf(String col) {
        if (columns == null) {
            return column != null && column.equalsIgnoreCase(col) ? values : Collections.emptyList();
        }
        for (Map.Entry<String, List<Object>> e : columns.entrySet()) {
            if (e.getKey().equalsIgnoreCase(col)) {
                return e.getValue() == null ? Collections.emptyList() : e.getValue();
            }
        }
        return Collections.emptyList();
    }

    /** 区间无下界且无上界。 */
    public boolean isUnbounded() {
        return range && lower == null && upper == null;
    }

    /** 生成只保留当前列的 ShardingValue，供算法单列判断。 */
    public ShardingValue singleColumn(String col) {
        if (!isRange() && columns != null) {
            List<Object> vals = valuesOf(col);
            return ofValues(col, vals);
        }
        return this;
    }

    public static ShardingException noColumn(String col) {
        return new ShardingException("缺失分片列取值: " + col);
    }
}
