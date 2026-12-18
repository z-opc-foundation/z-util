package com.zifang.util.core.pattern.pool;

import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;

/**
 * 池化对象包装器
 * <p>
 * 封装被池化的对象及其元数据
 *
 * @param <T> 对象类型
 */
public class PooledObject<T> {

    private static final PooledObjectState[] STATES = PooledObjectState.values();
    private static final AtomicIntegerFieldUpdater<PooledObject> STATE_UPDATER =
            AtomicIntegerFieldUpdater.newUpdater(PooledObject.class, "state");

    private static final int IDLE = PooledObjectState.IDLE.ordinal();
    private static final int ALLOCATED = PooledObjectState.ALLOCATED.ordinal();
    private static final int EVICTION = PooledObjectState.EVICTION.ordinal();
    private static final int INVALID = PooledObjectState.INVALID.ordinal();

    private final T object;
    private volatile int state = IDLE;
    private final long createTime;
    private long lastBorrowTime;
    private long lastReturnTime;
    private long borrowCount;
    private long useCount;

    /**
     * PooledObject方法。
     * * @param object T类型参数
     */
    public PooledObject(T object) {
        this.object = object;
        this.createTime = System.currentTimeMillis();
        this.lastBorrowTime = createTime;
        this.lastReturnTime = createTime;
        this.borrowCount = 0L;
        this.useCount = 0L;
    }

    /**
     * 获取原始对象
     */
    public T getObject() {
        return object;
    }

    /**
     * 获取创建时间
     */
    public long getCreateTime() {
        return createTime;
    }

    /**
     * 获取最后借用时间
     */
    public long getLastBorrowTime() {
        return lastBorrowTime;
    }

    /**
     * 获取最后归还时间
     */
    public long getLastReturnTime() {
        return lastReturnTime;
    }

    /**
     * 获取借用次数
     */
    public long getBorrowCount() {
        return borrowCount;
    }

    /**
     * 获取使用次数
     */
    public long getUseCount() {
        return useCount;
    }

    /**
     * 获取空闲时间（毫秒）
     */
    public long getIdleTime() {
        return System.currentTimeMillis() - lastReturnTime;
    }

    /**
     * 获取使用时间（毫秒）
     */
    public long getActiveTime() {
        return System.currentTimeMillis() - lastBorrowTime;
    }

    /**
     * 是否空闲
     */
    public boolean isIdle() {
        return state == IDLE;
    }

    /**
     * 分配（借用）
     */
    public boolean allocate() {
        return STATE_UPDATER.compareAndSet(this, IDLE, ALLOCATED);
    }

    /**
     * 归还
     */
    public void returnObject() {
        if (STATE_UPDATER.compareAndSet(this, ALLOCATED, IDLE)) {
            lastReturnTime = System.currentTimeMillis();
            useCount++;
        }
    }

    /**
     * 标记为废弃
     */
    public void invalidate() {
        state = INVALID;
    }

    /**
     * 标记为正在验证
     */
    public boolean startEvictionTest() {
        return STATE_UPDATER.compareAndSet(this, IDLE, EVICTION);
    }

    /**
     * 结束验证
     */
    public void endEvictionTest(boolean evictable) {
        if (evictable) {
            state = IDLE;
        } else {
            state = INVALID;
        }
    }

    /**
     * 获取状态
     */
    public PooledObjectState getState() {
        return STATES[state];
    }

    /**
     * 记录借用
     */
    public void recordBorrow() {
        lastBorrowTime = System.currentTimeMillis();
        borrowCount++;
    }

    @Override
    /**
     * toString方法。
     * @return String类型返回值
     */
    public String toString() {
        return "PooledObject{" +
                "state=" + getState() +
                ", createTime=" + createTime +
                ", borrowCount=" + borrowCount +
                ", useCount=" + useCount +
                '}';
    }
}
