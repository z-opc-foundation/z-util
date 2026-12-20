package com.zifang.util.db.sharding.algorithm;

import com.zifang.util.db.sharding.ShardingException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * RANGE 区间分片算法：按候选目标数字后缀与 [lower, upper) / (lower, upper) 的交集路由。
 * <p>
 * 支持 {@code range-lower} / {@code range-upper}（按后缀区间切库/切表），
 * 例如 ds_0 管 [0,1024)、ds_1 管 [1024,2048)。
 */
public class RangeShardingAlgorithm extends StandardShardingAlgorithm {

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames, ShardingValue shardingValue) {
        List<String> result = new ArrayList<String>();
        if (!shardingValue.isRange()) {
            for (Object value : shardingValue.getValues()) {
                long v = ShardingExpression.parseLong(value);
                for (String name : availableTargetNames) {
                    if (inConfiguredRange(name, v)) {
                        result.add(name);
                    }
                }
            }
            return result;
        }
        for (String name : availableTargetNames) {
            if (overlaps(name, shardingValue)) {
                result.add(name);
            }
        }
        if (result.isEmpty()) {
            throw new ShardingException("RANGE 分片未命中任何目标: " + availableTargetNames + " value=" + shardingValue);
        }
        return result;
    }

    private boolean inConfiguredRange(String targetName, long value) {
        long lower = parseBound(targetName, "range-lower", Long.MIN_VALUE);
        long upper = parseBound(targetName, "range-upper", Long.MAX_VALUE);
        return value >= lower && value < upper;
    }

    private boolean overlaps(String targetName, ShardingValue value) {
        long lower = parseBound(targetName, "range-lower", Long.MIN_VALUE);
        long upper = parseBound(targetName, "range-upper", Long.MAX_VALUE);
        if (value.getLower() != null) {
            long qLower = ShardingExpression.parseLong(value.getLower());
            if (upper <= qLower) {
                return false;
            }
        }
        if (value.getUpper() != null) {
            long qUpper = ShardingExpression.parseLong(value.getUpper());
            if (lower > qUpper) {
                return false;
            }
        }
        return true;
    }

    private long parseBound(String targetName, String key, long defaultValue) {
        if (props != null) {
            String specific = props.getProperty(targetName + "." + key);
            if (specific == null) {
                specific = props.getProperty(key);
            }
            if (specific != null && !specific.trim().isEmpty()) {
                return Long.parseLong(specific.trim());
            }
        }
        return defaultValue;
    }

    @SuppressWarnings("unused")
    private static List<String> single(String s) {
        return Collections.singletonList(s);
    }
}
