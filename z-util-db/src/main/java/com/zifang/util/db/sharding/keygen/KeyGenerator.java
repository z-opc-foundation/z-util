package com.zifang.util.db.sharding.keygen;

/**
 * 分布式主键生成器。
 */
public interface KeyGenerator {

    /**
     * 为指定逻辑表主键列生成值。
     */
    Object generateKey(String logicTable, String column);
}
