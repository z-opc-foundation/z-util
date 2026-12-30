package com.zifang.util.expr.obj;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 对象语言的取数入口：{@code from.table} / {@code from.sql} 两个槽位背后的实现。
 * <p>
 * 本模块只定义接口，不依赖 z-util-jdbc 与 z-util-expr-sql：内存 SQL 引擎的适配器由
 * {@code InMemoryTables.shape(...)} 提供，这样对象语言本身可以只吃一批行数据独立使用。
 *
 * @author zifang
 */
public interface TableSource {

    /**
     * 按表名取二维行数据；表不存在时返回空集合还是抛异常由实现决定（内存实现按大小写不敏感查表）。
     */
    List<Map<String, Object>> rows(String tableName);

    /**
     * 执行任意 SELECT 取二维结果。默认不支持：纯行数据的用法没有 SQL 引擎。
     * <p>
     * 需要 from.sql 时可用 {@link #withQuery(SqlExecutor)} 为任意 TableSource 挂上 SQL 执行器，
     * 或用 {@link #of(Map, SqlExecutor)} 一步构造。
     */
    default List<Map<String, Object>> query(String sql) {
        throw new ObjException("当前 TableSource 不支持 from.sql 取数, 请改用 from.rows / from.table, 或绑定 InMemoryTables");
    }

    /**
     * 为当前 TableSource 挂接 SQL 执行器：rows 仍走原实现，from.sql 委托给 executor。
     *
     * @param executor SQL 执行器（不能为 null）
     * @return 同时支持 from.table 与 from.sql 的 TableSource
     */
    default TableSource withQuery(SqlExecutor executor) {
        if (executor == null) {
            throw new ObjException("SQL 执行器不能为 null");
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
                throw new ObjException("未绑定 TableSource, 无法用 from.table 取数; 请传入 TableSource 或改用 from.rows");
            }

            @Override
            public List<Map<String, Object>> query(String sql) {
                throw new ObjException("未绑定 TableSource, 无法用 from.sql 取数; 请传入 TableSource 或改用 from.rows");
            }
        };
    }

    static TableSource of(Map<String, List<Map<String, Object>>> tables) {
        Map<String, List<Map<String, Object>>> copy = new java.util.LinkedHashMap<>(tables);
        return new TableSource() {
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
