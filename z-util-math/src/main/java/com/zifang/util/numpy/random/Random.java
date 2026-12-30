package com.zifang.util.numpy.random;

import com.zifang.util.numpy.DType;
import com.zifang.util.numpy.NdArray;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * Random 类 - 对标 numpy.random
 * 提供任意维度随机数生成功能，使用 NdArray 作为返回类型
 * 基于 pandas/num/NumRandom.java 风格
 */
public class Random {

    private java.util.Random random;
    private long seed;

    /**
     * 使用默认种子构造随机数生成器
     */
    public Random() {
        this.random = new java.util.Random();
    }

    /**
     * 使用指定种子构造随机数生成器
     *
     * @param seed 随机种子
     */
    public Random(long seed) {
        this.seed = seed;
        this.random = new java.util.Random(seed);
    }

    /**
     * 设置随机数种子
     *
     * @param seed 随机种子
     */
    public void seed(long seed) {
        this.seed = seed;
        this.random.setSeed(seed);
    }

    // ==================== 维度辅助 ====================

    private static int totalSize(int[] shape) {
        long total = 1;
        for (int i = 0; i < shape.length; i++) {
            if (shape[i] < 0) {
                throw new IllegalArgumentException("形状第 " + i + " 维不能为负: " + shape[i]);
            }
            total *= shape[i];
            if (total > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("形状元素总数超过 int 上限");
            }
        }
        return (int) total;
    }

    private NdArray generate(int[] shape, DoubleSupplier supplier) {
        int total = shape.length == 0 ? 1 : totalSize(shape);
        double[] flat = new double[total];
        for (int i = 0; i < total; i++) {
            flat[i] = supplier.getAsDouble();
        }
        NdArray result = NdArray.array(flat, DType.FLOAT64);
        if (shape.length > 1) {
            result = result.reshape(shape);
        }
        return result;
    }

    // ==================== 简单随机数据 ====================

    /**
     * 生成 [0, 1) 之间的随机浮点数，类似于 numpy.random.rand()
     *
     * @param shape 数组形状，如传入 3 或 3,4 或 2,3,4
     * @return 指定形状的随机数 NdArray
     */
    public NdArray rand(int... shape) {
        return generate(shape, random::nextDouble);
    }

    /**
     * 生成标准正态分布的随机数，类似于 numpy.random.randn()
     *
     * @param shape 数组形状
     * @return 指定形状的标准正态分布随机数 NdArray
     */
    public NdArray randn(int... shape) {
        return generate(shape, random::nextGaussian);
    }

    /**
     * 生成 [low, high) 之间的随机整数，类似于 numpy.random.randint()
     *
     * @param low   最小值（包含）
     * @param high  最大值（不包含）
     * @param shape 数组形状
     * @return 指定形状的随机整数 NdArray
     */
    public NdArray randint(int low, int high, int... shape) {
        if (high <= low) {
            throw new IllegalArgumentException("high 必须大于 low: low=" + low + ", high=" + high);
        }
        return generate(shape, () -> (double) (random.nextInt(high - low) + low));
    }

    /**
     * 生成随机浮点数 [0.0, 1.0)，类似于 numpy.random.random()
     *
     * @return 随机浮点数
     */
    public double random() {
        return random.nextDouble();
    }

    // ==================== 分布 ====================

    /**
     * 生成正态分布随机数，类似于 numpy.random.normal()
     *
     * @param loc   正态分布的均值（μ）
     * @param scale 正态分布的标准差（σ）
     * @param shape 数组形状
     * @return 指定形状的正态分布随机数 NdArray
     */
    public NdArray normal(double loc, double scale, int... shape) {
        return generate(shape, () -> random.nextGaussian() * scale + loc);
    }

    /**
     * 生成标准正态分布随机数，均值为 0，标准差为 1
     *
     * @param shape 数组形状
     * @return 指定形状的标准正态分布随机数 NdArray
     */
    public NdArray normal(int... shape) {
        return normal(0.0, 1.0, shape);
    }

    /**
     * 生成均匀分布随机数，类似于 numpy.random.uniform()
     *
     * @param low   均匀分布的下界（包含）
     * @param high  均匀分布的上界（不包含）
     * @param shape 数组形状
     * @return 指定形状的均匀分布随机数 NdArray
     */
    public NdArray uniform(double low, double high, int... shape) {
        return generate(shape, () -> random.nextDouble() * (high - low) + low);
    }

