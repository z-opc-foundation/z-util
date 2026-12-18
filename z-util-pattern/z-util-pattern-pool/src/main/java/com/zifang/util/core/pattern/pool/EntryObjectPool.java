package com.zifang.util.core.pattern.pool;

import java.util.List;

/**
 * 支持按池化条目（{@link PooledObject}）直接借还的对象池接口。
 * <p>
 * 相比 {@link ObjectPool} 以对象身份反查条目，直接借还条目可避免归还热路径上的哈希查找，
 * 供连接池等高性能扩展能力使用。
 */
public interface EntryObjectPool<T> extends ObjectPool<T> {

    /**
     * 借出一个池化条目（包含对象与元数据），调用方需在结束时通过
     * {@link #returnEntry(PooledObject)} 或 {@link #invalidateEntry(PooledObject)} 归还。
     */
    PooledObject<T> borrowEntry() throws Exception;

    /**
     * 归还条目到空闲集合。
     */
    void returnEntry(PooledObject<T> entry) throws Exception;

    /**
     * 使条目无效并从池中移除销毁。
     */
    void invalidateEntry(PooledObject<T> entry) throws Exception;

    /**
     * 添加一个空闲条目（用于维护 minimumIdle）。
     */
    void addEntry() throws Exception;

    /**
     * 当前池内所有条目快照。
     */
    List<PooledObject<T>> snapshotEntries();
}
