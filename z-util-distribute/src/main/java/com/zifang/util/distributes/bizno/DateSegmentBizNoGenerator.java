package com.zifang.util.distributes.bizno;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 「前缀 + 日期段 + 定长序号」单号（收编 z-biz 合同号 {@code C+yyyyMMdd+4 位}、z-wf 流程实例号）。
 * <p>
 * 形如 {@code C202612050001}：可读、可按日分段、便于人工核对。
 * <p>
 * 序号来自注入的 {@link SequenceProvider}：默认的 {@link InMemorySequenceProvider} 只保证
 * **进程内**不重；需要跨重启不重号就换落库实现（DB 水位 + 唯一索引兜底），
 * 或改用 {@link SnowflakeBizNoGenerator}。
 * <p>
 * 补零宽度只保证「至少这么宽」：序号超出宽度时**不截断**（z-wf 的原话：补零是正确性问题，
 * 不是美观问题）。
 * <p>
 * 线程安全：依赖注入的 provider；自身无状态。
 */
public class DateSegmentBizNoGenerator implements BizNoGenerator {

    private final String prefix;
    private final DateTimeFormatter formatter;
    private final int width;
    private final SequenceProvider provider;
    private final Clock clock;
    private final ZoneId zone;

    public DateSegmentBizNoGenerator(String prefix, String datePattern, int width, SequenceProvider provider) {
        this(prefix, datePattern, width, provider, Clock.systemDefaultZone(), ZoneId.systemDefault());
    }

    /**
     * @param prefix      单号前缀（可为 null/空）
     * @param datePattern 日期段格式（{@link DateTimeFormatter} 口径，如 {@code yyyyMMdd}）
     * @param width       序号补零宽度（>= 1）
     * @param provider    序号来源
     * @param clock       时钟（注入后测试可确定性跨日）
     * @param zone        取日期用的时区
     */
    public DateSegmentBizNoGenerator(String prefix, String datePattern, int width, SequenceProvider provider,
                                     Clock clock, ZoneId zone) {
        if (datePattern == null || datePattern.isEmpty()) {
            throw new IllegalArgumentException("datePattern must not be empty");
        }
        if (width < 1) {
            throw new IllegalArgumentException("width must be >= 1");
        }
        if (provider == null) {
            throw new IllegalArgumentException("provider must not be null");
        }
        if (clock == null || zone == null) {
            throw new IllegalArgumentException("clock/zone must not be null");
        }
        this.prefix = prefix == null ? "" : prefix;
        this.formatter = DateTimeFormatter.ofPattern(datePattern);
        this.width = width;
        this.provider = provider;
        this.clock = clock;
        this.zone = zone;
    }

    @Override
    public String next() {
        String date = LocalDate.now(clock.withZone(zone)).format(formatter);
        long sequence = provider.next(prefix + date);
        return prefix + date + pad(sequence);
    }

    private String pad(long sequence) {
        String digits = Long.toString(sequence);
        if (digits.length() >= width) {
            return digits;
        }
        StringBuilder padded = new StringBuilder(width);
        for (int i = digits.length(); i < width; i++) {
            padded.append('0');
        }
        return padded.append(digits).toString();
    }
}
