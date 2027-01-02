package com.zifang.util.db.pool;

/**
 * 连接池初始化失败（初始化快速失败阶段无法获得可用连接）。
 */
public class PoolInitializationException extends RuntimeException {

    public PoolInitializationException(String message) {
        super(message);
    }

    public PoolInitializationException(String message, Throwable cause) {
        super(message, cause);
    }
}
