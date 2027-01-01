package com.zifang.util.db.sharding.merge;

import com.zifang.util.db.sharding.ShardingException;
import com.zifang.util.db.sharding.sql.SqlStatement;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 结果归并引擎：
 * <ul>
 *   <li>聚合分组归并：GROUP BY 分组后 COUNT/SUM/AVG/MIN/MAX 归并</li>
 *   <li>AVG 由执行层改写为 SUM+COUNT 两列（后缀 {@code __sum}/{@code __count}），此处做最终相除</li>
 *   <li>无 GROUP BY 的聚合：单行合并</li>
 *   <li>普通查询：全量合并 → DISTINCT 去重 → ORDER BY 排序 → LIMIT/OFFSET 截断</li>
 * </ul>
 * 归并仅处理分片间「部分结果」的组合；每个分片内部仍由数据库完成 WHERE 过滤。
 */
public final class ResultMerger {

    private static final String AVG_SUM_PREFIX = "__avg_sum_";
    private static final String AVG_COUNT_PREFIX = "__avg_count_";

    private ResultMerger() {
    }

    public static String avgSumAlias(int itemIndex) {
        return AVG_SUM_PREFIX + itemIndex;
    }

    public static String avgCountAlias(int itemIndex) {
        return AVG_COUNT_PREFIX + itemIndex;
    }

    /**
     * 合并多个分片的查询结果。
     *
     * @param stmt    原始 SQL 语句模型（取 GROUP BY / ORDER BY / LIMIT / 聚合信息）
     * @param results 各分片返回的结果（列结构应一致，按首份为准）
     */
    public static QueryResult merge(SqlStatement stmt, List<QueryResult> results) {
        return merge(stmt, results, true);
    }

    /**
     * 合并多个分片的查询结果。
     *
     * @param applyPagination 是否在归并后再次应用 DISTINCT/ORDER BY/LIMIT；
     *                        单分片时数据库已处理分页，传入 false 避免二次截断
     */
    public static QueryResult merge(SqlStatement stmt, List<QueryResult> results, boolean applyPagination) {
        if (results == null || results.isEmpty()) {
            return QueryResult.empty();
        }
        List<QueryResult> nonEmpty = new ArrayList<QueryResult>();
        for (QueryResult r : results) {
            if (r != null) {
                nonEmpty.add(r);
            }
        }
        if (nonEmpty.isEmpty()) {
            return QueryResult.empty();
        }
        QueryResult merged;
        if (stmt != null && stmt.hasAggregation()) {
            merged = mergeAggregation(stmt, nonEmpty);
        } else {
            merged = mergeRows(nonEmpty);
        }
        if (applyPagination) {
            merged = applyDistinct(stmt, merged);
            merged = applyOrderBy(stmt, merged);
            merged = applyLimit(stmt, merged);
        }
        return merged;
    }

    // ------------------------------------------------------------------ 普通合并

    private static QueryResult mergeRows(List<QueryResult> results) {
        QueryResult first = results.get(0);
        List<List<Object>> rows = new ArrayList<List<Object>>();
        for (QueryResult r : results) {
            if (r.getColumns().size() != first.getColumns().size()) {
                throw new ShardingException("分片结果列数不一致: " + first.getColumns() + " vs " + r.getColumns());
            }
            rows.addAll(r.getRows());
        }
        return new QueryResult(first.getColumns(), rows);
    }

    // ------------------------------------------------------------------ 聚合归并

