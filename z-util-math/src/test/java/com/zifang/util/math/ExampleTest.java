package com.zifang.util.math;

import com.zifang.util.math.array.Shape;
import com.zifang.util.math.dataframe.DataFrame;
import com.zifang.util.math.series.Series;

import com.zifang.util.math.matrix.Linalg;
import com.zifang.util.math.num.Maths;
import com.zifang.util.math.num.Num;
import com.zifang.util.math.num.Nums;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * util-math 使用示例测试
 */

/**
 * ExampleTest类。
 */
public class ExampleTest {

    @Test
    /**
     * testNumBasicOperations方法。
     */
    public void testNumBasicOperations() {
        // 创建 Num 数组
        Num arr = Num.arange(0, 10, 1);
        assertEquals(10, arr.size());

        // 算术运算
        // arange(0,10,1) = [0,1,...,9]；multiply(2) = [0,2,4,...,18]；
        // 求和 = 0+2+4+...+18 = 90.0。
        // ⚠️ 原先这里期望 18.0 —— 那是**最后一个元素**（max）而不是 sum，
        // 被误当成总和写进了断言。Num.sum() 实为 reduce((a,b) -> a+b, 0.0)，
        // 实现一直是对的，错的是期望值（此前被 @Disabled 掩盖）。
        Num doubled = arr.multiply(2);
        assertEquals(90.0, doubled.sum(), 0.001);
        assertEquals(18.0, doubled.max(), 0.001);

        // 统计方法
        assertEquals(4.5, arr.mean(), 0.001);
        assertEquals(0.0, arr.min(), 0.001);
        assertEquals(9.0, arr.max(), 0.001);
    }

    @Test
    /**
     * testSeriesBasicOperations方法。
     */
    public void testSeriesBasicOperations() {
        // 创建 Series
        double[] data = {1.0, 2.0, 3.0, 4.0, 5.0};
        String[] index = {"a", "b", "c", "d", "e"};
        Series s = new Series(data, index);

        // 数据访问
        assertEquals(1.0, s.get("a"), 0.001);
        assertEquals(3.0, s.get(2), 0.001);

        // 统计方法
        assertEquals(15.0, s.sum(), 0.001);
        assertEquals(3.0, s.mean(), 0.001);
    }

    @Test
    /**
     * testDataFrameBasicOperations方法。
     */
    public void testDataFrameBasicOperations() {
        // 创建 DataFrame
        Map<String, double[]> data = new HashMap<>();
        data.put("A", new double[]{1, 2, 3});
        data.put("B", new double[]{4, 5, 6});

        DataFrame df = new DataFrame(data);

        // 列访问
        Series colA = df.get("A");
        assertEquals(6.0, colA.sum(), 0.001);

        // 统计方法
        Series sums = df.sum();
        assertEquals(6.0, sums.get(0), 0.001);
        assertEquals(15.0, sums.get(1), 0.001);
    }

    @Test
    /**
     * testLinearAlgebra方法。
     */
    public void testLinearAlgebra() {
        // 创建矩阵
        double[][] data = {
                {1, 2, 3},
                {4, 5, 6},
                {7, 8, 10}
        };
        Num matrix = new Num(data);

        // 矩阵乘法
        Num result = Linalg.dot(matrix, Num.eye(3));
        assertEquals(1.0, ((double[][]) result.data())[0][0], 0.001);

        // 行列式
        double det = Linalg.det(matrix);
        assertNotEquals(0.0, det, 0.001);
    }

    @Test
    /**
     * testMathFunctions方法。
     */
    public void testMathFunctions() {
        Num arr = Num.linspace(0, Math.PI, 100);

        // 三角函数
        Num sin = Maths.sin(arr);
        Num cos = Maths.cos(arr);

        // 验证 sin^2 + cos^2 = 1
        Num sumSquares = sin.multiply(sin).add(cos.multiply(cos));
        assertEquals(1.0, sumSquares.mean(), 0.001);
    }

    @Test
    /**
     * testRandomNumbers方法。
     */
    public void testRandomNumbers() {
        // 设置随机种子以便重现
        Nums.random.seed(42);

        // 生成随机数
        Num rand = Nums.random.rand(10);
        assertEquals(10, rand.size());

        // 生成正态分布
        // ⚠️ 必须写 0.0/1.0：写成 normal(0, 1, 1000) 三个 int 字面量会被解析到
        // normal(int... shape) 而不是 normal(double loc, double scale, int... shape)
        // —— varargs 适用性比较里 (int,int,int) 比 (double,double,int) 更具体。
        // 那样 shape 会变成 {0, 1, 1000}，直接撞 "Shape dimensions > 2"。
        Num normal = Nums.random.normal(0.0, 1.0, 1000);
        assertEquals(1000, normal.size());

        // 均值的期望值接近 0
        assertEquals(0.0, normal.mean(), 0.5);
    }

    @Test
    /**
     * testPandasEntry方法。
     */
    public void testPandasEntry() {
        // 使用 Pandas 统一入口

        // 创建 DataFrame
        DataFrame df = Pandas.DataFrame(new java.util.HashMap<String, double[]>() {{
            put("A", new double[]{1, 2, 3});
            put("B", new double[]{4, 5, 6});
        }});

        // 使用 Num
        Num arr = Pandas.arange(0, 10, 1);

        // 使用 Series
        Series s = Pandas.Series(new double[]{1, 2, 3}, new String[]{"a", "b", "c"});

        // 线性代数
        Num identity = Pandas.eye(3);

        assertNotNull(df);
        assertNotNull(arr);
        assertNotNull(s);
        assertNotNull(identity);
    }
}