    /**
     * 生成 [0.0, 1.0) 区间上的均匀分布随机数
     *
     * @param shape 数组形状
     * @return 指定形状的均匀分布随机数 NdArray
     */
    public NdArray uniform(int... shape) {
        return uniform(0.0, 1.0, shape);
    }

    // ==================== 排列 ====================

    /**
     * 随机打乱数组顺序，类似于 numpy.random.shuffle()
     *
     * @param array 待打乱的 NdArray（原地修改）
     */
    public void shuffle(NdArray array) {
        Object data = array.getData();
        if (data instanceof double[]) {
            double[] arr = (double[]) data;
            for (int i = arr.length - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                double temp = arr[i];
                arr[i] = arr[j];
                arr[j] = temp;
            }
        } else if (data instanceof int[]) {
            int[] arr = (int[]) data;
            for (int i = arr.length - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int temp = arr[i];
                arr[i] = arr[j];
                arr[j] = temp;
            }
        } else if (data instanceof long[]) {
            long[] arr = (long[]) data;
            for (int i = arr.length - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                long temp = arr[i];
                arr[i] = arr[j];
                arr[j] = temp;
            }
        } else {
            throw new UnsupportedOperationException("shuffle 不支持的数组类型: " + (data == null ? "null" : data.getClass().getName()));
        }
    }

    /**
     * 返回一个随机排列，类似于 numpy.random.permutation()
     *
     * @param n 排列范围 [0, n)
     * @return 0 到 n-1 的随机排列 NdArray
     */
    public NdArray permutation(int n) {
        if (n < 0) {
            throw new IllegalArgumentException("n 不能为负: " + n);
        }
        double[] arr = new double[n];
        for (int i = 0; i < n; i++) {
            arr[i] = i;
        }
        NdArray result = NdArray.array(arr, DType.FLOAT64);
        shuffle(result);
        return result;
    }

    /**
     * 返回数组的随机排列（副本），类似于 numpy.random.permutation()
     *
     * @param array 输入 NdArray
     * @return 输入数组的随机排列副本 NdArray
     */
    public NdArray permutation(NdArray array) {
        NdArray result = array.copy();
        shuffle(result);
        return result;
    }

    // ==================== 采样 ====================

    private List<Integer> sampleIndices(int sourceLength, int size, boolean replace) {
        if (sourceLength <= 0) {
            throw new IllegalArgumentException("候选数组不能为空");
        }
        if (size < 0) {
            throw new IllegalArgumentException("size 不能为负: " + size);
        }
        if (!replace && size > sourceLength) {
            throw new IllegalArgumentException("不允许重复采样时 size(" + size + ") 不能大于候选元素数(" + sourceLength + ")");
        }
        List<Integer> indices = new ArrayList<>(size);
        if (replace) {
            for (int i = 0; i < size; i++) {
                indices.add(random.nextInt(sourceLength));
            }
            return indices;
        }
        // 部分 Fisher-Yates：在复制出来的索引池中交换，保证无重复且无偏
        int[] pool = new int[sourceLength];
        for (int i = 0; i < sourceLength; i++) {
            pool[i] = i;
        }
        for (int i = 0; i < size; i++) {
            int j = i + random.nextInt(sourceLength - i);
            int tmp = pool[i];
            pool[i] = pool[j];
            pool[j] = tmp;
            indices.add(pool[i]);
        }
        return indices;
    }

    /**
     * 从数组中随机选择元素，类似于 numpy.random.choice()
     *
     * @param array   候选数组
     * @param size    选择数量
     * @param replace 是否允许重复选择
     * @return 随机选择的 NdArray
     */
    public NdArray choice(double[] array, int size, boolean replace) {
        if (array == null) {
            throw new IllegalArgumentException("候选数组不能为空");
        }
        List<Integer> indices = sampleIndices(array.length, size, replace);
        double[] result = new double[size];
        for (int i = 0; i < size; i++) {
            result[i] = array[indices.get(i)];
        }
        return NdArray.array(result, DType.FLOAT64);
    }

    /**
     * 从数组中随机选择一个元素
     *
     * @param array 候选数组
     * @return 随机选择的元素
     */
    public double choice(double[] array) {
        if (array == null || array.length == 0) {
            throw new IllegalArgumentException("候选数组不能为空");
        }
        return array[random.nextInt(array.length)];
    }

