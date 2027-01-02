package com.zifang.util.db.sharding.algorithm;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * HASH_MOD 分片算法：对分片值取 hashCode 后 floorMod。
 * <p>
 * 区间查询：当上下界均为整数值且跨度可控时枚举范围内值并映射到多个目标分片；
 * 无界/非整型/跨度过大时保守广播到全部可用目标。
 */
public class HashModShardingAlgorithm extends StandardShardingAlgorithm {

    private static final long MAX_RANGE_ENUMERATION = 100_000L;

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames, ShardingValue shardingValue) {
        if (shardingValue.isRange()) {
            return rangeSharding(availableTargetNames, shardingValue);
        }
        long mod = resolveMod(availableTargetNames);
        List<String> result = new ArrayList<String>();
        for (Object value : shardingValue.getValues()) {
            long hash = value == null ? 0 : value.hashCode();
            String target = pick(availableTargetNames, Math.floorMod(hash, mod));
            if (!result.contains(target)) {
                result.add(target);
            }
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("HASH_MOD 分片未命中目标: " + availableTargetNames);
        }
        return result;
    }

    private Collection<String> rangeSharding(Collection<String> availableTargetNames, ShardingValue shardingValue) {
        List<String> all = new ArrayList<String>(availableTargetNames);
        Object lower = shardingValue.getLower();
        Object upper = shardingValue.getUpper();
        if (all.isEmpty() || lower == null || upper == null) {
            return all;
        }
        Long lo = asLong(lower);
        Long hi = asLong(upper);
        if (lo == null || hi == null) {
            return all;
        }
        long start = lo;
        long end = hi;
        if (!shardingValue.isLowerInclusive()) {
            if (start == Long.MAX_VALUE) {
                return all;
            }
            start++;
        }
        if (!shardingValue.isUpperInclusive()) {
            if (end == Long.MIN_VALUE) {
                return all;
            }
            end--;
        }
        if (start > end) {
            return all;
        }
        long span;
        try {
            span = Math.subtractExact(end, start);
        } catch (ArithmeticException e) {
            return all;
        }
        if (span > MAX_RANGE_ENUMERATION) {
            return all;
        }
        long mod = resolveMod(all);
        List<String> result = new ArrayList<String>();
        for (long v = start; ; v++) {
            long hash = Long.valueOf(v).hashCode();
            String target = pick(all, Math.floorMod(hash, mod));
            if (!result.contains(target)) {
                result.add(target);
            }
            if (v == end) {
                break;
            }
        }
        return result.isEmpty() ? all : result;
    }

    private static Long asLong(Object value) {
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return ((Number) value).longValue();
        }
        if (value instanceof java.math.BigInteger) {
            java.math.BigInteger bi = (java.math.BigInteger) value;
            try {
                return bi.longValueExact();
            } catch (ArithmeticException e) {
                return null;
            }
        }
        if (value instanceof java.math.BigDecimal) {
            try {
                return ((java.math.BigDecimal) value).longValueExact();
            } catch (ArithmeticException e) {
                return null;
            }
        }
        return null;
    }

    private long resolveMod(Collection<String> names) {
        long max = -1;
        for (String name : names) {
            Integer suffix = SuffixUtils.numericSuffix(name);
            if (suffix != null && suffix > max) {
                max = suffix;
            }
        }
        return max < 0 ? names.size() : max + 1;
    }

    private String pick(Collection<String> names, long index) {
        String want = String.valueOf(index);
        for (String name : names) {
            if (want.equals(SuffixUtils.suffix(name))) {
                return name;
            }
        }
        throw new IllegalArgumentException("HASH_MOD 分片找不到后缀 " + index + " 的目标: " + names);
    }
}
