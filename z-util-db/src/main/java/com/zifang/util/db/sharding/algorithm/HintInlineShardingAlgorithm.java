package com.zifang.util.db.sharding.algorithm;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Hint 分片算法：{@link HintManager} 压入的值与候选目标后缀精确匹配。
 */
public class HintInlineShardingAlgorithm implements HintShardingAlgorithm {

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames, List<Object> hintValues) {
        List<String> result = new ArrayList<String>();
        if (hintValues != null) {
            for (Object v : hintValues) {
                String want = String.valueOf(v);
                for (String name : availableTargetNames) {
                    if (name.equals(want) || want.equals(SuffixUtils.suffix(name))) {
                        if (!result.contains(name)) {
                            result.add(name);
                        }
                    }
                }
            }
        }
        if (result.isEmpty()) {
            result.addAll(availableTargetNames);
        }
        return result;
    }
}
