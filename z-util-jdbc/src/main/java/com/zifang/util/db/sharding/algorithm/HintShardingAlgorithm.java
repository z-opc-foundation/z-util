package com.zifang.util.db.sharding.algorithm;

import java.util.Collection;
import java.util.List;

/**
 * Hint 分片算法：按 {@link HintManager} 压入的线程级强制值选目标。
 */
@FunctionalInterface
public interface HintShardingAlgorithm {

    Collection<String> doSharding(Collection<String> availableTargetNames, List<Object> hintValues);
}
