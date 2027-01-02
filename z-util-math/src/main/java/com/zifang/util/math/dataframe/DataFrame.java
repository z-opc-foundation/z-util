package com.zifang.util.math.dataframe;

import com.zifang.util.math.series.Series;

import com.zifang.util.math.io.CSVReader;
import com.zifang.util.math.num.Index;

import java.util.*;
import java.util.function.Function;

/**
 * DataFrame 类 - 对标 pandas DataFrame
 * 提供二维表格数据结构和数据分析功能
 */
public class DataFrame {

    private Map<String, Series> columns;
    private Index index;
    private List<String> columnNames;

    // ==================== 构造函数 ====================

    /**
     * DataFrame方法。
     */
    public DataFrame() {
        this.columns = new LinkedHashMap<>();
        this.index = Index.range(0);
        this.columnNames = new ArrayList<>();
    }

    /**
     * DataFrame方法。
     * * @param data MapString,类型参数
     */
    public DataFrame(Map<String, double[]> data) {
        this(data, null);
    }

    /**
     * DataFrame方法。
     * * @param data MapString,类型参数
     *
     * @param index String[]类型参数
     */
    public DataFrame(Map<String, double[]> data, String[] index) {
        this.columns = new LinkedHashMap<>();
        this.columnNames = new ArrayList<>(data.keySet());

        int maxLength = 0;
        for (double[] arr : data.values()) {
            maxLength = Math.max(maxLength, arr.length);
        }

        if (index == null) {
            this.index = Index.range(maxLength);
        } else {
            this.index = Index.of(index);
        }

        for (Map.Entry<String, double[]> entry : data.entrySet()) {
            Series series = new Series(entry.getValue(), this.index, entry.getKey(), null);
            this.columns.put(entry.getKey(), series);
        }
    }

    /**
     * DataFrame方法。
     * * @param records ListMapString,类型参数
     */
    public DataFrame(List<Map<String, Object>> records) {
        this.columns = new LinkedHashMap<>();

        if (records.isEmpty()) {
            this.index = Index.range(0);
            this.columnNames = new ArrayList<>();
            return;
        }

        // 收集所有列名
        Set<String> allColumns = new LinkedHashSet<>();
        for (Map<String, Object> record : records) {
            allColumns.addAll(record.keySet());
        }
        this.columnNames = new ArrayList<>(allColumns);

        // 创建索引
        this.index = Index.range(records.size());

        // 为每列创建 Series
        for (String colName : this.columnNames) {
            double[] values = new double[records.size()];
            for (int i = 0; i < records.size(); i++) {
                Object val = records.get(i).get(colName);
                values[i] = val instanceof Number ? ((Number) val).doubleValue() : Double.NaN;
            }
            Series series = new Series(values, this.index, colName, null);
            this.columns.put(colName, series);
        }
    }

    // ==================== 静态工厂方法 ====================

    /**
     * fromMap方法。
     * * @param data MapString,类型参数
     *
     * @return static DataFrame类型返回值
     */
    public static DataFrame fromMap(Map<String, double[]> data) {
        return new DataFrame(data);
    }

    /**
     * fromRecords方法。
     * * @param records ListMapString,类型参数
     *
     * @return static DataFrame类型返回值
     */
    public static DataFrame fromRecords(List<Map<String, Object>> records) {
        return new DataFrame(records);
    }

    /**
     * fromCSV方法。
     * * @param csvContent String类型参数
     *
     * @return static DataFrame类型返回值
     */
    public static DataFrame fromCSV(String csvContent) {
        if (csvContent == null || csvContent.trim().isEmpty()) {
            return new DataFrame();
        }
        try {
            return CSVReader.builder().hasHeader(true).readFromString(csvContent);
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("解析 CSV 失败: " + e.getMessage(), e);
        }
    }

    // ==================== 列操作 ====================

