package com.zifang.util.distributes.bizno;

import com.zifang.util.distributes.sequence.Sequence;

/**
 * 「前缀 + Base62(雪花 ID)」单号（收编 z-lc 订单号：它自己内嵌了一整套雪花实现）。
 * <p>
 * 与 {@link DateSegmentBizNoGenerator} 的取舍：这里天然跨重启、跨节点不重号，
 * 但单号里没有可读的日期段，长度也随时间变长。需要「按日分段 + 可读」就用前者。
 * <p>
 * 线程安全：{@link Sequence#nextId()} 是 synchronized 的。
 */
public class SnowflakeBizNoGenerator implements BizNoGenerator {

    private final String prefix;
    private final Sequence sequence;

    public SnowflakeBizNoGenerator(String prefix, Sequence sequence) {
        if (sequence == null) {
            throw new IllegalArgumentException("sequence must not be null");
        }
        this.prefix = prefix == null ? "" : prefix;
        this.sequence = sequence;
    }

    public SnowflakeBizNoGenerator(String prefix, long workerId, long datacenterId) {
        this(prefix, new Sequence(workerId, datacenterId));
    }

    @Override
    public String next() {
        return prefix + Base62.encode(sequence.nextId());
    }
}
