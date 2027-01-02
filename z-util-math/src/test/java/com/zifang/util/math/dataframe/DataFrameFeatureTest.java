package com.zifang.util.math.dataframe;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataFrame 补全能力：fromCSV / merge / join / query / 非连续行选择。
 */
public class DataFrameFeatureTest {

    @Test
    public void fromCsvParsesQuotedMultilineAndHeaderless() {
        String csv = "name,age\n\"Alice\nSmith\",25\n\"Bob \"\"B\"\"\",30\nCharlie,\n";
        DataFrame df = DataFrame.fromCSV(csv);
        assertEquals(3, df.nRows());
        assertEquals(2, df.nCols());
        assertEquals(25.0, df.get("age").get(0));
        assertEquals(30.0, df.get("age").get(1));
        assertTrue(Double.isNaN(df.get("age").get(2)));
        assertTrue(Double.isNaN(df.get("name").get(0)));

        DataFrame empty = DataFrame.fromCSV("  ");
        assertEquals(0, empty.nRows());
        assertEquals(0, empty.nCols());
    }

    @Test
    public void mergeSupportsAllJoinModes() {
        Map<String, double[]> leftData = new LinkedHashMap<>();
        leftData.put("id", new double[]{1, 2, 3});
        leftData.put("lv", new double[]{10, 20, 30});
        DataFrame left = new DataFrame(leftData, new String[]{"l1", "l2", "l3"});

        Map<String, double[]> rightData = new LinkedHashMap<>();
        rightData.put("id", new double[]{2, 3, 4});
        rightData.put("lv", new double[]{200, 300, 400});
        DataFrame right = new DataFrame(rightData, new String[]{"r2", "r3", "r4"});

        DataFrame inner = DataFrame.merge(left, right, "id", "id", "inner");
        assertEquals(2, inner.nRows());
        assertArrayEquals(new double[]{2, 3}, inner.get("id").toArray(), 0.0);
        assertArrayEquals(new double[]{20, 30}, inner.get("lv").toArray(), 0.0);
        assertArrayEquals(new double[]{200, 300}, inner.get("lv_right").toArray(), 0.0);

        DataFrame leftJoin = DataFrame.merge(left, right, "id", "id", "left");
        assertEquals(3, leftJoin.nRows());
        assertArrayEquals(new double[]{1, 2, 3}, leftJoin.get("id").toArray(), 0.0);
        assertTrue(Double.isNaN(leftJoin.get("lv_right").get(0)));

        DataFrame rightJoin = DataFrame.merge(left, right, "id", "id", "right");
        assertEquals(3, rightJoin.nRows());
        assertArrayEquals(new double[]{2, 3, 4}, rightJoin.get("id").toArray(), 0.0);
        assertArrayEquals(new double[]{20, 30, Double.NaN}, rightJoin.get("lv").toArray(), 0.0);

        DataFrame outer = DataFrame.merge(left, right, "id", "id", "full");
        assertEquals(4, outer.nRows());
        assertArrayEquals(new double[]{1, 2, 3, 4}, outer.get("id").toArray(), 0.0);
        assertTrue(Double.isNaN(outer.get("lv").get(3)));
        assertTrue(Double.isNaN(outer.get("lv_right").get(0)));

        // 不同连接键列时两侧列都保留
        Map<String, double[]> rightKey = new LinkedHashMap<>();
        rightKey.put("rid", new double[]{2, 3});
        rightKey.put("rv", new double[]{7, 8});
        DataFrame crossKey = DataFrame.merge(left,
                new DataFrame(rightKey, new String[]{"x2", "x3"}), "id", "rid", "inner");
        assertEquals(2, crossKey.nRows());
        assertTrue(crossKey.columns().contains("rid"));
        assertArrayEquals(new double[]{7, 8}, crossKey.get("rv").toArray(), 0.0);

        assertThrows(IllegalArgumentException.class,
                () -> DataFrame.merge(left, right, "id", "id", "unknown"));
        assertThrows(IllegalArgumentException.class,
                () -> DataFrame.merge(left, right, "missing", "id", "inner"));
    }

