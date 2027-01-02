package com.zifang.util.core.time.cron;

/**
 * cron 方言。
 * <p>
 * 收编前四份实现（z-schedule / z-etl / z-team / z-bot）在「段数」与「周几编号」上是分叉的，
 * 而在「日/周组合语义」上是一致的（两者都受限时取**或**，任一为 {@code *}/{@code ?} 时取**且**）。
 * 所以这里只把真正分叉的两点显式化成方言，而不是逼所有调用方接受同一套编号。
 */
public enum Dialect {

    /**
     * POSIX 5 段：{@code 分 时 日 月 周}。
     * <p>
     * 周几编号 {@code 0=SUN .. 6=SAT}，并兼容 {@code 7=SUN}（常见扩展）。
     */
    POSIX_5,

    /**
     * Quartz 6/7 段：{@code 秒 分 时 日 月 周 [年]}。
     * <p>
     * 周几编号 {@code 1=SUN .. 7=SAT}（与 {@code java.util.Calendar.DAY_OF_WEEK} 一致）；
     * {@code ?} 视作 {@code *}；不支持 {@code L} / {@code W} / {@code #}（解析期直接报错，不静默降级）。
     */
    QUARTZ,

    /**
     * Spring 6 段：{@code 秒 分 时 日 月 周}（无年字段）。
     * <p>
     * 周几编号 {@code 0=SUN .. 6=SAT}，并兼容 {@code 7=SUN}（与 Spring CronExpression 一致）；
     * {@code ?} 仅允许整段出现在日/周字段，视作 {@code *}；不支持 {@code L} / {@code W} / {@code #}。
     */
    SPRING_6
}