    private static QueryResult mergeAggregation(SqlStatement stmt, List<QueryResult> results) {
        QueryResult first = results.get(0);
        List<String> columns = first.getColumns();
        List<SqlStatement.SelectItem> items = stmt.getSelectItems();
        if (items.isEmpty()) {
            return mergeRows(results);
        }
        List<ColSpec> specs = buildSpecs(items, columns);
        if (specs == null) {
            return mergeRows(results);
        }
        List<String> outColumns = new ArrayList<String>(specs.size());
        for (ColSpec spec : specs) {
            outColumns.add(spec.outputName);
        }
        List<String> groupCols = stmt.getGroupBy();
        if (groupCols.isEmpty()) {
            List<Object> row = new ArrayList<Object>(specs.size());
            for (ColSpec spec : specs) {
                row.add(combine(spec, singleRowValues(results, spec)));
            }
            return new QueryResult(outColumns, Collections.singletonList(row));
        }
        List<Integer> groupIndexes = new ArrayList<Integer>();
        for (String g : groupCols) {
            int idx = resolveGroupIndex(g, first, items, specs);
            if (idx < 0) {
                throw new ShardingException("无法定位 GROUP BY 分组列索引: " + g + "，结果列: " + columns);
            }
            groupIndexes.add(idx);
        }
        Map<List<Object>, List<List<Object>>> groups = new LinkedHashMap<List<Object>, List<List<Object>>>();
        for (QueryResult r : results) {
            for (List<Object> src : r.getRows()) {
                List<Object> key = new ArrayList<Object>(groupIndexes.size());
                for (Integer gi : groupIndexes) {
                    key.add(normalizeKey(gi < src.size() ? src.get(gi) : null));
                }
                List<List<Object>> bucket = groups.get(key);
                if (bucket == null) {
                    bucket = new ArrayList<List<Object>>();
                    groups.put(key, bucket);
                }
                bucket.add(src);
            }
        }
        List<List<Object>> outRows = new ArrayList<List<Object>>();
        for (List<List<Object>> bucket : groups.values()) {
            List<Object> row = new ArrayList<Object>(specs.size());
            for (ColSpec spec : specs) {
                row.add(combine(spec, bucketValues(bucket, spec)));
            }
            outRows.add(row);
        }
        return new QueryResult(outColumns, outRows);
    }

    private static int resolveGroupIndex(String groupCol, QueryResult first,
                                         List<SqlStatement.SelectItem> items, List<ColSpec> specs) {
        int idx = first.indexOf(groupCol);
        if (idx >= 0) {
            return idx;
        }
        String normalizedGroup = normalizeExpr(groupCol);
        for (int i = 0; i < first.getColumns().size(); i++) {
            if (normalizeExpr(first.getColumns().get(i)).equals(normalizedGroup)) {
                return i;
            }
        }
        for (int i = 0; i < items.size(); i++) {
            SqlStatement.SelectItem item = items.get(i);
            if (item.getExpression() != null
                    && normalizeExpr(item.getExpression()).equals(normalizedGroup)) {
                idx = first.indexOf(item.getOutputName());
                if (idx < 0) {
                    for (int c = 0; c < first.getColumns().size(); c++) {
                        if (normalizeExpr(first.getColumns().get(c)).equals(normalizeExpr(item.getOutputName()))) {
                            idx = c;
                            break;
                        }
                    }
                }
                if (idx >= 0) {
                    return idx;
                }
                if (i < specs.size() && specs.get(i).indexA >= 0) {
                    return specs.get(i).indexA;
                }
            }
        }
        return -1;
    }

    private static String normalizeExpr(String text) {
        if (text == null) {
            return "";
        }
        String normalized = text.replaceAll("\\s+", "").toLowerCase();
        return normalized.replaceAll("[a-z0-9_]+\\.", "");
    }

    private static List<Object> singleRowValues(List<QueryResult> results, ColSpec spec) {
        List<Object> values = new ArrayList<Object>();
        for (QueryResult r : results) {
            if (r.rowCount() > 0) {
                List<Object> row = r.getRows().get(0);
                values.add(new BucketValue(row, spec));
            }
        }
        return values;
    }

    private static List<Object> bucketValues(List<List<Object>> bucket, ColSpec spec) {
        List<Object> values = new ArrayList<Object>(bucket.size());
        for (List<Object> row : bucket) {
            values.add(new BucketValue(row, spec));
        }
        return values;
    }

    /** 把每条分片行包装成「主值 + 可选 AVG 辅助计数」。 */
    private static final class BucketValue {
        final Object primary;
        final Object secondary;

        BucketValue(List<Object> row, ColSpec spec) {
            this.primary = spec.indexA < row.size() ? row.get(spec.indexA) : null;
            this.secondary = spec.indexB >= 0 && spec.indexB < row.size() ? row.get(spec.indexB) : null;
        }
    }

