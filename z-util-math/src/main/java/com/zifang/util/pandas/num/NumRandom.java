package com.zifang.util.pandas.num;

import java.util.Random;
import java.util.function.DoubleSupplier;

/**
 * NumRandom 类 - 对标 numpy.random
 * 提供任意维度随机数生成功能
 */
public class NumRandom {

    private Random random;
    private long seed;

    private static final long DEFAULT_SEED = 42L;

    public NumRandom() {
        this(DEFAULT_SEED);
    }

    public NumRandom(long seed) {
        this.seed = seed;
        this.random = new Random(seed);
    }

    public static NumRandom getDefault() {
        return Nums.random;
    }

    /**
     * 校验形状：每一维都必须非负
     */
    private static void checkShape(int... shape) {
        for (int i = 0; i < shape.length; i++) {
            if (shape[i] < 0) {
                throw new IllegalArgumentException("形状第 " + i + " 维不能为负: " + shape[i]);
            }
        }
    }

    private static int total(int[] shape) {
        long total = 1;
        for (int dim : shape) {
            total *= dim;
            if (total > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("形状元素总数超过 int 上限");
            }
        }
        return (int) total;
    }

    private Num generateDouble(int[] shape, DoubleSupplier supplier) {
        if (shape.length == 0) {
            return new Num(new double[]{supplier.getAsDouble()});
        }
        double[] flat = new double[total(shape)];
        for (int i = 0; i < flat.length; i++) {
            flat[i] = supplier.getAsDouble();
        }
        Num result = new Num(flat);
        return shape.length == 1 ? result : result.reshape(shape);
    }

    private Num generateInt(int[] shape, int low, int high, int... ignored) {
        int range = high - low;
        if (range <= 0) {
            throw new IllegalArgumentException("high 必须大于 low");
        }
        if (shape.length == 0) {
            return new Num(new int[]{random.nextInt(range) + low});
        }
        int count = total(shape);
        int[] flat = new int[count];
        for (int i = 0; i < count; i++) {
            flat[i] = random.nextInt(range) + low;
        }
        if (shape.length == 1) {
            return new Num(flat);
        }
        // 反射构造任意维度的 int 嵌套数组，保持与原有二维 int[][] 行为一致
        Object nested = java.lang.reflect.Array.newInstance(int.class, shape);
        int[] cursor = {0};
        fillInt(nested, shape, 0, flat, cursor);
        return new Num(nested);
    }

    private static void fillInt(Object current, int[] shape, int dim, int[] flat, int[] cursor) {
        int length = shape[dim];
        if (dim == shape.length - 1) {
            for (int i = 0; i < length; i++) {
                java.lang.reflect.Array.setInt(current, i, flat[cursor[0]++]);
            }
            return;
        }
        for (int i = 0; i < length; i++) {
            fillInt(java.lang.reflect.Array.get(current, i), shape, dim + 1, flat, cursor);
        }
    }

    public static void setSeed(long seed) {
        Nums.random.seed(seed);
    }

    public void seed(long seed) {
        this.seed = seed;
        this.random.setSeed(seed);
    }

    public Num rand(int... shape) {
        checkShape(shape);
        return generateDouble(shape, random::nextDouble);
    }

    public Num randn(int... shape) {
        checkShape(shape);
        return generateDouble(shape, random::nextGaussian);
    }

    public Num randint(int low, int high, int... shape) {
        checkShape(shape);
        return generateInt(shape, low, high);
    }

    public double random() {
        return random.nextDouble();
    }

    public Num normal(double loc, double scale, int... shape) {
        checkShape(shape);
        return generateDouble(shape, () -> random.nextGaussian() * scale + loc);
    }

    public Num normal(int... shape) {
        return normal(0.0, 1.0, shape);
    }

    public Num uniform(double low, double high, int... shape) {
        checkShape(shape);
        return generateDouble(shape, () -> random.nextDouble() * (high - low) + low);
    }

    public Num uniform(int... shape) {
        return uniform(0.0, 1.0, shape);
    }