    /**
     * merge方法。
     * * @param left DataFrame类型参数
     *
     * @param right   DataFrame类型参数
     * @param leftOn  String类型参数
     * @param rightOn String类型参数
     * @param how     String类型参数
     * @return static DataFrame类型返回值
     */
    public static DataFrame merge(DataFrame left, DataFrame right, String leftOn, String rightOn, String how) {
        if (left == null || right == null) {
            throw new IllegalArgumentException("merge 的 left/right 不能为空");
        }
        String mode = normalizeJoinHow(how);
        Series leftSeries = left.get(leftOn);
        Series rightSeries = right.get(rightOn);
        if (leftSeries == null) {
            throw new IllegalArgumentException("Column not found: " + leftOn);
        }
        if (rightSeries == null) {
            throw new IllegalArgumentException("Column not found: " + rightOn);
        }
        double[] leftKeys = leftSeries.toArray();
        double[] rightKeys = rightSeries.toArray();
        Map<Double, List<Integer>> leftMap = new LinkedHashMap<>();
        for (int i = 0; i < leftKeys.length; i++) {
            if (!Double.isNaN(leftKeys[i])) {
                leftMap.computeIfAbsent(leftKeys[i], k -> new ArrayList<>()).add(i);
            }
        }
        Map<Double, List<Integer>> rightMap = new LinkedHashMap<>();
        for (int i = 0; i < rightKeys.length; i++) {
            if (!Double.isNaN(rightKeys[i])) {
                rightMap.computeIfAbsent(rightKeys[i], k -> new ArrayList<>()).add(i);
            }
        }

        List<String> resultColumns = new ArrayList<>(left.columnNames);
        Set<String> usedNames = new LinkedHashSet<>(resultColumns);
        List<String> rightResultNames = new ArrayList<>();
        List<String> rightSourceNames = new ArrayList<>();
        boolean sharedKeyColumn = leftOn != null && leftOn.equals(rightOn) && usedNames.contains(rightOn);
        for (String rcol : right.columnNames) {
            if (sharedKeyColumn && rcol.equals(rightOn)) {
                continue;
            }
            String name = uniqueColumnName(rcol, usedNames);
            usedNames.add(name);
            rightSourceNames.add(rcol);
            rightResultNames.add(name);
        }

        List<int[]> pairs = new ArrayList<>();
        boolean[] rightMatched = new boolean[rightKeys.length];
        if (mode.equals("right")) {
            for (int ri = 0; ri < rightKeys.length; ri++) {
                List<Integer> matches = rightMap.containsKey(rightKeys[ri]) ? leftMap.get(rightKeys[ri]) : null;
                if (matches != null && !matches.isEmpty()) {
                    for (int li : matches) {
                        pairs.add(new int[]{li, ri});
                        rightMatched[ri] = true;
                    }
                } else {
                    pairs.add(new int[]{-1, ri});
                }
            }
        } else {
            for (int li = 0; li < leftKeys.length; li++) {
                List<Integer> matches = leftMap.containsKey(leftKeys[li]) ? rightMap.get(leftKeys[li]) : null;
                if (matches != null && !matches.isEmpty()) {
                    for (int ri : matches) {
                        pairs.add(new int[]{li, ri});
                        rightMatched[ri] = true;
                    }
                } else if (mode.equals("left") || mode.equals("outer")) {
                    pairs.add(new int[]{li, -1});
                }
            }
            if (mode.equals("outer")) {
                for (int ri = 0; ri < rightKeys.length; ri++) {
                    if (!rightMatched[ri]) {
                        pairs.add(new int[]{-1, ri});
                    }
                }
            }
        }

        Map<String, List<Double>> out = new LinkedHashMap<>();
        for (String col : resultColumns) {
            out.put(col, new ArrayList<>());
        }
        for (String name : rightResultNames) {
            out.put(name, new ArrayList<>());
        }
        String[] labels = new String[pairs.size()];
        for (int p = 0; p < pairs.size(); p++) {
            int li = pairs.get(p)[0];
            int ri = pairs.get(p)[1];
            for (String col : left.columnNames) {
                double val;
                if (li >= 0) {
                    val = left.get(col).toArray()[li];
                } else if (ri >= 0 && sharedKeyColumn && col.equals(leftOn)) {
                    val = rightKeys[ri];
                } else {
                    val = Double.NaN;
                }
                out.get(col).add(val);
            }
            for (int k = 0; k < rightResultNames.size(); k++) {
                double val = ri >= 0 ? right.get(rightSourceNames.get(k)).toArray()[ri] : Double.NaN;
                out.get(rightResultNames.get(k)).add(val);
            }
            if (li >= 0 && ri >= 0) {
                labels[p] = left.index.get(li) + "_" + right.index.get(ri);
            } else if (li >= 0) {
                labels[p] = left.index.get(li);
            } else {
                labels[p] = right.index.get(ri);
            }
        }
        return dataframeFromLists(out, labels);
    }

    private static String normalizeJoinHow(String how) {
        String mode = how == null || how.trim().isEmpty() ? "inner" : how.trim().toLowerCase(Locale.ROOT);
        if (mode.equals("full") || mode.equals("full_outer") || mode.equals("fullouter")) {
            mode = "outer";
        }
        if (!mode.equals("inner") && !mode.equals("left") && !mode.equals("right") && !mode.equals("outer")) {
            throw new IllegalArgumentException("不支持的连接类型: " + how + "（支持 inner/left/right/outer）");
        }
        return mode;
    }

    private static String uniqueColumnName(String base, Set<String> used) {
        if (!used.contains(base)) {
            return base;
        }
        String candidate = base + "_right";
        int n = 2;
        while (used.contains(candidate)) {
            candidate = base + "_right" + n;
            n++;
        }
        return candidate;
    }

    private static DataFrame dataframeFromLists(Map<String, List<Double>> columns, String[] labels) {
        Map<String, double[]> data = new LinkedHashMap<>();
        for (Map.Entry<String, List<Double>> entry : columns.entrySet()) {
            List<Double> list = entry.getValue();
            double[] arr = new double[list.size()];
            for (int i = 0; i < list.size(); i++) {
                arr[i] = list.get(i);
            }
            data.put(entry.getKey(), arr);
        }
        return new DataFrame(data, labels);
    }

    /**
     * 按行下标选择行（保持顺序与非连续行），供 filter/dropna/dropDuplicates/query 复用。
     */
    private DataFrame selectRows(List<Integer> rowIndices) {
        Map<String, double[]> newData = new LinkedHashMap<>();
        for (String col : this.columnNames) {
            double[] values = this.columns.get(col).toArray();
            double[] selected = new double[rowIndices.size()];
            for (int i = 0; i < rowIndices.size(); i++) {
                selected[i] = values[rowIndices.get(i)];
            }
            newData.put(col, selected);
        }
        String[] labels = new String[rowIndices.size()];
        for (int i = 0; i < rowIndices.size(); i++) {
            labels[i] = this.index.get(rowIndices.get(i));
        }
        return new DataFrame(newData, labels);
    }

    /**
     * get方法。
     * * @param column String类型参数
     *
     * @return Series类型返回值
     */
    public Series get(String column) {
        return columns.get(column);
    }

