package com.zifang.util.db.sharding;

/**
 * 分库分表配置或路由过程中的异常。
 */
public class ShardingException extends RuntimeException {

    public ShardingException(String message) {
        super(message);
    }

    public ShardingException(String message, Throwable cause) {
        super(message, cause);
    }
}
