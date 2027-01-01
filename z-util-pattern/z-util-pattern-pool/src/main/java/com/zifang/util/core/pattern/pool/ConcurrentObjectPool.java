package com.zifang.util.core.pattern.pool;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.LockSupport;

/**
 * 高并发对象池：借鉴 HikariCP ConcurrentBag 思路，使用
 * <ul>
 *   <li>线程本地空闲栈 + CAS 状态抢占作为无锁快路径；</li>
 *   <li>共享条目列表兜底跨线程借用；</li>
 *   <li>{@link SynchronousQueue} 在等待者与归还者之间直接交接，避免锁与轮询；</li>
 *   <li>周期淘汰任务复用工厂的 validateObject 能力。</li>
 * </ul>
 * 与 {@link StackObjectPool} 同属 pattern 模块 pool 能力，性能敏感的连接池优先使用本实现。
 */
public class ConcurrentObjectPool<T> implements EntryObjectPool<T> {

    private static final int THREAD_LOCAL_CAPACITY = 16;

    private static final class EntryStack {
        private Object[] items = new Object[THREAD_LOCAL_CAPACITY];
        private int size;

        boolean isEmpty() {
            return size == 0;
        }

        void push(Object entry) {
            if (size == items.length) {
                Object[] grown = new Object[items.length << 1];
                System.arraycopy(items, 0, grown, 0, items.length);
                items = grown;
            }
            items[size++] = entry;
        }

        Object pop() {
            if (size == 0) {
                return null;
            }
            int index = --size;
            Object entry = items[index];
            items[index] = null;
            return entry;
        }
    }

    private final PooledObjectFactory<T> factory;
    private final PoolConfig config;
    private final int maxTotal;
    private final long maxWaitNanos;
    private final boolean blockWhenExhausted;
    private final boolean testOnBorrow;
    private final int minIdle;
    private final CopyOnWriteArrayList<PooledObject<T>> sharedEntries = new CopyOnWriteArrayList<>();
    private final ThreadLocal<EntryStack> threadLocalEntries =
            ThreadLocal.withInitial(EntryStack::new);
    private final SynchronousQueue<PooledObject<T>> handoffQueue = new SynchronousQueue<>(true);
    private final AtomicInteger waiters = new AtomicInteger();
    private final LongAdder totalWaitNanos = new LongAdder();
    private final LongAdder retiredUseCount = new LongAdder();
    private final Object creationLock = new Object();

    private volatile boolean closed;
    private final ScheduledExecutorService evictionExecutor;
    private final ScheduledFuture<?> evictionFuture;

    public ConcurrentObjectPool(PooledObjectFactory<T> factory) {
        this(factory, new PoolConfig());
    }