    /**
     * get方法。
     * * @param columns String...类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame get(String... columns) {
        Map<String, double[]> newData = new LinkedHashMap<>();
        for (String col : columns) {
            Series series = this.columns.get(col);
            if (series != null) {
                newData.put(col, series.toArray());
            }
        }
        return new DataFrame(newData, this.index.toArray());
    }

    /**
     * addColumn方法。
     * * @param name String类型参数
     *
     * @param data double[]类型参数
     * @return DataFrame类型返回值
     */
    public DataFrame addColumn(String name, double[] data) {
        Series series = new Series(data, this.index, name, null);
        this.columns.put(name, series);
        if (!this.columnNames.contains(name)) {
            this.columnNames.add(name);
        }
        return this;
    }

    /**
     * addColumn方法。
     * * @param name String类型参数
     *
     * @param series Series类型参数
     * @return DataFrame类型返回值
     */
    public DataFrame addColumn(String name, Series series) {
        this.columns.put(name, series);
        if (!this.columnNames.contains(name)) {
            this.columnNames.add(name);
        }
        return this;
    }

    /**
     * dropColumn方法。
     * * @param name String类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame dropColumn(String name) {
        this.columns.remove(name);
        this.columnNames.remove(name);
        return this;
    }

    // ==================== 行操作 ====================

    /**
     * rename方法。
     * * @param mapping MapString,类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame rename(Map<String, String> mapping) {
        for (Map.Entry<String, String> entry : mapping.entrySet()) {
            String oldName = entry.getKey();
            String newName = entry.getValue();
            Series series = this.columns.get(oldName);
            if (series != null) {
                series.setName(newName);
                this.columns.remove(oldName);
                this.columns.put(newName, series);
                int idx = this.columnNames.indexOf(oldName);
                if (idx >= 0) {
                    this.columnNames.set(idx, newName);
                }
            }
        }
        return this;
    }

    /**
     * nRows方法。
     *
     * @return int类型返回值
     */
    public int nRows() {
        return this.index.size();
    }

    /**
     * nCols方法。
     *
     * @return int类型返回值
     */
    public int nCols() {
        return this.columnNames.size();
    }

    /**
     * head方法。
     * * @param n int类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame head(int n) {
        int end = Math.min(n, this.nRows());
        return this.slice(0, end);
    }

    /**
     * head方法。
     *
     * @return DataFrame类型返回值
     */
    public DataFrame head() {
        return head(5);
    }

    /**
     * tail方法。
     * * @param n int类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame tail(int n) {
        int start = Math.max(0, this.nRows() - n);
        return this.slice(start, this.nRows());
    }

    /**
     * tail方法。
     *
     * @return DataFrame类型返回值
     */
    public DataFrame tail() {
        return tail(5);
    }

    // ==================== 索引操作 ====================

    /**
     * slice方法。
     * * @param start int类型参数
     *
     * @param end int类型参数
     * @return DataFrame类型返回值
     */
    public DataFrame slice(int start, int end) {
        Index newIndex = this.index.slice(start, end);
        Map<String, double[]> newData = new LinkedHashMap<>();

        for (String col : this.columnNames) {
            Series series = this.columns.get(col);
            double[] values = series.toArray();
            double[] sliced = java.util.Arrays.copyOfRange(values, start, end);
            newData.put(col, sliced);
        }

        return new DataFrame(newData, newIndex.toArray());
    }

    /**
     * index方法。
     *
     * @return Index类型返回值
     */
    public Index index() {
        return this.index;
    }

    /**
     * setIndex方法。
     * * @param newIndex Index类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame setIndex(Index newIndex) {
        if (newIndex.size() != this.nRows()) {
            throw new IllegalArgumentException("New index size must match number of rows");
        }
        this.index = newIndex;
        for (Series series : this.columns.values()) {
            series.setIndex(newIndex);
        }
        return this;
    }

    // ==================== 过滤和选择 ====================

    /**
     * columns方法。
     *
     * @return List<String>类型返回值
     */
    public List<String> columns() {
        return new ArrayList<>(this.columnNames);
    }

    /**
     * filter方法。
     * * @param condition FunctionSeries,类型参数
     *
     * @param column String类型参数
     * @return DataFrame类型返回值
     */
    public DataFrame filter(Function<Series, Boolean> condition, String column) {
        Series target = this.columns.get(column);
        if (target == null) {
            throw new IllegalArgumentException("Column not found: " + column);
        }
        List<Integer> matchingRows = new ArrayList<>();
        double[] values = target.toArray();
        for (int i = 0; i < values.length; i++) {
            Series rowSeries = new Series(new double[]{values[i]},
                    Index.of(new String[]{this.index.get(i)}), column, null);
            if (Boolean.TRUE.equals(condition.apply(rowSeries))) {
                matchingRows.add(i);
            }
        }
        return this.selectRows(matchingRows);
    }

    // ==================== 排序 ====================