    private static List<Object> flattenValues(NdArray array) {
        List<Object> values = new ArrayList<>();
        Object data = array.getData();
        if (data != null && data.getClass().isArray() && data instanceof Object[]) {
            flattenObject((Object[]) data, values);
        } else if (data != null && data.getClass().isArray()) {
            int len = Array.getLength(data);
            for (int i = 0; i < len; i++) {
                values.add(Array.get(data, i));
            }
        } else {
            values.add(data);
        }
        return values;
    }

    private static void flattenObject(Object[] source, List<Object> out) {
        for (Object item : source) {
            if (item instanceof Object[]) {
                flattenObject((Object[]) item, out);
            } else if (item != null && item.getClass().isArray()) {
                int len = Array.getLength(item);
                for (int i = 0; i < len; i++) {
                    out.add(Array.get(item, i));
                }
            } else {
                out.add(item);
            }
        }
    }

    private static double toDouble(Object value) {
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        if (value instanceof Boolean) {
            return ((Boolean) value) ? 1.0 : 0.0;
        }
        if (value instanceof Character) {
            return (Character) value;
        }
        if (value == null) {
            throw new IllegalArgumentException("候选数组包含 null，无法作为数值采样");
        }
        return Double.parseDouble(value.toString());
    }

    /**
     * 从 NdArray 中随机选择元素，类似于 numpy.random.choice()
     * <p>
     * 支持任意维度（按 C 顺序展平后采样）与常见数值数据类型。
     *
     * @param array   候选 NdArray
     * @param size    选择数量
     * @param replace 是否允许重复选择
     * @return 随机选择的 NdArray（一维，保留候选数组的 dtype）
     */
    public NdArray choice(NdArray array, int size, boolean replace) {
        if (array == null) {
            throw new IllegalArgumentException("候选 NdArray 不能为空");
        }
        List<Object> values = flattenValues(array);
        List<Integer> indices = sampleIndices(values.size(), size, replace);
        Object data = array.getData();
        Object sampled;
        if (data instanceof double[]) {
            double[] result = new double[size];
            for (int i = 0; i < size; i++) {
                result[i] = toDouble(values.get(indices.get(i)));
            }
            sampled = result;
        } else if (data instanceof int[]) {
            int[] result = new int[size];
            for (int i = 0; i < size; i++) {
                result[i] = (int) toDouble(values.get(indices.get(i)));
            }
            sampled = result;
        } else if (data instanceof long[]) {
            long[] result = new long[size];
            for (int i = 0; i < size; i++) {
                result[i] = (long) toDouble(values.get(indices.get(i)));
            }
            sampled = result;
        } else if (data instanceof float[]) {
            float[] result = new float[size];
            for (int i = 0; i < size; i++) {
                result[i] = (float) toDouble(values.get(indices.get(i)));
            }
            sampled = result;
        } else if (data instanceof short[]) {
            short[] result = new short[size];
            for (int i = 0; i < size; i++) {
                result[i] = (short) toDouble(values.get(indices.get(i)));
            }
            sampled = result;
        } else if (data instanceof byte[]) {
            byte[] result = new byte[size];
            for (int i = 0; i < size; i++) {
                result[i] = (byte) toDouble(values.get(indices.get(i)));
            }
            sampled = result;
        } else if (data instanceof boolean[]) {
            boolean[] result = new boolean[size];
            for (int i = 0; i < size; i++) {
                result[i] = toDouble(values.get(indices.get(i))) != 0.0;
            }
            sampled = result;
        } else {
            Object[] result = new Object[size];
            for (int i = 0; i < size; i++) {
                result[i] = values.get(indices.get(i));
            }
            sampled = result;
        }
        return NdArray.array(sampled, array.getDtype());
    }

    /**
     * 从 NdArray 中随机选择一个元素
     * <p>
     * 支持任意维度与常见数值类型，返回 double 以保持原有 API 兼容。
     *
     * @param array 候选 NdArray
     * @return 随机选择的元素
     */
    public double choice(NdArray array) {
        if (array == null) {
            throw new IllegalArgumentException("候选 NdArray 不能为空");
        }
        List<Object> values = flattenValues(array);
        if (values.isEmpty()) {
            throw new IllegalArgumentException("候选 NdArray 不能为空");
        }
        return toDouble(values.get(random.nextInt(values.size())));
    }
}
