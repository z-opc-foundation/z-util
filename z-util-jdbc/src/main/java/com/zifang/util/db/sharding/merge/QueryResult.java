package com.zifang.util.db.sharding.merge;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 结果归并前的中间结果：列标签清单 + 行数据（值为 JDBC 原始对象）。
 */
public final class QueryResult {

    private final List<String> columns;
    private final List<List<Object>> rows;
    private int updateCount = -1;

    public QueryResult(List<String> columns, List<List<Object>> rows) {
        this.columns = Collections.unmodifiableList(new ArrayList<String>(columns));
        List<List<Object>> copy = new ArrayList<List<Object>>();
        if (rows != null) {
            for (List<Object> row : rows) {
                copy.add(Collections.unmodifiableList(new ArrayList<Object>(row)));
            }
        }
        this.rows = Collections.unmodifiableList(copy);
    }

    public static QueryResult empty() {
        return new QueryResult(Collections.<String>emptyList(), Collections.<List<Object>>emptyList());
    }

    public static QueryResult updateCount(int count) {
        QueryResult r = new QueryResult(Collections.<String>emptyList(), Collections.<List<Object>>emptyList());
        r.updateCount = count;
        return r;
    }

    public static QueryResult from(ResultSet rs) throws SQLException {
        ResultSetMetaData meta = rs.getMetaData();
        int count = meta.getColumnCount();
        List<String> cols = new ArrayList<String>(count);
        for (int i = 1; i <= count; i++) {
            String label = meta.getColumnLabel(i);
            cols.add(label == null || label.isEmpty() ? meta.getColumnName(i) : label);
        }
        List<List<Object>> rows = new ArrayList<List<Object>>();
        while (rs.next()) {
            List<Object> row = new ArrayList<Object>(count);
            for (int i = 1; i <= count; i++) {
                row.add(rs.getObject(i));
            }
            rows.add(row);
        }
        return new QueryResult(cols, rows);
    }

    public List<String> getColumns() {
        return columns;
    }

    public List<List<Object>> getRows() {
        return rows;
    }

    public int getUpdateCount() {
        return updateCount;
    }

    public int rowCount() {
        return rows.size();
    }

    /** 列标签 -> 下标（大小写不敏感，忽略表前缀），找不到返回 -1。 */
    public int indexOf(String column) {
        if (column == null) {
            return -1;
        }
        String target = column;
        if (target.contains(".")) {
            target = target.substring(target.lastIndexOf('.') + 1);
        }
        target = unquote(target);
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).equalsIgnoreCase(target)) {
                return i;
            }
        }
        return -1;
    }

    public static String unquote(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim();
        if (t.length() >= 2 && ((t.startsWith("`") && t.endsWith("`"))
                || (t.startsWith("\"") && t.endsWith("\"")))) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }
}
