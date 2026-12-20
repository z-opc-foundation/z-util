package com.zifang.util.db.sharding.algorithm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 线程级 Hint 路由上下文：强制指定库/表分片值，优先级高于 SQL 条件解析。
 */
public final class HintManager implements AutoCloseable {

    public static final String KEY_ALL_TABLE = "*";

    private static final ThreadLocal<Map<String, List<Object>>> CLOSE =
            ThreadLocal.withInitial(LinkedHashMap::new);
    private static final ThreadLocal<Map<String, List<Object>>> OPEN =
            ThreadLocal.withInitial(LinkedHashMap::new);

    private HintManager() {
    }

    public static HintManager getInstance() {
        return new HintManager();
    }

    public HintManager addDatabaseShardingValue(String logicTable, Object value) {
        add(CLOSE, logicTable, value);
        return this;
    }

    public HintManager addTableShardingValue(String logicTable, Object value) {
        add(OPEN, logicTable, value);
        return this;
    }

    public HintManager addDatabaseShardingValue(Object value) {
        return addDatabaseShardingValue(KEY_ALL_TABLE, value);
    }

    public HintManager addTableShardingValue(Object value) {
        return addTableShardingValue(KEY_ALL_TABLE, value);
    }

    public static List<Object> getDatabaseShardingValues(String logicTable) {
        return get(CLOSE, logicTable);
    }

    public static List<Object> getTableShardingValues(String logicTable) {
        return get(OPEN, logicTable);
    }

    public static boolean hasHint(String logicTable) {
        return !getDatabaseShardingValues(logicTable).isEmpty()
                || !getTableShardingValues(logicTable).isEmpty();
    }

    public static void clear() {
        CLOSE.remove();
        OPEN.remove();
    }

    private static void add(ThreadLocal<Map<String, List<Object>>> holder, String logicTable, Object value) {
        String table = logicTable == null ? KEY_ALL_TABLE : logicTable;
        holder.get().computeIfAbsent(table, k -> new ArrayList<Object>()).add(value);
    }

    private static List<Object> get(ThreadLocal<Map<String, List<Object>>> holder, String logicTable) {
        Map<String, List<Object>> map = holder.get();
        List<Object> values = new ArrayList<Object>();
        List<Object> specific = map.get(logicTable);
        if (specific != null) {
            values.addAll(specific);
        }
        List<Object> all = map.get(KEY_ALL_TABLE);
        if (all != null) {
            values.addAll(all);
        }
        return Collections.unmodifiableList(values);
    }

    @Override
    public void close() {
        clear();
    }
}
