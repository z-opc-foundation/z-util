package com.zifang.util.core.metrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.DoubleSupplier;

/**
 * 进程内轻量实现：计数器/耗时统计用 LongAdder 累加，便于测试与单机诊断；
 * 不做采集、持久化与告警。
 */
public final class SimpleMetricsBackend implements MetricsBackend {

    private final Map<Key, SimpleCounter> counters = new ConcurrentHashMap<>();
    private final Map<Key, SimpleTimer> timers = new ConcurrentHashMap<>();
    private final Map<Key, DoubleSupplier> gauges = new ConcurrentHashMap<>();

    @Override
    public String name() {
        return "simple";
    }

    @Override
    public Counter counter(String name, List<MetricTag> tags) {
        return counters.computeIfAbsent(Key.of(name, tags), k -> new SimpleCounter());
    }

    @Override
    public Timer timer(String name, List<MetricTag> tags) {
        return timers.computeIfAbsent(Key.of(name, tags), k -> new SimpleTimer());
    }

    @Override
    public void gauge(String name, List<MetricTag> tags, DoubleSupplier supplier) {
        if (supplier == null) {
            throw new IllegalArgumentException("gauge supplier must not be null");
        }
        gauges.put(Key.of(name, tags), supplier);
    }

    /** 读取注册的 gauge 当前值；未注册返回 null。 */
    public Double gaugeValue(String name, List<MetricTag> tags) {
        DoubleSupplier supplier = gauges.get(Key.of(name, tags));
        return supplier == null ? null : supplier.getAsDouble();
    }

    /** 清空所有已登记指标。 */
    public void clear() {
        counters.clear();
        timers.clear();
        gauges.clear();
    }

    private static final class Key {
        private final String name;
        private final List<MetricTag> tags;

        private Key(String name, List<MetricTag> tags) {
            this.name = name;
            this.tags = tags;
        }

        static Key of(String name, List<MetricTag> tags) {
            if (name == null || name.isEmpty()) {
                throw new IllegalArgumentException("metric name must not be empty");
            }
            List<MetricTag> copy = tags == null ? Collections.<MetricTag>emptyList() : new ArrayList<>(tags);
            for (MetricTag t : copy) {
                if (t == null) {
                    throw new IllegalArgumentException("metric tag must not be null");
                }
            }
            copy.sort(Comparator.comparing(MetricTag::getKey).thenComparing(MetricTag::getValue));
            return new Key(name, Collections.unmodifiableList(copy));
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key)) return false;
            Key that = (Key) o;
            return name.equals(that.name) && tags.equals(that.tags);
        }

        @Override
        public int hashCode() {
            return 31 * name.hashCode() + tags.hashCode();
        }
    }

    private static final class SimpleCounter implements Counter {
        private final LongAdder value = new LongAdder();

        @Override
        public void add(long delta) {
            if (delta > 0) {
                value.add(delta);
            }
        }

        @Override
        public long count() {
            return value.sum();
        }
    }

    private static final class SimpleTimer implements Timer {
        private final LongAdder count = new LongAdder();
        private final LongAdder nanos = new LongAdder();

        @Override
        public void recordNanos(long n) {
            count.increment();
            if (n > 0) {
                nanos.add(n);
            }
        }

        @Override
        public long count() {
            return count.sum();
        }

        @Override
        public long totalNanos() {
            return nanos.sum();
        }
    }
}
