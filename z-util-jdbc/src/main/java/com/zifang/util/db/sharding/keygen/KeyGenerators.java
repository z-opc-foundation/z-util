package com.zifang.util.db.sharding.keygen;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 主键生成器注册表：按类型名（SNOWFLAKE / UUID）取内置实现，支持外部注册。
 */
public final class KeyGenerators {

    private static final Map<String, Class<? extends KeyGenerator>> REGISTRY =
            new ConcurrentHashMap<String, Class<? extends KeyGenerator>>();

    static {
        REGISTRY.put("SNOWFLAKE", SnowflakeKeyGenerator.class);
        REGISTRY.put("UUID", UuidKeyGenerator.class);
    }

    private KeyGenerators() {
    }

    public static KeyGenerator snowflake(long nodeId) {
        return new SnowflakeKeyGenerator(nodeId);
    }

    public static KeyGenerator uuid() {
        return new UuidKeyGenerator();
    }

    public static void register(String type, Class<? extends KeyGenerator> clazz) {
        if (type == null || clazz == null) {
            throw new IllegalArgumentException("type/clazz 不能为空");
        }
        REGISTRY.put(type.trim().toUpperCase(), clazz);
    }

    public static KeyGenerator create(String type, long nodeId) {
        String key = type == null ? "SNOWFLAKE" : type.trim().toUpperCase();
        if ("SNOWFLAKE".equals(key)) {
            return new SnowflakeKeyGenerator(nodeId);
        }
        if ("UUID".equals(key)) {
            return new UuidKeyGenerator();
        }
        Class<? extends KeyGenerator> clazz = REGISTRY.get(key);
        if (clazz == null) {
            throw new IllegalArgumentException("未知主键生成器类型: " + type);
        }
        try {
            return clazz.getDeclaredConstructor().newInstance();
        } catch (Exception e) {
            throw new IllegalStateException("创建主键生成器失败: " + type, e);
        }
    }
}
