package com.zifang.util.db.sharding.algorithm;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * HASH_MOD 分片算法：对分片值取 hashCode 后 floorMod。区间不支持，按全库/全表广播处理。
 */
public class HashModShardingAlgorithm extends StandardShardingAlgorithm {

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames, ShardingValue shardingValue) {
        if (shardingValue.isRange()) {
            return new ArrayList<String>(availableTargetNames);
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
