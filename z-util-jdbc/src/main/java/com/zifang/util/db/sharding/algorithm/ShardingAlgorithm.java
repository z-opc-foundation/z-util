package com.zifang.util.db.sharding.algorithm;

import java.util.Collection;

/**
 * 分片算法：从候选目标名（数据源名或物理表名）中筛出本次路由命中的目标。
 */
public interface ShardingAlgorithm {

    Collection<String> doSharding(Collection<String> availableTargetNames, ShardingValue shardingValue);

    default String name() {
        return getClass().getSimpleName();
    }
}