    /**
     * 根据 SELECT 列表与分片结果列映射出归并规格。
     * AVG 项对应两列（{@code __avg_sum_i}/{@code __avg_count_i}）。
     */
    private static List<ColSpec> buildSpecs(List<SqlStatement.SelectItem> items, List<String> columns) {
        List<ColSpec> specs = new ArrayList<ColSpec>();
        int col = 0;
        for (int itemIndex = 0; itemIndex < items.size(); itemIndex++) {
            SqlStatement.SelectItem item = items.get(itemIndex);
            String agg = item.getAggregate();
            boolean avg = "AVG".equals(agg);
            if (avg) {
                int sumIdx = -1;
                int countIdx = -1;
                String sumAlias = avgSumAlias(itemIndex);
                String countAlias = avgCountAlias(itemIndex);
                for (int i = 0; i < columns.size(); i++) {
                    if (columns.get(i).equalsIgnoreCase(sumAlias)) {
                        sumIdx = i;
                    } else if (columns.get(i).equalsIgnoreCase(countAlias)) {
                        countIdx = i;
                    }
                }
                if (sumIdx >= 0 && countIdx >= 0) {
                    specs.add(new ColSpec(item.getOutputName(), sumIdx, countIdx, "AVG", false, false));
                    col = Math.max(col, Math.max(sumIdx, countIdx) + 1);
                    continue;
                }
            }
            if (col >= columns.size()) {
                return null;
            }
            boolean avgUnrewritten = avg;
            specs.add(new ColSpec(item.getOutputName(), col, -1, agg,
                    item.isAggregateDistinct(), avgUnrewritten));
            col++;
        }
        return specs;
    }

    private static final class ColSpec {
        final String outputName;
        final int indexA;
        final int indexB;
        final String aggregate;
        final boolean distinct;
        final boolean avgUnrewritten;

        ColSpec(String outputName, int indexA, int indexB, String aggregate,
                boolean distinct, boolean avgUnrewritten) {
            this.outputName = outputName;
            this.indexA = indexA;
            this.indexB = indexB;
            this.aggregate = aggregate;
            this.distinct = distinct;
            this.avgUnrewritten = avgUnrewritten;
        }
    }

