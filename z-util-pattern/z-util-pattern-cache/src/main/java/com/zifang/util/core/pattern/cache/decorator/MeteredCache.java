package com.zifang.util.core.pattern.cache.decorator;

import com.zifang.util.core.pattern.cache.Cache;

import java.util.concurrent.atomic.LongAdder;

/**
 * 指标装饰器：在每次 get/put/remove 上自增计数器，方便 Prometheus / Log 抓取。
 * <p>
 * 用法：
 * <pre>{@code
 *   Cache<K, V> base = ...;
 *   MeteredCache<K, V> metered = new MeteredCache<>(base);
 *   metered.get("k");
 *   metered.meter().getCount();   // 总访问数
 *   metered.meter().hitCount();   // 命中数
 * }</pre>
 */
public class MeteredCache<K, V> extends ForwardingCache<K, V> {

    private final Cache<K, V> delegate;
    private final LongAdder hitCount = new LongAdder();
    private final LongAdder missCount = new LongAdder();
    private final LongAdder putCount = new LongAdder();
    private final LongAdder removeCount = new LongAdder();
    private final LongAdder evictionCount = new LongAdder();
    private final long startNanos = System.nanoTime();

    public MeteredCache(Cache<K, V> delegate) {
        this.delegate = delegate;
    }

    @Override
    protected Cache<K, V> delegate() {
        return delegate;
    }

    @Override
    public V get(K key) {
        V v = delegate.get(key);
        if (v != null || delegate.contains(key)) {
            hitCount.increment();
        } else {
            missCount.increment();
        }
        return v;
    }

    @Override
    public V get(K key, java.util.function.Function<? super K, ? extends V> loader) {
        // 哨兵命中时返回 null 但 key 已在缓存中，应按 hit 计数
        V v;
        try {
            v = delegate.get(key, loader);
        } catch (RuntimeException e) {
            missCount.increment();
            throw e;
        }
        if (v != null || delegate.contains(key)) {
            hitCount.increment();
        } else {
            missCount.increment();
        }
        return v;
    }

    @Override
    public void put(K key, V value) {
        delegate.put(key, value);
        putCount.increment();
    }

    @Override
    public void put(K key, java.util.function.Function<? super K, ? extends V> loader) {
        delegate.put(key, loader);
        putCount.increment();
    }

    @Override
    public boolean remove(K key) {
        boolean removed = delegate.remove(key);
        if (removed) removeCount.increment();
        return removed;
    }

    @Override
    public void clear() {
        // clear 是显式清理，不属于容量驱逐，不计入 evictionCount
        delegate.clear();
    }

    public Meter meter() {
        long baseEvict = delegate.stats() == null ? 0L : delegate.stats().evictionCount();
        long elapsed = System.nanoTime() - startNanos;
        return new Meter(
                hitCount.sum(),
                missCount.sum(),
                putCount.sum(),
                removeCount.sum(),
                evictionCount.sum() + baseEvict,
                elapsed);
    }

    /**
     * 不可变快照。
     */
    public static final class Meter {
        private final long hits, misses, puts, removes, evictions, elapsedNanos;

        Meter(long h, long m, long p, long r, long e, long en) {
            this.hits = h;
            this.misses = m;
            this.puts = p;
            this.removes = r;
            this.evictions = e;
            this.elapsedNanos = en;
        }

        public long getCount() {
            return hits + misses;
        }

        public long hitCount() {
            return hits;
        }

        public long missCount() {
            return misses;
        }

        public long putCount() {
            return puts;
        }

        public long removeCount() {
            return removes;
        }

        public long evictionCount() {
            return evictions;
        }

        public double hitRate() {
            long t = getCount();
            return t == 0 ? 0.0 : (double) hits / t;
        }

        public long elapsedNanos() {
            return elapsedNanos;
        }
    }
}
