package com.zifang.util.db.transaction;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;

/**
 * 线程级事务连接上下文（按 DataSource 隔离）：让 Mapper/SqlSession 与 DynamicQuery
 * 在事务内共用同一连接。
 */
public final class TransactionContext {

    private static final ThreadLocal<Map<DataSource, Connection>> BOUND =
            ThreadLocal.withInitial(HashMap::new);

    private TransactionContext() {
    }

    static void bind(DataSource dataSource, Connection connection) {
        BOUND.get().put(dataSource, connection);
    }

    static void unbind(DataSource dataSource) {
        Map<DataSource, Connection> map = BOUND.get();
        map.remove(dataSource);
        if (map.isEmpty()) BOUND.remove();
    }

    public static Connection acquire(DataSource dataSource) {
        if (dataSource == null) return null;
        Map<DataSource, Connection> map = BOUND.get();
        return map.get(dataSource);
    }

    public static boolean isBound(DataSource dataSource) {
        return acquire(dataSource) != null;
    }

    public static void clear() {
        BOUND.remove();
    }
}