    /**
     * query方法。
     * * @param expression String类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame query(String expression) {
        if (expression == null || expression.trim().isEmpty()) {
            throw new IllegalArgumentException("query 表达式不能为空");
        }
        QueryExpr expr = new QueryParser(expression).parse();
        List<Integer> matchingRows = new ArrayList<>();
        Map<String, double[]> cache = new LinkedHashMap<>();
        for (String col : this.columnNames) {
            cache.put(col, this.columns.get(col).toArray());
        }
        for (int i = 0; i < this.nRows(); i++) {
            Map<String, Double> row = new HashMap<>();
            for (String col : this.columnNames) {
                row.put(col, cache.get(col)[i]);
            }
            double result = expr.eval(row);
            if (result != 0.0 && !Double.isNaN(result)) {
                matchingRows.add(i);
            }
        }
        return this.selectRows(matchingRows);
    }

    /**
     * sort_values方法。
     * * @param column String类型参数
     *
     * @param ascending boolean类型参数
     * @return DataFrame类型返回值
     */
    public DataFrame sort_values(String column, boolean ascending) {
        Series target = this.columns.get(column);
        if (target == null) {
            throw new IllegalArgumentException("Column not found: " + column);
        }

        double[] values = target.toArray();
        Integer[] indices = new Integer[values.length];
        for (int i = 0; i < values.length; i++) {
            indices[i] = i;
        }

        Arrays.sort(indices, (i1, i2) -> {
            int cmp = Double.compare(values[i1], values[i2]);
            return ascending ? cmp : -cmp;
        });

        String[] newIndex = new String[indices.length];
        for (int i = 0; i < indices.length; i++) {
            newIndex[i] = this.index.get(indices[i]);
        }

        Map<String, double[]> newData = new LinkedHashMap<>();
        for (String col : this.columnNames) {
            Series series = this.columns.get(col);
            double[] colValues = series.toArray();
            double[] sorted = new double[colValues.length];
            for (int i = 0; i < indices.length; i++) {
                sorted[i] = colValues[indices[i]];
            }
            newData.put(col, sorted);
        }

        return new DataFrame(newData, newIndex);
    }

    /**
     * sort_values方法。
     * * @param column String类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame sort_values(String column) {
        return sort_values(column, true);
    }

    /**
     * sort_index方法。
     * * @param ascending boolean类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame sort_index(boolean ascending) {
        String[] labels = this.index.toArray();
        Integer[] indices = new Integer[labels.length];
        for (int i = 0; i < labels.length; i++) {
            indices[i] = i;
        }

        Arrays.sort(indices, (i1, i2) -> {
            int cmp = labels[i1].compareTo(labels[i2]);
            return ascending ? cmp : -cmp;
        });

        String[] newIndex = new String[indices.length];
        for (int i = 0; i < indices.length; i++) {
            newIndex[i] = labels[indices[i]];
        }

        Map<String, double[]> newData = new LinkedHashMap<>();
        for (String col : this.columnNames) {
            Series series = this.columns.get(col);
            double[] values = series.toArray();
            double[] sorted = new double[values.length];
            for (int i = 0; i < indices.length; i++) {
                sorted[i] = values[indices[i]];
            }
            newData.put(col, sorted);
        }

        return new DataFrame(newData, newIndex);
    }

    // ==================== 统计方法 ====================

    /**
     * sort_index方法。
     *
     * @return DataFrame类型返回值
     */
    public DataFrame sort_index() {
        return sort_index(true);
    }

    /**
     * sum方法。
     *
     * @return Series类型返回值
     */
    public Series sum() {
        double[] sums = new double[this.columnNames.size()];
        for (int i = 0; i < this.columnNames.size(); i++) {
            String col = this.columnNames.get(i);
            sums[i] = this.columns.get(col).sum();
        }
        return new Series(sums, Index.of(this.columnNames.toArray(new String[0])), "sum", null);
    }

    /**
     * mean方法。
     *
     * @return Series类型返回值
     */
    public Series mean() {
        double[] means = new double[this.columnNames.size()];
        for (int i = 0; i < this.columnNames.size(); i++) {
            String col = this.columnNames.get(i);
            means[i] = this.columns.get(col).mean();
        }
        return new Series(means, Index.of(this.columnNames.toArray(new String[0])), "mean", null);
    }

    /**
     * std方法。
     *
     * @return Series类型返回值
     */
    public Series std() {
        double[] stds = new double[this.columnNames.size()];
        for (int i = 0; i < this.columnNames.size(); i++) {
            String col = this.columnNames.get(i);
            stds[i] = this.columns.get(col).std();
        }
        return new Series(stds, Index.of(this.columnNames.toArray(new String[0])), "std", null);
    }

    /**
     * var方法。
     *
     * @return Series类型返回值
     */
    public Series var() {
        double[] vars = new double[this.columnNames.size()];
        for (int i = 0; i < this.columnNames.size(); i++) {
            String col = this.columnNames.get(i);
            vars[i] = this.columns.get(col).var();
        }
        return new Series(vars, Index.of(this.columnNames.toArray(new String[0])), "var", null);
    }

    /**
     * min方法。
     *
     * @return Series类型返回值
     */
    public Series min() {
        double[] mins = new double[this.columnNames.size()];
        for (int i = 0; i < this.columnNames.size(); i++) {
            String col = this.columnNames.get(i);
            mins[i] = this.columns.get(col).min();
        }
        return new Series(mins, Index.of(this.columnNames.toArray(new String[0])), "min", null);
    }

    /**
     * max方法。
     *
     * @return Series类型返回值
     */
    public Series max() {
        double[] maxs = new double[this.columnNames.size()];
        for (int i = 0; i < this.columnNames.size(); i++) {
            String col = this.columnNames.get(i);
            maxs[i] = this.columns.get(col).max();
        }
        return new Series(maxs, Index.of(this.columnNames.toArray(new String[0])), "max", null);
    }

    // ==================== 数据清洗 ====================

    /**
     * describe方法。
     *
     * @return DataFrame类型返回值
     */
    public DataFrame describe() {
        String[] stats = {"count", "mean", "std", "min", "25%", "50%", "75%", "max"};
        Map<String, double[]> descData = new LinkedHashMap<>();

        for (String col : this.columnNames) {
            Series series = this.columns.get(col);
            double[] values = new double[8];
            values[0] = series.count();
            values[1] = series.mean();
            values[2] = series.std();
            values[3] = series.min();
            values[4] = series.percentile(25);
            values[5] = series.percentile(50);
            values[6] = series.percentile(75);
            values[7] = series.max();
            descData.put(col, values);
        }

        return new DataFrame(descData, stats);
    }

