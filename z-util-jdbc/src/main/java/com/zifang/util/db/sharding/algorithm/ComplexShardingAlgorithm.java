package com.zifang.util.db.sharding.algorithm;

import com.zifang.util.db.sharding.ShardingException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * COMPLEX 复合分片算法：多分片列组合路由，按各列取值在候选目标上的 MOD 交集（并集组合）。
 * <p>
 * 配置 {@code columns=user_id,order_id} 时要求多列同时命中同一目标；
 * 任一列缺失时退化为按其余列路由。
 */
public class ComplexShardingAlgorithm extends StandardShardingAlgorithm {

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames, ShardingValue shardingValue) {
        if (shardingValue.isRange() || shardingValue.getColumns() == null) {
            return new ArrayList<String>(availableTargetNames);
        }
        List<Set<String>> perColumn = new ArrayList<Set<String>>();
        for (String column : shardingValue.getColumns().keySet()) {
            List<Object> values = shardingValue.valuesOf(column);
            if (values == null || values.isEmpty()) {
                continue;
            }
            Set<String> hit = new LinkedHashSet<String>();
            for (Object value : values) {
                long mod = resolveMod(availableTargetNames);
                long hash = value == null ? 0 : (value instanceof Number
                        ? ((Number) value).longValue() : value.hashCode());
                String target = pick(availableTargetNames, Math.abs(hash) % mod);
                hit.add(target);
            }
            perColumn.add(hit);
        }
        if (perColumn.isEmpty()) {
            throw new ShardingException("COMPLEX 算法未提供任何分片列取值");
        }
        Set<String> result = new LinkedHashSet<String>(perColumn.get(0));
        for (int i = 1; i < perColumn.size(); i++) {
            result.retainAll(perColumn.get(i));
        }
        if (result.isEmpty()) {
            // 多列无法同时命中一个目标时，取并集保证不丢数据（分片键不一致的兜底查询）
            for (Set<String> hit : perColumn) {
                result.addAll(hit);
            }
        }
        return new ArrayList<String>(result);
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
        throw new ShardingException("COMPLEX 分片找不到后缀 " + index + " 的目标: " + names);
    }
}
