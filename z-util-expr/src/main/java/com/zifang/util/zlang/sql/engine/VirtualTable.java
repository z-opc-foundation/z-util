package com.zifang.util.zlang.sql.engine;

import java.util.*;

/**
 * 虚拟表，封装 List&lt;Map&lt;String, Object&gt;&gt; 数据。
 * <p>
 * 每行是一个 Map（列名 → 值），支持按列名取值、获取所有列名、行迭代等操作。
 * 支持按列创建索引，加速等值查询和 JOIN 操作。
 */
public class VirtualTable {

    private final List<Map<String, Object>> rows;
    private final Set<String> columns;
    /** 索引：列名 → (值 → 行索引列表) */
    private final Map<String, Map<Object, List<Integer>>> indexes = new HashMap<>();

    public VirtualTable(List<Map<String, Object>> rows) {
        // 内部持有可变副本，INSERT/UPDATE/DELETE 直接维护表数据（不反向修改调用方传入的集合与行 Map）
        this(rows, true);
    }

    private VirtualTable(List<Map<String, Object>> rows, boolean copyRows) {
        this.rows = new ArrayList<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                if (row == null) {
                    continue;
                }
                this.rows.add(copyRows ? new LinkedHashMap<>(row) : row);
            }
        }
        this.columns = inferColumns(this.rows);
    }

    /**
     * 接管一组独占行（调用方保证之后不再引用或修改这些行）：跳过逐行拷贝。
     * 供已自行做过行拷贝的上游（如 ZEngine 的 tables 转换）避免大表重复查询时的二次拷贝放大。
     */
    public static VirtualTable owned(List<Map<String, Object>> rows) {
        return new VirtualTable(rows, false);
    }

    private static Set<String> inferColumns(List<Map<String, Object>> rows) {
        Set<String> cols = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            cols.addAll(row.keySet());
        }
        return cols;
    }

    // ==================== 索引操作 ====================

    /**
     * 为指定列创建哈希索引。
     */
    public void createIndex(String columnName) {
        if (columnName == null) return;
        String lowerCol = columnName.toLowerCase();
        if (indexes.containsKey(lowerCol)) return;

        Map<Object, List<Integer>> index = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            Object val = getCellValue(rows.get(i), columnName);
            if (val == null) continue;
            index.computeIfAbsent(val, k -> new ArrayList<>()).add(i);
        }
        indexes.put(lowerCol, index);
    }

    /**
     * 检查指定列是否已有索引。
     */
    public boolean hasIndex(String columnName) {
        return columnName != null && indexes.containsKey(columnName.toLowerCase());
    }

    /**
     * 通过索引查找指定列等于给定值的所有行。
     * 返回值契约：无索引返回 {@code null}（区别于「索引存在但无匹配」的空列表）。
     */
    public List<Map<String, Object>> lookupByIndex(String columnName, Object value) {
        if (columnName == null || value == null) return null;
        Map<Object, List<Integer>> index = indexes.get(columnName.toLowerCase());
        if (index == null) return null;

        List<Integer> rowIndices = lookupIndexInternal(index, value);
        if (rowIndices == null) return null;

        List<Map<String, Object>> result = new ArrayList<>(rowIndices.size());
        for (int idx : rowIndices) {
            result.add(rows.get(idx));
        }
        return result;
    }

    /**
     * 通过索引查找，返回行索引列表。
     */
    public List<Integer> lookupIndicesByIndex(String columnName, Object value) {
        if (columnName == null || value == null) return null;
        Map<Object, List<Integer>> index = indexes.get(columnName.toLowerCase());
        if (index == null) return null;

        return lookupIndexInternal(index, value);
    }

    /**
     * 索引内部查找，处理数值类型不匹配（Integer vs Long）。
     * HashMap.get() 使用 equals()，Integer.equals(Long) 返回 false，
     * 所以需要特殊处理数值类型的跨类型查找。
     */
    private List<Integer> lookupIndexInternal(Map<Object, List<Integer>> index, Object value) {
        // 直接查找
        List<Integer> result = index.get(value);
        if (result != null) return result;

        // 数值类型回退：HashMap.get() 使用 equals()，Integer.equals(Long) 返回 false，
        // 所以当 value 是 Number 时，用 double 值进行跨类型数值匹配
        if (value instanceof Number) {
            double targetDouble = ((Number) value).doubleValue();
            for (Map.Entry<Object, List<Integer>> entry : index.entrySet()) {
                if (entry.getKey() instanceof Number) {
                    double keyDouble = ((Number) entry.getKey()).doubleValue();
                    if (Double.compare(targetDouble, keyDouble) == 0) {
                        return entry.getValue();
                    }
                }
            }
        }

        return Collections.emptyList();
    }

    /**
     * 获取指定列的所有不重复索引值。
     */
    public Set<Object> getIndexedValues(String columnName) {
        if (columnName == null) return null;
        Map<Object, List<Integer>> index = indexes.get(columnName.toLowerCase());
        return index != null ? index.keySet() : null;
    }

    // ==================== 数据维护（DML 用） ====================

    /**
     * 插入多行（行内容做浅拷贝，避免调用方后续修改影响表数据），并同步列集合与索引。
     */
    public void addRows(List<Map<String, Object>> newRows) {
        if (newRows == null || newRows.isEmpty()) {
            return;
        }
        for (Map<String, Object> row : newRows) {
            if (row == null) {
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<>(row);
            rows.add(copy);
            columns.addAll(copy.keySet());
        }
        rebuildIndexes();
    }

    /**
     * 批量更新指定行索引上的列值，并同步列集合与索引。
     *
     * @param updates 行索引 → 需要覆盖的列值
     * @return 实际更新的行数
     */
    public int applyUpdates(Map<Integer, Map<String, Object>> updates) {
        if (updates == null || updates.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Map.Entry<Integer, Map<String, Object>> entry : updates.entrySet()) {
            int index = entry.getKey();
            if (index < 0 || index >= rows.size()) {
                continue;
            }
            Map<String, Object> values = entry.getValue();
            if (values == null) {
                continue;
            }
            rows.get(index).putAll(values);
            columns.addAll(values.keySet());
            count++;
        }
        if (count > 0) {
            rebuildIndexes();
        }
        return count;
    }

    /**
     * 删除指定行索引（无序），并同步索引。
     *
     * @return 实际删除的行数
     */
    public int removeRows(Collection<Integer> indices) {
        if (indices == null || indices.isEmpty()) {
            return 0;
        }
        List<Integer> sorted = new ArrayList<>(new LinkedHashSet<>(indices));
        sorted.sort(Collections.reverseOrder());
        int removed = 0;
        for (int index : sorted) {
            if (index >= 0 && index < rows.size()) {
                rows.remove(index);
                removed++;
            }
        }
        if (removed > 0) {
            rebuildIndexes();
        }
        return removed;
    }

    /**
     * 按当前行数据重建全部已创建索引（行增删改后调用）。
     */
    public void rebuildIndexes() {
        for (String colLower : new ArrayList<>(indexes.keySet())) {
            Map<Object, List<Integer>> index = new HashMap<>();
            for (int i = 0; i < rows.size(); i++) {
                Object val = getCellValue(rows.get(i), colLower);
                if (val == null) continue;
                index.computeIfAbsent(val, k -> new ArrayList<>()).add(i);
            }
            indexes.put(colLower, index);
        }
    }

    // ==================== 数据访问 ====================

    /**
     * 内部活列表：DML 的增删改会实时反映到此前拿到的引用上；只读遍历用，外部修改会绕过索引同步。
     */
    public List<Map<String, Object>> getRows() {
        return rows;
    }

    public int getRowCount() {
        return rows.size();
    }

    public Map<String, Object> getRow(int index) {
        return rows.get(index);
    }

    public Set<String> getColumns() {
        return columns;
    }

    public List<String> getColumnNames() {
        return new ArrayList<>(columns);
    }

    public static Object getCellValue(Map<String, Object> row, String columnName) {
        if (row == null || columnName == null) return null;
        Object val = row.get(columnName);
        if (val != null || row.containsKey(columnName)) return val;
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (columnName.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    public Object getValue(int rowIndex, String columnName) {
        return getCellValue(rows.get(rowIndex), columnName);
    }

    /**
     * 转为 Table 包装对象。
     */
    public Table toTable(String name) {
        return Table.fromVirtualTable(this, name);
    }
}
