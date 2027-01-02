package com.zifang.util.db.sharding.keygen;

import com.zifang.util.db.sequence.SnowflakeSequence;

/**
 * Snowflake 主键生成器：复用 {@link SnowflakeSequence}（41bit 时间 + 10bit 节点 + 12bit 序列）。
 */
public class SnowflakeKeyGenerator implements KeyGenerator {

    private final SnowflakeSequence sequence;

    public SnowflakeKeyGenerator(long nodeId) {
        this.sequence = new SnowflakeSequence(nodeId);
    }

    public SnowflakeKeyGenerator(SnowflakeSequence sequence) {
        if (sequence == null) {
            throw new IllegalArgumentException("sequence 不能为空");
        }
        this.sequence = sequence;
    }

    @Override
    public Object generateKey(String logicTable, String column) {
        return sequence.next();
    }

    public SnowflakeSequence sequence() {
        return sequence;
    }
}
