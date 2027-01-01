package com.zifang.util.core.metrics;

import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * 默认空后端：未接入采集系统时零开销、零分配。
 */
public final class NoopMetricsBackend implements MetricsBackend {

    public static final NoopMetricsBackend INSTANCE = new NoopMetricsBackend();

    private static final Counter NOOP_COUNTER = new Counter() {
        @Override
        public void add(long delta) {
        }

        @Override
        public long count() {
            return 0L;
        }
    };

    private static final Timer NOOP_TIMER = new Timer() {
        @Override
        public void recordNanos(long nanos) {
        }

        @Override
        public long count() {
            return 0L;
        }

        @Override
        public long totalNanos() {
            return 0L;
        }
    };

    private NoopMetricsBackend() {
    }

    @Override
    public String name() {
        return "noop";
    }

    @Override
    public Counter counter(String name, List<MetricTag> tags) {
        return NOOP_COUNTER;
    }

    @Override
    public Timer timer(String name, List<MetricTag> tags) {
        return NOOP_TIMER;
    }

    @Override
    public void gauge(String name, List<MetricTag> tags, DoubleSupplier supplier) {
    }
}