    /**
     * fillna方法。
     * * @param value double类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame fillna(double value) {
        DataFrame result = new DataFrame();
        result.index = this.index;
        result.columnNames = new ArrayList<>(this.columnNames);

        for (String col : this.columnNames) {
            Series filled = this.columns.get(col).fillna(value);
            result.columns.put(col, filled);
        }

        return result;
    }

    /**
     * dropna方法。
     *
     * @return DataFrame类型返回值
     */
    public DataFrame dropna() {
        List<Integer> keepRows = new ArrayList<>();
        for (int i = 0; i < this.nRows(); i++) {
            boolean hasNaN = false;
            for (String col : this.columnNames) {
                if (Double.isNaN(this.columns.get(col).toArray()[i])) {
                    hasNaN = true;
                    break;
                }
            }
            if (!hasNaN) {
                keepRows.add(i);
            }
        }
        return this.selectRows(keepRows);
    }

    /**
     * 插值填充缺失值
     * 使用线性插值方法填充 NaN 值
     *
     * @return 插值后的 DataFrame
     */
    public DataFrame interpolate() {
        return interpolate("linear");
    }

    /**
     * 使用指定方法进行插值
     *
     * @param method 插值方法："linear", "forward", "backward"
     * @return 插值后的 DataFrame
     */
    public DataFrame interpolate(String method) {
        DataFrame result = new DataFrame();
        result.index = this.index;
        result.columnNames = new ArrayList<>(this.columnNames);

        for (String col : this.columnNames) {
            Series series = this.columns.get(col);
            Series interpolated;

            switch (method.toLowerCase()) {
                case "forward":
                case "ffill":
                    interpolated = com.zifang.util.math.interpolate.Interpolator.forward(series);
                    break;
                case "backward":
                case "bfill":
                    interpolated = com.zifang.util.math.interpolate.Interpolator.backward(series);
                    break;
                case "linear":
                default:
                    interpolated = com.zifang.util.math.interpolate.Interpolator.linear(series);
                    break;
            }

            result.columns.put(col, interpolated);
        }

        return result;
    }

    /**
     * dropDuplicates方法。
     *
     * @return DataFrame类型返回值
     */
    public DataFrame dropDuplicates() {
        return dropDuplicates(this.columnNames.toArray(new String[0]));
    }

    // ==================== 分组聚合 ====================

    /**
     * dropDuplicates方法。
     * * @param columns String...类型参数
     *
     * @return DataFrame类型返回值
     */
    public DataFrame dropDuplicates(String... columns) {
        List<String> keys = (columns == null || columns.length == 0)
                ? this.columnNames : Arrays.asList(columns);
        for (String col : keys) {
            if (!this.columns.containsKey(col)) {
                throw new IllegalArgumentException("Column not found: " + col);
            }
        }
        Set<List<Double>> seen = new LinkedHashSet<>();
        List<Integer> keepRows = new ArrayList<>();
        for (int i = 0; i < this.nRows(); i++) {
            List<Double> row = new ArrayList<>();
            for (String col : keys) {
                row.add(this.columns.get(col).toArray()[i]);
            }
            if (!seen.contains(row)) {
                seen.add(row);
                keepRows.add(i);
            }
        }
        return this.selectRows(keepRows);
    }

    /**
     * groupby方法。
     * * @param column String类型参数
     *
     * @return GroupBy类型返回值
     */
    public GroupBy groupby(String column) {
        return new GroupBy(this, column);
    }

    // ==================== 连接和合并 ====================

    /**
     * join方法。
     * * @param other DataFrame类型参数
     *
     * @param how String类型参数
     * @return DataFrame类型返回值
     */
    public DataFrame join(DataFrame other, String how) {
        if (other == null) {
            throw new IllegalArgumentException("join 的 other 不能为空");
        }
        String mode = normalizeJoinHow(how);
        Map<String, List<Integer>> leftMap = new LinkedHashMap<>();
        for (int i = 0; i < this.nRows(); i++) {
            leftMap.computeIfAbsent(this.index.get(i), k -> new ArrayList<>()).add(i);
        }
        Map<String, List<Integer>> rightMap = new LinkedHashMap<>();
        for (int i = 0; i < other.nRows(); i++) {
            rightMap.computeIfAbsent(other.index.get(i), k -> new ArrayList<>()).add(i);
        }

        Set<String> usedNames = new LinkedHashSet<>(this.columnNames);
        List<String> rightResultNames = new ArrayList<>();
        List<String> rightSourceNames = new ArrayList<>();
        for (String rcol : other.columnNames) {
            String name = uniqueColumnName(rcol, usedNames);
            usedNames.add(name);
            rightSourceNames.add(rcol);
            rightResultNames.add(name);
        }

        List<int[]> pairs = new ArrayList<>();
        boolean[] rightMatched = new boolean[other.nRows()];
        if (mode.equals("right")) {
            for (int ri = 0; ri < other.nRows(); ri++) {
                List<Integer> matches = leftMap.get(other.index.get(ri));
                if (matches != null && !matches.isEmpty()) {
                    for (int li : matches) {
                        pairs.add(new int[]{li, ri});
                        rightMatched[ri] = true;
                    }
                } else {
                    pairs.add(new int[]{-1, ri});
                }
            }
        } else {
            for (int li = 0; li < this.nRows(); li++) {
                List<Integer> matches = rightMap.get(this.index.get(li));
                if (matches != null && !matches.isEmpty()) {
                    for (int ri : matches) {
                        pairs.add(new int[]{li, ri});
                        rightMatched[ri] = true;
                    }
                } else if (mode.equals("left") || mode.equals("outer")) {
                    pairs.add(new int[]{li, -1});
                }
            }
            if (mode.equals("outer")) {
                for (int ri = 0; ri < other.nRows(); ri++) {
                    if (!rightMatched[ri]) {
                        pairs.add(new int[]{-1, ri});
                    }
                }
            }
        }

        Map<String, List<Double>> out = new LinkedHashMap<>();
        for (String col : this.columnNames) {
            out.put(col, new ArrayList<>());
        }
        for (String name : rightResultNames) {
            out.put(name, new ArrayList<>());
        }
        String[] labels = new String[pairs.size()];
        for (int p = 0; p < pairs.size(); p++) {
            int li = pairs.get(p)[0];
            int ri = pairs.get(p)[1];
            for (String col : this.columnNames) {
                double val = li >= 0 ? this.get(col).toArray()[li] : Double.NaN;
                out.get(col).add(val);
            }
            for (int k = 0; k < rightResultNames.size(); k++) {
                double val = ri >= 0 ? other.get(rightSourceNames.get(k)).toArray()[ri] : Double.NaN;
                out.get(rightResultNames.get(k)).add(val);
            }
            if (li >= 0) {
                labels[p] = this.index.get(li);
            } else {
                labels[p] = other.index.get(ri);
            }
        }
        return dataframeFromLists(out, labels);
    }