    @Test
    public void joinSupportsAllModesAndDuplicateSuffix() {
        Map<String, double[]> leftData = new LinkedHashMap<>();
        leftData.put("lv", new double[]{1, 2, 3});
        DataFrame left = new DataFrame(leftData, new String[]{"a", "b", "c"});

        Map<String, double[]> rightData = new LinkedHashMap<>();
        rightData.put("lv", new double[]{10, 20, 30});
        DataFrame right = new DataFrame(rightData, new String[]{"b", "c", "d"});

        DataFrame inner = left.join(right, "inner");
        assertEquals(2, inner.nRows());
        assertArrayEquals(new double[]{2, 3}, inner.get("lv").toArray(), 0.0);
        assertArrayEquals(new double[]{10, 20}, inner.get("lv_right").toArray(), 0.0);
        assertEquals("b", inner.index().get(0));
        assertEquals("c", inner.index().get(1));

        DataFrame leftJoin = left.join(right, "left");
        assertEquals(3, leftJoin.nRows());
        assertEquals("a", leftJoin.index().get(0));
        assertTrue(Double.isNaN(leftJoin.get("lv_right").get(0)));

        DataFrame rightJoin = left.join(right, "right");
        assertEquals(3, rightJoin.nRows());
        assertArrayEquals(new double[]{10, 20, 30}, rightJoin.get("lv_right").toArray(), 0.0);
        assertArrayEquals(new double[]{2, 3, Double.NaN}, rightJoin.get("lv").toArray(), 0.0);

        DataFrame outer = left.join(right, "outer");
        assertEquals(4, outer.nRows());
        assertEquals("a", outer.index().get(0));
        assertEquals("b", outer.index().get(1));
        assertEquals("c", outer.index().get(2));
        assertEquals("d", outer.index().get(3));
        assertThrows(IllegalArgumentException.class, () -> left.join(null, "inner"));
        assertThrows(IllegalArgumentException.class, () -> left.join(right, "bad"));
    }

    @Test
    public void querySupportsComparisonsAndBooleanOperators() {
        Map<String, double[]> data = new LinkedHashMap<>();
        data.put("age", new double[]{18, 25, 35, 45});
        data.put("score", new double[]{60, 90, 80, 70});
        DataFrame df = new DataFrame(data, new String[]{"a", "b", "c", "d"});

        DataFrame q1 = df.query("age >= 25 && score > 70");
        assertEquals(2, q1.nRows());
        assertArrayEquals(new double[]{25, 35}, q1.get("age").toArray(), 0.0);
        assertEquals("b", q1.index().get(0));
        assertEquals("c", q1.index().get(1));

        DataFrame q2 = df.query("age < 20 || score >= 70 && age > 40");
        assertEquals(2, q2.nRows());
        assertArrayEquals(new double[]{18, 45}, q2.get("age").toArray(), 0.0);

        DataFrame q3 = df.query("(age + 5) * 2 >= 80 and not (score == 60)");
        assertEquals(2, q3.nRows());
        assertArrayEquals(new double[]{35, 45}, q3.get("age").toArray(), 0.0);

        assertThrows(IllegalArgumentException.class, () -> df.query("missing > 1"));
        assertThrows(IllegalArgumentException.class, () -> df.query(""));
    }

    @Test
    public void filterDropnaAndDropDuplicatesPreserveNonContiguousRows() {
        Map<String, double[]> data = new LinkedHashMap<>();
        data.put("grp", new double[]{1, 1, 2, 1, 2});
        data.put("val", new double[]{10, 20, Double.NaN, 40, 50});
        DataFrame df = new DataFrame(data, new String[]{"r0", "r1", "r2", "r3", "r4"});

        DataFrame filtered = df.filter(s -> s.get(0) > 15, "val");
        assertEquals(3, filtered.nRows());
        assertEquals("r1", filtered.index().get(0));
        assertEquals("r3", filtered.index().get(1));
        assertEquals("r4", filtered.index().get(2));
        assertArrayEquals(new double[]{1, 1, 2}, filtered.get("grp").toArray(), 0.0);

        DataFrame noNa = df.dropna();
        assertEquals(4, noNa.nRows());
        assertEquals("r0", noNa.index().get(0));
        assertEquals("r1", noNa.index().get(1));
        assertEquals("r3", noNa.index().get(2));
        assertEquals("r4", noNa.index().get(3));

        DataFrame dedup = df.dropDuplicates("grp");
        assertEquals(2, dedup.nRows());
        assertEquals("r0", dedup.index().get(0));
        assertEquals("r2", dedup.index().get(1));
        assertArrayEquals(new double[]{1, 2}, dedup.get("grp").toArray(), 0.0);
        assertTrue(Double.isNaN(dedup.get("val").get(1)));

        Map<String, double[]> dupData = new LinkedHashMap<>();
        dupData.put("a", new double[]{1, 1, 2, 1});
        dupData.put("b", new double[]{10, 20, 30, 10});
        DataFrame dup = new DataFrame(dupData, new String[]{"x0", "x1", "x2", "x3"});
        DataFrame allCols = dup.dropDuplicates();
        assertEquals(3, allCols.nRows());
        assertEquals("x0", allCols.index().get(0));
        assertEquals("x1", allCols.index().get(1));
        assertEquals("x2", allCols.index().get(2));
        assertThrows(IllegalArgumentException.class, () -> dup.dropDuplicates("missing"));

        DataFrame empty = df.filter(s -> false, "grp");
        assertEquals(0, empty.nRows());
        assertEquals(2, empty.nCols());
    }

    @Test
    public void addColumnDoesNotDuplicateColumnNames() {
        Map<String, double[]> data = new LinkedHashMap<>();
        data.put("a", new double[]{1, 2});
        DataFrame df = new DataFrame(data);
        df.addColumn("a", new double[]{3, 4});
        assertEquals(1, df.columns().size());
        assertArrayEquals(new double[]{3, 4}, df.get("a").toArray(), 0.0);
    }
}
