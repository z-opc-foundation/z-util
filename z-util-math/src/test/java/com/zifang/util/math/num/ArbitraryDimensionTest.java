package com.zifang.util.math.num;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.random.Random;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 任意维度随机数 / Num / Nums 覆盖测试。
 */
public class ArbitraryDimensionTest {

    @Test
    public void numpyRandomSupports3DAnd4DShapes() {
        Random random = new Random(42L);

        NdArray r3 = random.rand(2, 3, 4);
        assertArrayEquals(new int[]{2, 3, 4}, r3.getShape().getDimensions());
        assertEquals(24, r3.size());
        for (double v : (double[]) r3.getData()) {
            assertTrue(v >= 0.0 && v < 1.0);
        }

        NdArray r4 = random.randn(2, 2, 3, 2);
        assertArrayEquals(new int[]{2, 2, 3, 2}, r4.getShape().getDimensions());
        assertEquals(24, r4.size());

        NdArray ints = random.randint(-5, 5, 2, 3, 4);
        assertArrayEquals(new int[]{2, 3, 4}, ints.getShape().getDimensions());
        for (double v : (double[]) ints.getData()) {
            assertTrue(v >= -5 && v < 5);
            assertEquals(Math.rint(v), v);
        }

        NdArray norm = random.normal(10.0, 0.5, 2, 3, 4);
        assertEquals(24, norm.size());
        assertArrayEquals(new int[]{2, 3, 4}, norm.getShape().getDimensions());

        NdArray uni = random.uniform(2.0, 4.0, 4, 2, 3);
        assertEquals(24, uni.size());
        assertArrayEquals(new int[]{4, 2, 3}, uni.getShape().getDimensions());
        for (double v : (double[]) uni.getData()) {
            assertTrue(v >= 2.0 && v < 4.0);
        }

        assertThrows(IllegalArgumentException.class, () -> random.rand(-1, 2));
        assertThrows(IllegalArgumentException.class, () -> random.randint(5, 5, 2, 2));
    }

    @Test
    public void numpyChoiceSupportsNoReplacementAndMultiDimNdArray() {
        Random random = new Random(7L);
        double[] source = {10.0, 20.0, 30.0, 40.0};
        NdArray sampled = random.choice(source, 4, false);
        assertEquals(4, sampled.size());
        Set<Double> values = new HashSet<>();
        for (double v : (double[]) sampled.getData()) {
            values.add(v);
        }
        assertEquals(4, values.size());

        assertThrows(IllegalArgumentException.class, () -> random.choice(source, 5, false));
        assertThrows(IllegalArgumentException.class, () -> random.choice(new double[]{1.0, 2.0}, -1, true));
        assertThrows(IllegalArgumentException.class, () -> random.choice(new double[0], 1, false));

        NdArray multi = NdArray.array(new int[]{1, 2, 3, 4, 5, 6}, DType.INT32)
                .reshape(2, 3);
        NdArray intSample = random.choice(multi, 3, false);
        assertEquals(3, intSample.size());
        assertEquals(DType.INT32, intSample.getDtype());
        assertTrue(intSample.getData() instanceof int[]);
        Set<Integer> intValues = new HashSet<>();
        for (int v : (int[]) intSample.getData()) {
            intValues.add(v);
        }
        assertEquals(3, intValues.size());
        for (int v : (int[]) intSample.getData()) {
            assertTrue(v >= 1 && v <= 6);
        }
        double one = random.choice(multi);
        assertTrue(one >= 1.0 && one <= 6.0);
    }

    @Test
    public void numRandomSupportsArbitraryDimensions() {
        NumRandom random = new NumRandom(11L);
        Num n3 = random.rand(2, 3, 4);
        assertArrayEquals(new int[]{2, 3, 4}, n3.shape());
        assertEquals(24, n3.size());
        assertEquals(3, n3.nDim());

        Num n4 = random.normal(1.0, 2.0, 2, 2, 2, 2);
        assertArrayEquals(new int[]{2, 2, 2, 2}, n4.shape());
        assertEquals(16, n4.size());

        Num ints = random.randint(0, 10, 2, 3, 4);
        assertArrayEquals(new int[]{2, 3, 4}, ints.shape());
        int[][][] nested = (int[][][]) ints.data();
        assertEquals(2, nested.length);
        assertEquals(3, nested[0].length);
        assertEquals(4, nested[0][0].length);
        for (int[][] plane : nested) {
            for (int[] row : plane) {
                for (int v : row) {
                    assertTrue(v >= 0 && v < 10);
                }
            }
        }

        Num choice = random.choice(new double[]{1, 2, 3, 4}, 4, false);
        assertEquals(4, choice.size());
        Set<Double> distinct = new HashSet<>();
        double[] flat = (double[]) random.choice(new double[]{1, 2, 3, 4}, 4, false).data();
        for (double v : flat) {
            distinct.add(v);
        }
        assertEquals(4, distinct.size());
        assertThrows(IllegalArgumentException.class, () -> random.choice(new double[]{1, 2}, 3, false));
    }