    public void shuffle(Num array) {
        if (array == null || array.data() == null) {
            throw new IllegalArgumentException("array 不能为空");
        }
        Object data = array.data();
        if (data instanceof double[]) {
            double[] arr = (double[]) data;
            for (int i = arr.length - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                double temp = arr[i];
                arr[i] = arr[j];
                arr[j] = temp;
            }
            return;
        }
        if (data instanceof int[]) {
            int[] arr = (int[]) data;
            for (int i = arr.length - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int temp = arr[i];
                arr[i] = arr[j];
                arr[j] = temp;
            }
            return;
        }
        // 多维/其他数值类型：在展平副本上打乱后写回 Num 的底层数组
        double[] flat = flatten(array.data());
        for (int i = flat.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            double temp = flat[i];
            flat[i] = flat[j];
            flat[j] = temp;
        }
        writeBack(array.data(), flat, new int[]{0});
    }

    private static double[] flatten(Object value) {
        java.util.List<Double> out = new java.util.ArrayList<>();
        collect(value, out);
        double[] result = new double[out.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = out.get(i);
        }
        return result;
    }

    private static void collect(Object value, java.util.List<Double> out) {
        if (value == null) {
            out.add(Double.NaN);
        } else if (!value.getClass().isArray()) {
            out.add(value instanceof Number ? ((Number) value).doubleValue() : Double.parseDouble(value.toString()));
        } else {
            int len = java.lang.reflect.Array.getLength(value);
            for (int i = 0; i < len; i++) {
                collect(java.lang.reflect.Array.get(value, i), out);
            }
        }
    }

    private static void writeBack(Object target, double[] flat, int[] cursor) {
        if (target instanceof double[]) {
            double[] arr = (double[]) target;
            for (int i = 0; i < arr.length; i++) {
                arr[i] = flat[cursor[0]++];
            }
        } else if (target instanceof int[]) {
            int[] arr = (int[]) target;
            for (int i = 0; i < arr.length; i++) {
                arr[i] = (int) flat[cursor[0]++];
            }
        } else {
            int len = java.lang.reflect.Array.getLength(target);
            for (int i = 0; i < len; i++) {
                Object child = java.lang.reflect.Array.get(target, i);
                if (child != null && child.getClass().isArray()) {
                    writeBack(child, flat, cursor);
                } else {
                    java.lang.reflect.Array.set(target, i, flat[cursor[0]++]);
                }
            }
        }
    }

    public Num permutation(int n) {
        if (n < 0) {
            throw new IllegalArgumentException("n 不能为负: " + n);
        }
        double[] arr = new double[n];
        for (int i = 0; i < n; i++) {
            arr[i] = i;
        }
        Num result = new Num(arr);
        shuffle(result);
        return result;
    }

    public Num permutation(Num array) {
        double[] flat = flatten(array.data());
        for (int i = flat.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            double temp = flat[i];
            flat[i] = flat[j];
            flat[j] = temp;
        }
        return new Num(flat).reshape(array.shape());
    }

    private int[] sampleIndices(int sourceLength, int size, boolean replace) {
        if (sourceLength <= 0) {
            throw new IllegalArgumentException("候选数组不能为空");
        }
        if (size < 0) {
            throw new IllegalArgumentException("size 不能为负: " + size);
        }
        if (!replace && size > sourceLength) {
            throw new IllegalArgumentException("不允许重复采样时 size(" + size + ") 不能大于候选元素数(" + sourceLength + ")");
        }
        int[] result = new int[size];
        if (replace) {
            for (int i = 0; i < size; i++) {
                result[i] = random.nextInt(sourceLength);
            }
            return result;
        }
        int[] pool = new int[sourceLength];
        for (int i = 0; i < sourceLength; i++) {
            pool[i] = i;
        }
        for (int i = 0; i < size; i++) {
            int j = i + random.nextInt(sourceLength - i);
            int tmp = pool[i];
            pool[i] = pool[j];
            pool[j] = tmp;
            result[i] = pool[i];
        }
        return result;
    }

    public Num choice(double[] array, int size, boolean replace) {
        if (array == null) {
            throw new IllegalArgumentException("候选数组不能为空");
        }
        int[] indices = sampleIndices(array.length, size, replace);
        double[] result = new double[size];
        for (int i = 0; i < size; i++) {
            result[i] = array[indices[i]];
        }
        return new Num(result);
    }

    public double choice(double[] array) {
        if (array == null || array.length == 0) {
            throw new IllegalArgumentException("候选数组不能为空");
        }
        return array[random.nextInt(array.length)];
    }
}
