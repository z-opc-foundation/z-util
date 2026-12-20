package com.zifang.util.db.sharding.config;

import com.zifang.util.db.sharding.keygen.KeyGenerator;

/**
 * 分布式主键生成策略配置：主键列名 + 生成器。
 */
public final class KeyGenerateStrategyConfiguration {

    private final String column;
    private final KeyGenerator keyGenerator;

    public KeyGenerateStrategyConfiguration(String column, KeyGenerator keyGenerator) {
        if (column == null || column.trim().isEmpty()) {
            throw new IllegalArgumentException("主键列不能为空");
        }
        if (keyGenerator == null) {
            throw new IllegalArgumentException("主键生成器不能为空");
        }
        this.column = column.trim();
        this.keyGenerator = keyGenerator;
    }

    public String getColumn() {
        return column;
    }

    public KeyGenerator getKeyGenerator() {
        return keyGenerator;
    }
}