    @Test
    public void numSupportsArbitraryDimensionOperations() {
        Num zeros = Num.zeros(2, 3, 4);
        assertArrayEquals(new int[]{2, 3, 4}, zeros.shape());
        assertEquals(24, zeros.size());
        assertEquals(0.0, zeros.sum(), 0.0);

        Num fill = Num.fill(new int[]{2, 2, 3, 2}, 7.0);
        assertArrayEquals(new int[]{2, 2, 3, 2}, fill.shape());
        assertEquals(24, fill.size());
        double[][][][] four = (double[][][][]) fill.data();
        assertEquals(7.0, four[1][1][2][1]);

        // C 顺序 reshape 后真实数据重排
        Num base = Num.arange(0, 24, 1);
        Num reshaped = base.reshape(2, 3, 4);
        assertArrayEquals(new int[]{2, 3, 4}, reshaped.shape());
        double[][][] r = (double[][][]) reshaped.data();
        assertEquals(0.0, r[0][0][0]);
        assertEquals(11.0, r[0][2][3]);
        assertEquals(12.0, r[1][0][0]);
        assertEquals(23.0, r[1][2][3]);

        Num transposed = reshaped.transpose();
        assertArrayEquals(new int[]{4, 3, 2}, transposed.shape());
        double[][][] t = (double[][][]) transposed.data();
        assertEquals(0.0, t[0][0][0]);
        assertEquals(12.0, t[0][0][1]);
        assertEquals(1.0, t[1][0][0]);
        assertEquals(23.0, t[3][2][1]);

        Num sum = reshaped.add(1.0);
        assertArrayEquals(new int[]{2, 3, 4}, sum.shape());
        assertEquals(base.sum() + 24.0, sum.sum(), 0.0);

        Num mul = reshaped.multiply(2.0);
        assertEquals(base.sum() * 2.0, mul.sum(), 0.0);

        Num applied = reshaped.apply(v -> v * 2.0);
        assertArrayEquals(new int[]{2, 3, 4}, applied.shape());
        assertEquals(base.sum() * 2.0, applied.sum(), 0.0);

        Num other = Num.fill(new int[]{2, 3, 4}, 2.0);
        Num added = reshaped.add(other);
        assertEquals(base.sum() + 24.0 * 2.0, added.sum(), 0.0);
        assertThrows(IllegalArgumentException.class, () -> reshaped.add(Num.ones(2, 3)));
        assertThrows(IllegalArgumentException.class, () -> base.reshape(5, 5));
    }

    @Test
    public void numsSupportsArbitraryDimensionShapeCreationAndFill() {
        int[] shape = {2, 3, 4};
        Object[] values = new Object[24];
        for (int i = 0; i < values.length; i++) {
            values[i] = i;
        }
        Num num = Nums.array(shape, values, com.zifang.util.math.num.DType.FLOAT64);
        assertArrayEquals(shape, num.shape());
        assertEquals(24, num.size());
        double[][][] data = (double[][][]) num.data();
        assertEquals(0.0, data[0][0][0]);
        assertEquals(11.0, data[0][2][3]);
        assertEquals(12.0, data[1][0][0]);
        assertEquals(23.0, data[1][2][3]);

        Object[] replacement = new Object[24];
        for (int i = 0; i < replacement.length; i++) {
            replacement[i] = i + 100;
        }
        Num returned = Nums.fill(num, replacement);
        assertSame(num, returned);
        double[][][] replaced = (double[][][]) num.data();
        assertEquals(100.0, replaced[0][0][0]);
        assertEquals(123.0, replaced[1][2][3]);

        Num four = Nums.array(new int[]{2, 2, 2, 2}, com.zifang.util.math.num.DType.FLOAT64);
        assertArrayEquals(new int[]{2, 2, 2, 2}, four.shape());
        assertEquals(16, four.size());
        assertThrows(IllegalArgumentException.class, () -> Nums.array(shape, new Object[]{1, 2}, com.zifang.util.math.num.DType.FLOAT64));
    }
}
