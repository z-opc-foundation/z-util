package com.zifang.util.db.sharding.algorithm;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * MOD 取模分片算法：按候选目标名中的数字后缀（{@code _0 .. _N-1}）取模路由。
 * <p>
 * 适用于分表（{@code t_order_0..t_order_3}）与分库（{@code ds_0..ds_1}）。
 */
public class ModShardingAlgorithm extends StandardShardingAlgorithm {

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames, ShardingValue shardingValue) {
        if (shardingValue.isRange()) {
            // 区间条件无法用取模反推目标，保守路由到全部候选目标
            return new ArrayList<String>(availableTargetNames);
        }
        List<String> result = new ArrayList<String>();
        for (Object value : shardingValue.getValues()) {
            long operand = ShardingExpression.parseLong(value);
            if (operand < 0) {
                operand = Math.abs(operand);
            }
            long mod = resolveMod(availableTargetNames);
            if (mod <= 0) {
                throw new IllegalArgumentException("MOD 分片候选目标为空");
            }
            String target = pick(availableTargetNames, operand % mod);
            if (!result.contains(target)) {
                result.add(target);
            }
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("MOD 分片未命中目标: " + availableTargetNames);
        }
        return result;
    }

    protected long resolveMod(Collection<String> names) {
        long max = -1;
        for (String name : names) {
            Integer suffix = SuffixUtils.numericSuffix(name);
            if (suffix != null && suffix > max) {
                max = suffix;
            }
        }
        return max < 0 ? names.size() : max + 1;
    }

    protected String pick(Collection<String> names, long index) {
        String want = String.valueOf(index);
        for (String name : names) {
            if (want.equals(SuffixUtils.suffix(name))) {
                return name;
            }
        }
        throw new IllegalArgumentException("MOD 分片找不到后缀 " + index + " 的目标: " + names);
    }

    @SuppressWarnings("unused")
    private static List<String> single(String s) {
        return Collections.singletonList(s);
    }
}
