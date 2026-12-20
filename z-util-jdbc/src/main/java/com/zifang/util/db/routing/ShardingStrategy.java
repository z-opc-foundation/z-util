package com.zifang.util.db.routing;

/**
 * 分片路由策略：把分片键映射为 {@code [0, shardCount)} 内的分片下标。
 */
@FunctionalInterface
public interface ShardingStrategy {

    int shardFor(Object shardKey, int shardCount);

    /**
     * 哈希取模策略：对象为空按 0 处理，结果做 floorMod 保证非负。
     */
    static ShardingStrategy hashMod() {
        return (shardKey, shardCount) -> {
            if (shardCount <= 0) {
                throw new IllegalArgumentException("shardCount 必须为正数: " + shardCount);
            }
            int hash = shardKey == null ? 0 : shardKey.hashCode();
            return Math.floorMod(hash, shardCount);
        };
    }
}