    private static Object combine(ColSpec spec, List<Object> values) {
        if (spec.aggregate == null) {
            for (Object v : values) {
                Object primary = unwrap(v);
                if (primary != null) {
                    return primary;
                }
            }
            return null;
        }
        if ("AVG".equals(spec.aggregate)) {
            if (spec.avgUnrewritten || spec.indexB < 0) {
                Object only = null;
                int nonNull = 0;
                for (Object v : values) {
                    Object p = unwrap(v);
                    if (p != null) {
                        nonNull++;
                        only = p;
                    }
                }
                if (nonNull == 0) {
                    return null;
                }
                if (nonNull == 1) {
                    return only;
                }
                throw new ShardingException("多分片未改写的 AVG（如 AVG(DISTINCT)）无法精确归并");
            }
            BigDecimal sum = BigDecimal.ZERO;
            long count = 0;
            boolean any = false;
            for (Object v : values) {
                BucketValue bv = (BucketValue) v;
                if (bv.primary != null) {
                    sum = sum.add(toDecimal(bv.primary));
                    any = true;
                }
                if (bv.secondary instanceof Number) {
                    count += ((Number) bv.secondary).longValue();
                }
            }
            if (!any || count <= 0) {
                return null;
            }
            return sum.divide(BigDecimal.valueOf(count), 10, BigDecimal.ROUND_HALF_UP);
        }
        List<Object> primaries = new ArrayList<Object>(values.size());
        for (Object v : values) {
            primaries.add(unwrap(v));
        }
        if ("COUNT".equals(spec.aggregate)) {
            if (spec.distinct) {
                Object only = null;
                int nonZero = 0;
                for (Object v : primaries) {
                    if (v instanceof Number && ((Number) v).longValue() != 0L) {
                        nonZero++;
                        only = v;
                    }
                }
                if (nonZero <= 1) {
                    return nonZero == 1 ? only : 0L;
                }
                throw new ShardingException("多分片 COUNT(DISTINCT) 无法精确归并");
            }
            long sum = 0;
            for (Object v : primaries) {
                if (v instanceof Number) {
                    sum += ((Number) v).longValue();
                }
            }
            return sum;
        }
        if ("SUM".equals(spec.aggregate)) {
            if (spec.distinct) {
                Object only = null;
                int nonNull = 0;
                boolean allZero = true;
                for (Object v : primaries) {
                    if (v != null) {
                        nonNull++;
                        only = v;
                        if (toDecimal(v).compareTo(BigDecimal.ZERO) != 0) {
                            allZero = false;
                        }
                    }
                }
                if (nonNull == 0) {
                    return null;
                }
                if (nonNull == 1 || allZero) {
                    return only;
                }
                throw new ShardingException("多分片 SUM(DISTINCT) 无法精确归并");
            }
            return sumNumbers(primaries);
        }
        if ("GROUP_CONCAT".equals(spec.aggregate)) {
            List<String> parts = new ArrayList<String>();
            for (Object v : primaries) {
                if (v != null) {
                    parts.add(String.valueOf(v));
                }
            }
            if (parts.isEmpty()) {
                return null;
            }
            if (parts.size() == 1 && !spec.distinct) {
                return parts.get(0);
            }
            StringBuilder sb = new StringBuilder();
            if (spec.distinct) {
                Set<String> seen = new LinkedHashSet<String>();
                for (String part : parts) {
                    for (String token : part.split(",")) {
                        if (token != null && !token.isEmpty()) {
                            seen.add(token);
                        }
                    }
                }
                for (String token : seen) {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(token);
                }
            } else {
                for (String part : parts) {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(part);
                }
            }
            return sb.toString();
        }
        if ("MAX".equals(spec.aggregate)) {
            Object best = null;
            for (Object v : primaries) {
                if (v != null && (best == null || compareValues(v, best) > 0)) {
                    best = v;
                }
            }
            return best;
        }
        if ("MIN".equals(spec.aggregate)) {
            Object best = null;
            for (Object v : primaries) {
                if (v != null && (best == null || compareValues(v, best) < 0)) {
                    best = v;
                }
            }
            return best;
        }
        for (Object v : primaries) {
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    private static Object unwrap(Object v) {
        return v instanceof BucketValue ? ((BucketValue) v).primary : v;
    }

    private static BigDecimal toDecimal(Object v) {
        if (v instanceof BigDecimal) {
            return (BigDecimal) v;
        }
        if (v instanceof Double || v instanceof Float) {
            return new BigDecimal(v.toString());
        }
        if (v instanceof Number) {
            return BigDecimal.valueOf(((Number) v).longValue());
        }
        try {
            return new BigDecimal(v.toString());
        } catch (NumberFormatException e) {
            throw new ShardingException("AVG 结果不是数字: " + v);
        }
    }

    private static Object sumNumbers(List<Object> values) {
        BigDecimal decimal = null;
        long integral = 0;
        boolean anyDecimal = false;
        boolean any = false;
        for (Object v : values) {
            if (v == null) {
                continue;
            }
            any = true;
            if (v instanceof BigDecimal || v instanceof Double || v instanceof Float) {
                anyDecimal = true;
                decimal = (decimal == null ? BigDecimal.ZERO : decimal).add(toDecimal(v));
            } else if (v instanceof Number) {
                integral += ((Number) v).longValue();
            } else {
                anyDecimal = true;
                decimal = (decimal == null ? BigDecimal.ZERO : decimal).add(toDecimal(v));
            }
        }
        if (!any) {
            return null;
        }
        if (anyDecimal) {
            return (decimal == null ? BigDecimal.ZERO : decimal).add(BigDecimal.valueOf(integral));
        }
        return integral;
    }

    private static Object normalizeKey(Object v) {
        if (v instanceof Number) {
            return new BigDecimal(v.toString()).stripTrailingZeros();
        }
        return v;
    }

    // ------------------------------------------------------------------ DISTINCT / ORDER BY / LIMIT

    private static QueryResult applyDistinct(SqlStatement stmt, QueryResult result) {
        if (stmt == null || !stmt.isDistinct() || result.rowCount() <= 1) {
            return result;
        }
        Set<List<Object>> seen = new LinkedHashSet<List<Object>>();
        List<List<Object>> rows = new ArrayList<List<Object>>();
        for (List<Object> row : result.getRows()) {
            List<Object> key = new ArrayList<Object>(row.size());
            for (Object v : row) {
                key.add(v instanceof Number ? normalizeKey(v) : v);
            }
            if (seen.add(key)) {
                rows.add(row);
            }
        }
        return new QueryResult(result.getColumns(), rows);
    }

    private static QueryResult applyOrderBy(SqlStatement stmt, QueryResult result) {
        if (stmt == null || !stmt.hasOrderBy() || result.rowCount() <= 1) {
            return result;
        }
        final QueryResult base = result;
        final List<SortKey> keys = new ArrayList<SortKey>();
        for (SqlStatement.OrderItem item : stmt.getOrderBy()) {
            int idx = base.indexOf(item.getColumn());
            if (idx < 0) {
                // ORDER BY 聚合函数/表达式：按输出列名匹配
                idx = base.indexOf(replaceWhitespace(item.getColumn()));
            }
            if (idx >= 0) {
                keys.add(new SortKey(idx, item.isDescending()));
            }
        }
        if (keys.isEmpty()) {
            return result;
        }
        List<List<Object>> rows = new ArrayList<List<Object>>(result.getRows());
        Collections.sort(rows, new Comparator<List<Object>>() {
            @Override
            public int compare(List<Object> a, List<Object> b) {
                for (SortKey key : keys) {
                    Object va = key.index < a.size() ? a.get(key.index) : null;
                    Object vb = key.index < b.size() ? b.get(key.index) : null;
                    int c = compareValues(va, vb);
                    if (c != 0) {
                        return key.desc ? -c : c;
                    }
                }
                return 0;
            }
        });
        return new QueryResult(result.getColumns(), rows);
    }

    private static String replaceWhitespace(String text) {
        return text == null ? null : text.replaceAll("\\s+", " ").trim();
    }

    private static QueryResult applyLimit(SqlStatement stmt, QueryResult result) {
        if (stmt == null) {
            return result;
        }
        boolean hasLimit = stmt.isHasLimit() && stmt.getLimit() != null;
        int offset = stmt.getOffset() == null ? 0 : Math.max(0, stmt.getOffset());
        if (!hasLimit && offset == 0) {
            return result;
        }
        int limit = hasLimit ? stmt.getLimit() : Integer.MAX_VALUE;
        if (offset == 0 && limit >= result.rowCount()) {
            return result;
        }
        List<List<Object>> rows = result.getRows();
        int from = Math.min(offset, rows.size());
        int to = (int) Math.min((long) from + limit, rows.size());
        return new QueryResult(result.getColumns(), rows.subList(from, to));
    }

    // ------------------------------------------------------------------ 值比较

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static int compareValues(Object a, Object b) {
        if (a == b) {
            return 0;
        }
        if (a == null) {
            return -1;
        }
        if (b == null) {
            return 1;
        }
        if (a instanceof Number && b instanceof Number) {
            if ((a instanceof BigDecimal) || (b instanceof BigDecimal)
                    || a instanceof Double || a instanceof Float || b instanceof Double || b instanceof Float) {
                return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()));
            }
            if (a instanceof BigInteger || b instanceof BigInteger) {
                return new BigInteger(a.toString()).compareTo(new BigInteger(b.toString()));
            }
            return Long.compare(((Number) a).longValue(), ((Number) b).longValue());
        }
        if (a instanceof Comparable && a.getClass().isInstance(b)) {
            return ((Comparable) a).compareTo(b);
        }
        return String.valueOf(a).compareTo(String.valueOf(b));
    }

    private static final class SortKey {
        final int index;
        final boolean desc;

        SortKey(int index, boolean desc) {
            this.index = index;
            this.desc = desc;
        }
    }
}