    /**
     * toArray方法。
     *
     * @return double[][]类型返回值
     */
    public double[][] toArray() {
        double[][] result = new double[this.nRows()][this.nCols()];
        for (int i = 0; i < this.nRows(); i++) {
            for (int j = 0; j < this.columnNames.size(); j++) {
                String col = this.columnNames.get(j);
                result[i][j] = this.columns.get(col).toArray()[i];
            }
        }
        return result;
    }

    // ==================== 数据导出 ====================

    /**
     * toMap方法。
     *
     * @return Map<String, double[]>类型返回值
     */
    public Map<String, double[]> toMap() {
        Map<String, double[]> result = new LinkedHashMap<>();
        for (String col : this.columnNames) {
            result.put(col, this.columns.get(col).toArray());
        }
        return result;
    }

    /**
     * toCSV方法。
     *
     * @return String类型返回值
     */
    public String toCSV() {
        StringBuilder sb = new StringBuilder();

        // 表头
        sb.append(String.join(",", this.columnNames)).append("\n");

        // 数据行
        for (int i = 0; i < this.nRows(); i++) {
            List<String> row = new ArrayList<>();
            for (String col : this.columnNames) {
                row.add(String.valueOf(this.columns.get(col).toArray()[i]));
            }
            sb.append(String.join(",", row)).append("\n");
        }

        return sb.toString();
    }

    /**
     * toJSON方法。
     *
     * @return String类型返回值
     */
    public String toJSON() {
        StringBuilder sb = new StringBuilder();
        sb.append("[");

        for (int i = 0; i < this.nRows(); i++) {
            if (i > 0) sb.append(",");
            sb.append("{");

            List<String> fields = new ArrayList<>();
            for (String col : this.columnNames) {
                double val = this.columns.get(col).toArray()[i];
                fields.add("\"" + col + "\":" + val);
            }
            sb.append(String.join(",", fields));
            sb.append("}");
        }

        sb.append("]");
        return sb.toString();
    }

    @Override
    /**
     * toString方法。
     * @return String类型返回值
     */
    public String toString() {
        StringBuilder sb = new StringBuilder();

        // 基本信息
        sb.append("DataFrame(").append(this.nRows()).append(" rows x ").append(this.nCols()).append(" columns)\n");

        // 列名
        sb.append("Columns: ").append(String.join(", ", this.columnNames)).append("\n");

        // 打印前几行
        int displayRows = Math.min(this.nRows(), 10);
        for (int i = 0; i < displayRows; i++) {
            sb.append(this.index.get(i)).append(" ");
            for (String col : this.columnNames) {
                sb.append(this.columns.get(col).toArray()[i]).append(" ");
            }
            sb.append("\n");
        }

        if (this.nRows() > 10) {
            sb.append("... (").append(this.nRows() - 10).append(" more rows)\n");
        }

        return sb.toString();
    }

    // ==================== 描述和打印 ====================

    /**
     * print方法。
     */
    public void print() {
        System.out.println(this.toString());
    }

    /**
     * info方法。
     */
    public void info() {
        System.out.println("<class 'util-math.DataFrame'>");
        System.out.println("RangeIndex: " + this.nRows() + " entries, 0 to " + (this.nRows() - 1));
        System.out.println("Data columns (total " + this.nCols() + " columns):");
        System.out.println(" #   Column  Non-Null Count  Dtype");
        System.out.println("---  ------  --------------  -----");
        for (int i = 0; i < this.columnNames.size(); i++) {
            String col = this.columnNames.get(i);
            System.out.printf(" %d   %s  %d non-null     float64%n", i, col, this.nRows());
        }
    }

    /**
     * GroupBy类。
     */
    public class GroupBy {
        private DataFrame df;
        private String column;
        private Map<Double, List<Integer>> groups;

        /**
         * GroupBy方法。
         * * @param df DataFrame类型参数
         *
         * @param column String类型参数
         */
        public GroupBy(DataFrame df, String column) {
            this.df = df;
            this.column = column;
            this.groups = new HashMap<>();

            Series series = df.get(column);
            double[] values = series.toArray();
            for (int i = 0; i < values.length; i++) {
                groups.computeIfAbsent(values[i], k -> new ArrayList<>()).add(i);
            }
        }

