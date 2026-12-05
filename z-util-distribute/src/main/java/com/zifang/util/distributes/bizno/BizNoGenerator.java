package com.zifang.util.distributes.bizno;

/**
 * 业务单号生成器（收编 z-biz 合同号 / z-lc 订单号 / z-wf 流程实例号 / z-trade 订单号四处实现）。
 * <p>
 * z-util-distribute 原本只有裸 ID（Snowflake / Segment / NanoId / UUIDv7），
 * 缺的是「可读、可按日分段、跨重启不重号」这一层口径。
 * <p>
 * 线程安全：由实现保证（本包两个实现都是线程安全的）。
 */
public interface BizNoGenerator {

    /**
     * 生成下一个单号。
     */
    String next();
}
