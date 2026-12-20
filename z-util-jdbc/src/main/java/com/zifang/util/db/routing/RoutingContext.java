package com.zifang.util.db.routing;

import java.util.concurrent.Callable;

/**
 * 数据路由线程上下文：读写目标（{@link RouteHint}）与分片键（shard key）。
 * <p>
 * {@link ReadWriteDataSource} 在获取连接时读取 {@link #target()}，
 * {@link ShardingDataSource} 读取 {@link #shardKey()}；未设置时分别回退到主库与 0 号分片。
 * 提供 {@code with*} 方法自动恢复前值，避免线程池复用串味。
 */
public final class RoutingContext {

    private static final ThreadLocal<RouteHint> TARGET = new ThreadLocal<>();
    private static final ThreadLocal<Object> SHARD_KEY = new ThreadLocal<>();

    private RoutingContext() {
    }

    /** 当前路由目标；未显式设置返回 null（由数据源按自身默认路由决定）。 */
    public static RouteHint target() {
        return TARGET.get();
    }

    /** 当前分片键；未设置返回 null。 */
    public static Object shardKey() {
        return SHARD_KEY.get();
    }

    public static void setTarget(RouteHint hint) {
        if (hint == null) {
            TARGET.remove();
        } else {
            TARGET.set(hint);
        }
    }

    public static void setShardKey(Object shardKey) {
        if (shardKey == null) {
            SHARD_KEY.remove();
        } else {
            SHARD_KEY.set(shardKey);
        }
    }

    public static void clear() {
        TARGET.remove();
        SHARD_KEY.remove();
    }

    /** 进入只读路由上下文执行任务，结束后恢复前值。 */
    public static <T> T withRead(Callable<T> task) throws Exception {
        return withTarget(RouteHint.SLAVE, task);
    }

    /** 进入只读路由上下文执行任务。 */
    public static void withRead(Runnable task) {
        runWith(RouteHint.SLAVE, task);
    }

    /** 进入写（主库）路由上下文执行任务。 */
    public static <T> T withWrite(Callable<T> task) throws Exception {
        return withTarget(RouteHint.MASTER, task);
    }

    /** 进入写（主库）路由上下文执行任务。 */
    public static void withWrite(Runnable task) {
        runWith(RouteHint.MASTER, task);
    }

    public static <T> T withTarget(RouteHint hint, Callable<T> task) throws Exception {
        RouteHint previous = TARGET.get();
        setTarget(hint);
        try {
            return task.call();
        } finally {
            setTarget(previous);
        }
    }

    public static void withTarget(RouteHint hint, Runnable task) {
        RouteHint previous = TARGET.get();
        setTarget(hint);
        try {
            task.run();
        } finally {
            setTarget(previous);
        }
    }

    public static <T> T withShardKey(Object shardKey, Callable<T> task) throws Exception {
        Object previous = SHARD_KEY.get();
        setShardKey(shardKey);
        try {
            return task.call();
        } finally {
            setShardKey(previous);
        }
    }

    public static void withShardKey(Object shardKey, Runnable task) {
        Object previous = SHARD_KEY.get();
        setShardKey(shardKey);
        try {
            task.run();
        } finally {
            setShardKey(previous);
        }
    }

    private static void runWith(RouteHint hint, Runnable task) {
        RouteHint previous = TARGET.get();
        setTarget(hint);
        try {
            task.run();
        } finally {
            setTarget(previous);
        }
    }
}