        /**
         * sum方法。
         *
         * @return DataFrame类型返回值
         */
        public DataFrame sum() {
            return aggregate(Series::sum);
        }

        /**
         * mean方法。
         *
         * @return DataFrame类型返回值
         */
        public DataFrame mean() {
            return aggregate(Series::mean);
        }

        /**
         * count方法。
         *
         * @return DataFrame类型返回值
         */
        public DataFrame count() {
            return aggregate(series -> Double.valueOf(series.count()));
        }

        /**
         * min方法。
         *
         * @return DataFrame类型返回值
         */
        public DataFrame min() {
            return aggregate(Series::min);
        }

        /**
         * max方法。
         *
         * @return DataFrame类型返回值
         */
        public DataFrame max() {
            return aggregate(Series::max);
        }

        /**
         * std方法。
         *
         * @return DataFrame类型返回值
         */
        public DataFrame std() {
            return aggregate(Series::std);
        }

        /**
         * var方法。
         *
         * @return DataFrame类型返回值
         */
        public DataFrame var() {
            return aggregate(Series::var);
        }

        private DataFrame aggregate(Function<Series, Double> aggFunc) {
            List<String> groupKeys = new ArrayList<>();
            List<Double> groupValues = new ArrayList<>();

            for (Map.Entry<Double, List<Integer>> entry : groups.entrySet()) {
                groupKeys.add(String.valueOf(entry.getKey()));
                groupValues.add(entry.getKey());
            }

            Map<String, double[]> resultData = new LinkedHashMap<>();
            resultData.put(column, groupValues.stream().mapToDouble(Double::doubleValue).toArray());

            for (String col : df.columnNames) {
                if (col.equals(column)) continue;

                double[] aggValues = new double[groups.size()];
                int i = 0;
                for (List<Integer> indices : groups.values()) {
                    double[] groupData = new double[indices.size()];
                    Series series = df.get(col);
                    for (int j = 0; j < indices.size(); j++) {
                        groupData[j] = series.toArray()[indices.get(j)];
                    }
                    Series groupSeries = new Series(groupData);
                    aggValues[i++] = aggFunc.apply(groupSeries);
                }
                resultData.put(col, aggValues);
            }

            return new DataFrame(resultData, groupKeys.toArray(new String[0]));
        }
    }

    // ==================== query 表达式解析 ====================

    private interface QueryExpr {
        double eval(Map<String, Double> row);
    }

    private static final class QueryParser {
        private final List<String> tokens;
        private int pos;

        QueryParser(String expression) {
            this.tokens = tokenize(expression);
            this.pos = 0;
        }

        QueryExpr parse() {
            if (tokens.isEmpty()) {
                throw new IllegalArgumentException("query 表达式不能为空");
            }
            QueryExpr expr = parseOr();
            if (pos != tokens.size()) {
                throw new IllegalArgumentException("query 表达式存在无法解析的内容: " + tokens.get(pos));
            }
            return expr;
        }