    public ConcurrentObjectPool(PooledObjectFactory<T> factory, PoolConfig config) {
        this.factory = factory;
        this.config = config;
        this.maxTotal = config.getMaxTotal();
        long maxWait = config.getMaxWaitMillis();
        this.maxWaitNanos = maxWait > 0 ? TimeUnit.MILLISECONDS.toNanos(maxWait) : -1L;
        this.blockWhenExhausted = config.isBlockWhenExhausted();
        this.testOnBorrow = config.isTestOnBorrow();
        this.minIdle = config.getMinIdle();
        for (int i = 0; i < minIdle; i++) {
            try {
                addEntry();
            } catch (Exception e) {
                break;
            }
        }
        long delay = config.getDurationBetweenEvictionRuns();
        if (delay > 0) {
            this.evictionExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "z-concurrent-pool-evictor");
                t.setDaemon(true);
                return t;
            });
            this.evictionFuture = evictionExecutor.scheduleWithFixedDelay(
                    this::evict, delay, delay, TimeUnit.MILLISECONDS);
        } else {
            this.evictionExecutor = null;
            this.evictionFuture = null;
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public PooledObject<T> borrowEntry() throws Exception {
        if (closed) {
            throw new IllegalStateException("Pool is closed");
        }

        // 1. 线程本地空闲栈（无锁快路径，不取时钟/不算超时）
        EntryStack local = threadLocalEntries.get();
        while (!local.isEmpty()) {
            PooledObject<T> entry = (PooledObject<T>) local.pop();
            if (entry.allocate()) {
                if (acquireValidateAndMark(entry)) {
                    return entry;
                }
                invalidateAllocated(entry);
            }
        }

        long deadline = maxWaitNanos > 0L ? System.nanoTime() + maxWaitNanos : 0L;

        while (true) {
            if (closed) {
                throw new IllegalStateException("Pool is closed");
            }

            // 2. 共享列表扫描（CAS 抢占）
            for (PooledObject<T> entry : sharedEntries) {
                if (entry.allocate()) {
                    if (acquireValidateAndMark(entry)) {
                        return entry;
                    }
                    invalidateAllocated(entry);
                }
            }

            // 3. 还有容量则创建新对象
            PooledObject<T> created = tryCreateEntry();
            if (created != null) {
                if (created.allocate()) {
                    if (acquireValidateAndMark(created)) {
                        return created;
                    }
                    invalidateAllocated(created);
                }
            }

            // 4. 等待归还者交接或超时
            if (!blockWhenExhausted) {
                throw new NoSuchElementException("Pool exhausted");
            }
            long remaining;
            if (deadline == 0L) {
                remaining = Long.MAX_VALUE;
            } else {
                remaining = deadline - System.nanoTime();
                if (remaining <= 0L) {
                    if (!hasIdleEntry()) {
                        throw new NoSuchElementException("Timeout waiting for object");
                    }
                    deadline = System.nanoTime() + maxWaitNanos;
                    continue;
                }
            }
            waiters.incrementAndGet();
            long waitStart = System.nanoTime();
            try {
                PooledObject<T> handed;
                if (remaining == Long.MAX_VALUE) {
                    handed = handoffQueue.take();
                } else {
                    handed = handoffQueue.poll(remaining, TimeUnit.NANOSECONDS);
                    if (handed == null) {
                        if (!hasIdleEntry()) {
                            throw new NoSuchElementException("Timeout waiting for object");
                        }
                        deadline = System.nanoTime() + maxWaitNanos;
                        continue;
                    }
                }
                if (handed.allocate()) {
                    if (acquireValidateAndMark(handed)) {
                        return handed;
                    }
                    invalidateAllocated(handed);
                }
            } finally {
                waiters.decrementAndGet();
                totalWaitNanos.add(System.nanoTime() - waitStart);
            }
        }
    }

    private boolean hasIdleEntry() {
        for (PooledObject<T> entry : sharedEntries) {
            if (entry.getState() == PooledObjectState.IDLE) {
                return true;
            }
        }
        return false;
    }

    private boolean acquireValidateAndMark(PooledObject<T> entry) {
        if (testOnBorrow && !factory.validateObject(entry)) {
            return false;
        }
        entry.recordBorrow();
        return true;
    }

    private PooledObject<T> tryCreateEntry() {
        synchronized (creationLock) {
            if (closed || sharedEntries.size() >= maxTotal) {
                return null;
            }
            PooledObject<T> entry = factory.makeObject();
            if (entry != null) {
                sharedEntries.add(entry);
            }
            return entry;
        }
    }

    /**
     * 创建新条目并放入共享列表（模式--StackObjectPool.addObject）。若已达 maxTotal 则不创建。
     */
    @Override
    public void addEntry() throws Exception {
        synchronized (creationLock) {
            if (closed) {
                throw new IllegalStateException("Pool is closed");
            }
            if (sharedEntries.size() >= maxTotal) {
                return;
            }
            PooledObject<T> entry = factory.makeObject();
            if (entry != null) {
                sharedEntries.add(entry);
            }
        }
    }

    @Override
    public void returnEntry(PooledObject<T> entry) throws Exception {
        if (entry == null) {
            return;
        }
        if (closed) {
            invalidateEntry(entry);
            return;
        }
        entry.returnObject();
        if (waiters.get() > 0) {
            for (int i = 0; ; i++) {
                if (entry.getState() != PooledObjectState.IDLE) {
                    return;
                }
                if (handoffQueue.offer(entry)) {
                    return;
                }
                if (waiters.get() == 0) {
                    break;
                }
                if ((i & 0xff) == 0xff) {
                    LockSupport.parkNanos(10_000L);
                } else {
                    Thread.yield();
                }
            }
        }
        EntryStack local = threadLocalEntries.get();
        if (local.size < THREAD_LOCAL_CAPACITY && entry.getState() == PooledObjectState.IDLE) {
            local.push(entry);
        }
    }

    @Override
    public void invalidateEntry(PooledObject<T> entry) throws Exception {
        if (entry == null) {
            return;
        }
        if (entry.getState() == PooledObjectState.INVALID) {
            return;
        }
        entry.invalidate();
        removeAndDestroy(entry);
    }

    private void invalidateAllocated(PooledObject<T> entry) {
        entry.invalidate();
        removeAndDestroy(entry);
    }

    private void removeAndDestroy(PooledObject<T> entry) {
        if (sharedEntries.remove(entry)) {
            retiredUseCount.add(entry.getUseCount());
            factory.destroyObject(entry);
        }
    }

    @Override
    public T borrowObject() throws Exception {
        return borrowEntry().getObject();
    }

    @Override
    public void returnObject(T obj) throws Exception {
        if (obj == null) {
            return;
        }
        for (PooledObject<T> entry : sharedEntries) {
            if (entry.getObject() == obj) {
                returnEntry(entry);
                return;
            }
        }
    }

    @Override
    public void invalidateObject(T obj) throws Exception {
        if (obj == null) {
            return;
        }
        for (PooledObject<T> entry : sharedEntries) {
            if (entry.getObject() == obj) {
                invalidateEntry(entry);
                return;
            }
        }
    }

    @Override
    public void clear() {
        for (PooledObject<T> entry : snapshotEntries()) {
            if (entry.allocate()) {
                invalidateAllocated(entry);
            }
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (evictionFuture != null) {
            evictionFuture.cancel(false);
            evictionExecutor.shutdownNow();
        }
        for (PooledObject<T> entry : new ArrayList<>(sharedEntries)) {
            if (entry.getState() == PooledObjectState.INVALID) {
                continue;
            }
            entry.invalidate();
            removeAndDestroy(entry);
        }
    }

    @Override
    public int getNumActive() {
        int count = 0;
        for (PooledObject<T> entry : sharedEntries) {
            PooledObjectState state = entry.getState();
            if (state == PooledObjectState.ALLOCATED || state == PooledObjectState.RETURNING) {
                count++;
            }
        }
        return count;
    }

    @Override
    public int getNumIdle() {
        int count = 0;
        for (PooledObject<T> entry : sharedEntries) {
            if (entry.getState() == PooledObjectState.IDLE) {
                count++;
            }
        }
        return count;
    }

    public int getNumTotal() {
        return sharedEntries.size();
    }

    /**
     * 当前阻塞等待归还对象的线程数。
     */
    public int getNumWaiters() {
        return waiters.get();
    }

    /**
     * 线程阻塞等待对象交接的累计耗时（毫秒）。
     */
    public long getTotalWaitMillis() {
        return totalWaitNanos.sum() / 1_000_000L;
    }

    /**
     * 已完成归还的次数（按条目使用计数聚合，避免热门归还路径上的原子计数争用）。
     */
    public long getCompletedReturns() {
        long total = retiredUseCount.sum();
        for (PooledObject<T> entry : sharedEntries) {
            total += entry.getUseCount();
        }
        return total;
    }

    @Override
    public PoolConfig getConfig() {
        return config;
    }

    @Override
    public List<PooledObject<T>> snapshotEntries() {
        return new ArrayList<>(sharedEntries);
    }

    /**
     * 周期淘汰：依据工厂 validateObject 判定过期/损坏条目并销毁，随后补齐 minIdle。
     */
    void evict() {
        try {
            if (closed) {
                return;
            }
            for (PooledObject<T> entry : snapshotEntries()) {
                if (entry.getState() == PooledObjectState.IDLE && entry.startEvictionTest()) {
                    boolean evictable = true;
                    if (config.isTestWhileIdle()) {
                        try {
                            evictable = factory.validateObject(entry);
                        } catch (Exception e) {
                            evictable = false;
                        }
                    }
                    entry.endEvictionTest(evictable);
                    if (!evictable) {
                        removeAndDestroy(entry);
                    }
                }
            }
            while (!closed && sharedEntries.size() < minIdle && sharedEntries.size() < maxTotal) {
                try {
                    addEntry();
                } catch (Exception e) {
                    break;
                }
            }
        } catch (Exception e) {
            // 淘汰任务不能影响池主流程，记录异常便于定位
            java.util.logging.Logger.getLogger(ConcurrentObjectPool.class.getName())
                    .log(java.util.logging.Level.WARNING, "Pool eviction task failed", e);
        }
    }
}
