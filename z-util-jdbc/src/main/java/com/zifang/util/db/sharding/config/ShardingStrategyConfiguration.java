package com.zifang.util.db.sharding.config;

import com.zifang.util.db.sharding.algorithm.HintShardingAlgorithm;
import com.zifang.util.db.sharding.algorithm.ShardingAlgorithm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 分片策略配置：标准单列 / 复合多列 / Hint。
 */
public final class ShardingStrategyConfiguration {

    public enum Type {
        NONE, STANDARD, COMPLEX, HINT
    }

    private final Type type;
    private final List<String> shardingColumns = new ArrayList<String>();
    private final ShardingAlgorithm standardAlgorithm;
    private final HintShardingAlgorithm hintAlgorithm;

    private ShardingStrategyConfiguration(Type type, List<String> columns,
                                          ShardingAlgorithm standardAlgorithm,
                                          HintShardingAlgorithm hintAlgorithm) {
        this.type = type;
        if (columns != null) {
            this.shardingColumns.addAll(columns);
        }
        this.standardAlgorithm = standardAlgorithm;
        this.hintAlgorithm = hintAlgorithm;
    }

    public static ShardingStrategyConfiguration none() {
        return new ShardingStrategyConfiguration(Type.NONE, null, null, null);
    }

    public static ShardingStrategyConfiguration standard(String column, ShardingAlgorithm algorithm) {
        if (column == null || column.trim().isEmpty()) {
            throw new IllegalArgumentException("标准分片列不能为空");
        }
        if (algorithm == null) {
            throw new IllegalArgumentException("标准分片算法不能为空");
        }
        return new ShardingStrategyConfiguration(Type.STANDARD, Arrays.asList(column.trim()), algorithm, null);
    }

    public static ShardingStrategyConfiguration complex(ShardingAlgorithm algorithm, String... columns) {
        if (columns == null || columns.length == 0) {
            throw new IllegalArgumentException("复合分片列不能为空");
        }
        if (algorithm == null) {
            throw new IllegalArgumentException("复合分片算法不能为空");
        }
        return new ShardingStrategyConfiguration(Type.COMPLEX, Arrays.asList(columns), algorithm, null);
    }

    public static ShardingStrategyConfiguration hint(HintShardingAlgorithm algorithm) {
        if (algorithm == null) {
            throw new IllegalArgumentException("Hint 分片算法不能为空");
        }
        return new ShardingStrategyConfiguration(Type.HINT, null, null, algorithm);
    }

    public Type getType() {
        return type;
    }

    public List<String> getShardingColumns() {
        return shardingColumns;
    }

    public ShardingAlgorithm getStandardAlgorithm() {
        return standardAlgorithm;
    }

    public HintShardingAlgorithm getHintAlgorithm() {
        return hintAlgorithm;
    }

    public boolean isHint() {
        return type == Type.HINT;
    }

    public boolean isNone() {
        return type == Type.NONE;
    }
}
