package com.zifang.util.zlang.shape;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 对象语言的取数入口：{@code from.table} / {@code from.sql} 两个槽位背后的实现。
 * <p>
 * {@link #of(Map)} 默认用 z-util-expr 的 {@code VirtualTableEngine} 承载 from.sql，
 * 同时保留大小写不敏感的 from.table；也可以经 {@link #withQuery(SqlExecutor)} 换成外部 SQL 执行器，
 * 或由 {@code InMemoryTables.shape(...)} 适配外部数据源。
 *
 * @author zifang
 */
public interface TableSource {

    /**
     * 按表名取二维行数据；表不存在时返回空集合还是抛异常由实现决定（内存实现按大小写不敏感查表）。
     */
    List<Map<String, Object>> rows(String tableName);

    /**
     * 执行任意 SELECT 取二维结果。接口默认不支持；{@link #of(Map)} 默认已接内存 SQL 引擎。
     * <p>
     * 自定义实现需要 from.sql 时可用 {@link #withQuery(SqlExecutor)} 挂上 SQL 执行器，
     * 或用 {@link #of(Map, SqlExecutor)} 一步构造。
     */
    default List<Map<String, Object>> query(String sql) {
        throw new ZShapeException("当前 TableSource 不支持 from.sql 取数, 请改用 from.rows / from.table, 或使用 TableSource.of(tables) / 绑定 InMemoryTables");
    }

    /**
     * 为当前 TableSource 挂接 SQL 执行器：rows 仍走原实现，from.sql 委托给 executor。
     *
     * @param executor SQL 执行器（不能为 null）
     * @return 同时支持 from.table 与 from.sql 的 TableSource
     */
    default TableSource withQuery(SqlExecutor executor) {
        if (executor == null) {
            throw new ZShapeException("SQL 执行器不能为 null");
        }
        TableSource rowSource = this;
        return new TableSource() {
            @Override
            public List<Map<String, Object>> rows(String tableName) {
                return rowSource.rows(tableName);
            }

            @Override
            public List<Map<String, Object>> query(String sql) {
                return executor.query(sql);
            }
        };
    }

    static TableSource none() {
        return new TableSource() {
            @Override
            public List<Map<String, Object>> rows(String tableName) {
                throw new ZShapeException("未绑定 TableSource, 无法用 from.table 取数; 请传入 TableSource 或改用 from.rows");
            }

            @Override
            public List<Map<String, Object>> query(String sql) {
                throw new ZShapeException("未绑定 TableSource, 无法用 from.sql 取数; 请传入 TableSource 或改用 from.rows");
            }
        };
    }

    static TableSource of(Map<String, List<Map<String, Object>>> tables) {
        return create(tables, false);
    }

    /**
     * 与 {@link #of(Map)} 相同，但接管传入的行数据（调用方保证之后不再引用或修改这些集合与行 Map）：
     * SQL 引擎按需创建，注册表时跳过逐行拷贝。供已完成行转换/拷贝的桥接层避免大表重复查询的拷贝放大。
     */
    static TableSource ofOwned(Map<String, List<Map<String, Object>>> tables) {
        return create(tables, true);
    }

    static TableSource create(Map<String, List<Map<String, Object>>> tables, boolean owned) {
        Map<String, List<Map<String, Object>>> copy = new java.util.LinkedHashMap<>(tables);
        return new TableSource() {
            /** SQL 引擎延迟到首次 from.sql 才创建：只用 from.table / from.rows 的整形无需注册拷贝 */
            private volatile com.zifang.util.zlang.sql.engine.VirtualTableEngine engine;

            private com.zifang.util.zlang.sql.engine.VirtualTableEngine engine() {
                com.zifang.util.zlang.sql.engine.VirtualTableEngine e = engine;
                if (e == null) {
                    synchronized (this) {
                        e = engine;
                        if (e == null) {
                            e = new com.zifang.util.zlang.sql.engine.VirtualTableEngine();
                            for (Map.Entry<String, List<Map<String, Object>>> entry : copy.entrySet()) {
                                if (entry.getKey() != null && !entry.getKey().isBlank()) {
                                    if (owned) {
                                        e.registerOwned(entry.getKey(), entry.getValue());
                                    } else {
                                        e.register(entry.getKey(), entry.getValue());
                                    }
                                }
                            }
                            engine = e;
                        }
                    }
                }
                return e;
            }

            @Override
            public List<Map<String, Object>> rows(String tableName) {
                if (tableName == null) {
                    return Collections.emptyList();
                }
                List<Map<String, Object>> direct = copy.get(tableName);
                if (direct != null) {
                    return direct;
                }
                // 与内存 SQL 引擎一致：表名大小写不敏感，未命中按空表处理
                for (Map.Entry<String, List<Map<String, Object>>> entry : copy.entrySet()) {
                    if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(tableName)) {
                        return entry.getValue();
                    }
                }
                return Collections.emptyList();
            }

            @Override
            public List<Map<String, Object>> query(String sql) {
                try {
                    return engine().query(sql);
                } catch (RuntimeException e) {
                    throw new ZShapeException("from.sql 执行失败: " + e.getMessage(), e);
                }
            }
        };
    }

    /**
     * 构造同时支持 from.table 与 from.sql 的内存 TableSource。
     *
     * @param tables   表名 → 行数据（表名大小写不敏感，未命中返回空表）
     * @param executor SQL 执行器（如 {@code VirtualTableEngineAdapter::query}）
     */
    static TableSource of(Map<String, List<Map<String, Object>>> tables, SqlExecutor executor) {
        return of(tables).withQuery(executor);
    }

    /**
     * SQL 执行器适配点：把 from.sql 的 SQL 文本交给具体执行实现。
     */
    @FunctionalInterface
    interface SqlExecutor {
        List<Map<String, Object>> query(String sql);
    }
}
