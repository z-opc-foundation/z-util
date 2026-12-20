package com.zifang.util.db.sharding.keygen;

import java.util.UUID;

/**
 * UUID 主键生成器。
 */
public class UuidKeyGenerator implements KeyGenerator {

    @Override
    public Object generateKey(String logicTable, String column) {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