        private static List<String> tokenize(String expression) {
            List<String> result = new ArrayList<>();
            int i = 0;
            int n = expression.length();
            while (i < n) {
                char c = expression.charAt(i);
                if (Character.isWhitespace(c)) {
                    i++;
                    continue;
                }
                if (c == '\'' || c == '"') {
                    char quote = c;
                    i++;
                    StringBuilder sb = new StringBuilder();
                    // 用带引号前缀的 token 标记字符串
                    sb.append(quote);
                    while (i < n && expression.charAt(i) != quote) {
                        char ch = expression.charAt(i++);
                        if (ch == '\\' && i < n) {
                            ch = expression.charAt(i++);
                        }
                        sb.append(ch);
                    }
                    if (i >= n) {
                        throw new IllegalArgumentException("query 字符串字面量缺少结束引号");
                    }
                    i++;
                    result.add(sb.toString());
                    continue;
                }
                if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(expression.charAt(i + 1)))) {
                    int start = i++;
                    while (i < n) {
                        char ch = expression.charAt(i);
                        if (Character.isDigit(ch) || ch == '.' || ch == 'e' || ch == 'E'
                                || ((ch == '+' || ch == '-') && i > start && (expression.charAt(i - 1) == 'e' || expression.charAt(i - 1) == 'E'))) {
                            i++;
                        } else {
                            break;
                        }
                    }
                    result.add(expression.substring(start, i));
                    continue;
                }
                if (Character.isLetter(c) || c == '_' || c == '$') {
                    int start = i++;
                    while (i < n) {
                        char ch = expression.charAt(i);
                        if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '$' || ch == '.') {
                            i++;
                        } else {
                            break;
                        }
                    }
                    result.add(expression.substring(start, i));
                    continue;
                }
                if (i + 1 < n) {
                    String two = expression.substring(i, i + 2);
                    if (two.equals("==") || two.equals("!=") || two.equals(">=") || two.equals("<=")
                            || two.equals("&&") || two.equals("||")) {
                        result.add(two);
                        i += 2;
                        continue;
                    }
                }
                if ("+-*/%><=!()&|".indexOf(c) >= 0) {
                    result.add(String.valueOf(c));
                    i++;
                    continue;
                }
                throw new IllegalArgumentException("query 表达式包含非法字符: " + c);
            }
            return result;
        }

        private boolean match(String... candidates) {
            if (pos >= tokens.size()) {
                return false;
            }
            String token = tokens.get(pos);
            for (String candidate : candidates) {
                if (token.equals(candidate) || (Character.isLetter(candidate.charAt(0)) && token.equalsIgnoreCase(candidate))) {
                    pos++;
                    return true;
                }
            }
            return false;
        }

        private String peek() {
            return pos < tokens.size() ? tokens.get(pos) : null;
        }

        private QueryExpr parseOr() {
            QueryExpr left = parseAnd();
            while (match("or", "||", "|")) {
                QueryExpr l = left;
                QueryExpr r = parseAnd();
                left = row -> {
                    boolean lv = truthy(l.eval(row));
                    boolean rv = truthy(r.eval(row));
                    return (lv || rv) ? 1.0 : 0.0;
                };
            }
            return left;
        }

        private QueryExpr parseAnd() {
            QueryExpr left = parseComparison();
            while (match("and", "&&", "&")) {
                QueryExpr l = left;
                QueryExpr r = parseComparison();
                left = row -> {
                    boolean lv = truthy(l.eval(row));
                    boolean rv = truthy(r.eval(row));
                    return (lv && rv) ? 1.0 : 0.0;
                };
            }
            return left;
        }

        private QueryExpr parseComparison() {
            QueryExpr left = parseAdditive();
            while (pos < tokens.size()) {
                String op = tokens.get(pos);
                if (!(op.equals("==") || op.equals("!=") || op.equals(">=") || op.equals("<=")
                        || op.equals(">") || op.equals("<") || op.equals("="))) {
                    break;
                }
                pos++;
                QueryExpr l = left;
                QueryExpr r = parseAdditive();
                if (op.equals("==") || op.equals("=")) {
                    left = row -> l.eval(row) == r.eval(row) ? 1.0 : 0.0;
                } else if (op.equals("!=")) {
                    left = row -> l.eval(row) != r.eval(row) ? 1.0 : 0.0;
                } else if (op.equals(">=")) {
                    left = row -> l.eval(row) >= r.eval(row) ? 1.0 : 0.0;
                } else if (op.equals("<=")) {
                    left = row -> l.eval(row) <= r.eval(row) ? 1.0 : 0.0;
                } else if (op.equals(">")) {
                    left = row -> l.eval(row) > r.eval(row) ? 1.0 : 0.0;
                } else {
                    left = row -> l.eval(row) < r.eval(row) ? 1.0 : 0.0;
                }
            }
            return left;
        }

        private QueryExpr parseAdditive() {
            QueryExpr left = parseMultiplicative();
            while (pos < tokens.size()) {
                String op = tokens.get(pos);
                if (!op.equals("+") && !op.equals("-")) {
                    break;
                }
                pos++;
                QueryExpr l = left;
                QueryExpr r = parseMultiplicative();
                if (op.equals("+")) {
                    left = row -> l.eval(row) + r.eval(row);
                } else {
                    left = row -> l.eval(row) - r.eval(row);
                }
            }
            return left;
        }

        private QueryExpr parseMultiplicative() {
            QueryExpr left = parseUnary();
            while (pos < tokens.size()) {
                String op = tokens.get(pos);
                if (!op.equals("*") && !op.equals("/") && !op.equals("%")) {
                    break;
                }
                pos++;
                QueryExpr l = left;
                QueryExpr r = parseUnary();
                if (op.equals("*")) {
                    left = row -> l.eval(row) * r.eval(row);
                } else if (op.equals("/")) {
                    left = row -> l.eval(row) / r.eval(row);
                } else {
                    left = row -> l.eval(row) % r.eval(row);
                }
            }
            return left;
        }

        private QueryExpr parseUnary() {
            if (match("!")) {
                QueryExpr operand = parseUnary();
                return row -> truthy(operand.eval(row)) ? 0.0 : 1.0;
            }
            if (match("not")) {
                QueryExpr operand = parseUnary();
                return row -> truthy(operand.eval(row)) ? 0.0 : 1.0;
            }
            if (match("-")) {
                QueryExpr operand = parseUnary();
                return row -> -operand.eval(row);
            }
            if (match("+")) {
                return parseUnary();
            }
            return parsePrimary();
        }

        private QueryExpr parsePrimary() {
            if (pos >= tokens.size()) {
                throw new IllegalArgumentException("query 表达式不完整");
            }
            String token = tokens.get(pos++);
            if (token.equals("(")) {
                QueryExpr expr = parseOr();
                if (pos >= tokens.size() || !tokens.get(pos).equals(")")) {
                    throw new IllegalArgumentException("query 表达式缺少右括号");
                }
                pos++;
                return expr;
            }
            if (!token.isEmpty() && (token.charAt(0) == '\'' || token.charAt(0) == '"')) {
                String value = token.substring(1);
                double num;
                try {
                    num = Double.parseDouble(value);
                } catch (NumberFormatException e) {
                    num = value.equalsIgnoreCase("true") ? 1.0 : (value.equalsIgnoreCase("false") ? 0.0 : Double.NaN);
                }
                final double v = num;
                return row -> v;
            }
            if (token.equalsIgnoreCase("true")) {
                return row -> 1.0;
            }
            if (token.equalsIgnoreCase("false")) {
                return row -> 0.0;
            }
            if (token.equalsIgnoreCase("null") || token.equalsIgnoreCase("nan")) {
                return row -> Double.NaN;
            }
            try {
                double number = Double.parseDouble(token);
                return row -> number;
            } catch (NumberFormatException ignored) {
                // identifier (column)
            }
            final String column = token;
            return row -> {
                Double value = row.get(column);
                if (value == null) {
                    // 大小写不敏感回退
                    for (Map.Entry<String, Double> entry : row.entrySet()) {
                        if (entry.getKey().equalsIgnoreCase(column)) {
                            return entry.getValue();
                        }
                    }
                    throw new IllegalArgumentException("Column not found in query: " + column);
                }
                return value;
            };
        }

        private static boolean truthy(double value) {
            return value != 0.0 && !Double.isNaN(value);
        }
    }
}
