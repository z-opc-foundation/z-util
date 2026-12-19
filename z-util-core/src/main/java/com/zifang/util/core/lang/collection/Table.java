package com.zifang.util.core.lang.collection;

import com.zifang.util.core.lang.Preconditions;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 二维表格（对标 Guava HashBasedTable）：按行/列索引 value，保留插入顺序。
 *
 * @param <R> 行类型
 * @param <C> 列类型
 * @param <V> 值类型
 */
public final class Table<R, C, V> {

    private final Map<R, Map<C, V>> rows = new LinkedHashMap<>();

    public static <R, C, V> Table<R, C, V> create() {
        return new Table<>();
    }

    public V put(R row, C column, V value) {
        Preconditions.checkNotNull(row, "row");
        Preconditions.checkNotNull(column, "column");
        return rows.computeIfAbsent(row, r -> new LinkedHashMap<>()).put(column, value);
    }

    public V get(R row, C column) {
        Map<C, V> rowMap = rows.get(row);
        return rowMap == null ? null : rowMap.get(column);
    }

    public boolean contains(R row, C column) {
        Map<C, V> rowMap = rows.get(row);
        return rowMap != null && rowMap.containsKey(column);
    }

    public boolean containsRow(R row) {
        return rows.containsKey(row);
    }

    public boolean containsColumn(C column) {
        for (Map<C, V> rowMap : rows.values()) {
            if (rowMap.containsKey(column)) {
                return true;
            }
        }
        return false;
    }

    public boolean containsValue(V value) {
        for (Map<C, V> rowMap : rows.values()) {
            if (rowMap.containsValue(value)) {
                return true;
            }
        }
        return false;
    }

    public V remove(R row, C column) {
        Map<C, V> rowMap = rows.get(row);
        if (rowMap == null) {
            return null;
        }
        V removed = rowMap.remove(column);
        if (rowMap.isEmpty()) {
            rows.remove(row);
        }
        return removed;
    }

    public Map<C, V> row(R row) {
        Map<C, V> rowMap = rows.get(row);
        return rowMap == null ? Collections.emptyMap() : Collections.unmodifiableMap(rowMap);
    }

    public Map<R, V> column(C column) {
        Map<R, V> result = new LinkedHashMap<>();
        for (Map.Entry<R, Map<C, V>> e : rows.entrySet()) {
            if (e.getValue().containsKey(column)) {
                result.put(e.getKey(), e.getValue().get(column));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    public Set<R> rowKeySet() {
        return Collections.unmodifiableSet(rows.keySet());
    }

    public Set<C> columnKeySet() {
        java.util.Set<C> columns = new java.util.LinkedHashSet<>();
        for (Map<C, V> rowMap : rows.values()) {
            columns.addAll(rowMap.keySet());
        }
        return Collections.unmodifiableSet(columns);
    }

    public Map<R, Map<C, V>> rowMap() {
        Map<R, Map<C, V>> result = new LinkedHashMap<>();
        for (Map.Entry<R, Map<C, V>> e : rows.entrySet()) {
            result.put(e.getKey(), Collections.unmodifiableMap(e.getValue()));
        }
        return Collections.unmodifiableMap(result);
    }

    public int size() {
        int total = 0;
        for (Map<C, V> rowMap : rows.values()) {
            total += rowMap.size();
        }
        return total;
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    public void clear() {
        rows.clear();
    }

    @Override
    public String toString() {
        return rows.toString();
    }
}
