package com.zifang.util.pandas.num;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;

/**
 * Num 类 - Java 版本的 numpy ndarray
 * 提供多维数组的创建、操作和计算功能
 */
public class Num {

    private Object array;
    private DType dType;
    private int[] shape;
    private int size;

    /**
     * 构造方法，从数组对象创建 Num 实例
     *
     * @param array 数组对象，支持任意嵌套层级的数值数组
     * @throws RuntimeException 如果传入参数不是数组类型
     */
    public Num(Object array) {
        if (array == null || !array.getClass().isArray()) {
            throw new RuntimeException("param is not an array");
        }
        this.array = array;
        this.dType = inferDType(array);
        this.shape = computeShape();
        this.size = computeSize();
    }

    /**
     * 内部构造：用于保留零长度维度等无法从数组结构反推的完整形状。
     */
    private Num(Object array, int[] shape) {
        this.array = array;
        this.dType = inferDType(array);
        this.shape = shape.clone();
        this.size = computeSize();
    }

    /**
     * 创建指定形状的全零数组，默认数据类型为 FLOAT64
     *
     * @param shape 数组形状，如 new int[]{3, 4} 表示 3x4 矩阵
     * @return 全零 Num 实例
     */
    public static Num zeros(int... shape) {
        return zeros(shape, DType.FLOAT64);
    }

    /**
     * 创建指定形状和数据类型的全零数组
     *
     * @param shape 数组形状
     * @param dtype 数据类型
     * @return 全零 Num 实例
     */
    public static Num zeros(int[] shape, DType dtype) {
        int[] normalized = validateShape(shape);
        Object array = createArray(normalized, dtype);
        return new Num(array, normalized);
    }

    /**
     * 创建指定形状的全一数组
     *
     * @param shape 数组形状
     * @return 全一 Num 实例
     */
    public static Num ones(int... shape) {
        return fill(shape, 1.0);
    }

    /**
     * 创建指定形状并用给定值填充的数组
     *
     * @param shape 数组形状
     * @param value 填充值
     * @return 填充后的 Num 实例
     */
    public static Num fill(int[] shape, double value) {
        int[] normalized = validateShape(shape);
        Object array = createNested(normalized);
        fillNested(array, value);
        return new Num(array, normalized);
    }

    /**
     * 生成指定范围的数组，类似于 numpy.arange()
     *
     * @param start 起始值（包含）
     * @param stop  结束值（不包含）
     * @param step  步长
     * @return 生成的 Num 实例
     */
    public static Num arange(double start, double stop, double step) {
        int size = (int) Math.ceil((stop - start) / step);
        double[] array = new double[size];
        for (int i = 0; i < size; i++) {
            array[i] = start + i * step;
        }
        return new Num(array);
    }

    /**
     * 生成从 0 到 stop 的数组，类似于 numpy.arange(stop)
     *
     * @param stop 结束值（不包含）
     * @return 生成的 Num 实例
     */
    public static Num arange(int stop) {
        return arange(0, stop, 1);
    }

    /**
     * 生成指定数量的等间隔数组，类似于 numpy.linspace()
     *
     * @param start 起始值
     * @param stop  结束值
     * @param num   样本数量
     * @return 生成的 Num 实例
     */
    public static Num linspace(double start, double stop, int num) {
        return linspace(start, stop, num, true);
    }

    /**
     * 生成指定数量的等间隔数组
     *
     * @param start    起始值
     * @param stop     结束值
     * @param num      样本数量
     * @param endpoint 是否包含结束值
     * @return 生成的 Num 实例
     */
    public static Num linspace(double start, double stop, int num, boolean endpoint) {
        double step = endpoint ? (stop - start) / (num - 1) : (stop - start) / num;
        double[] array = new double[num];
        for (int i = 0; i < num; i++) {
            array[i] = start + i * step;
        }
        return new Num(array);
    }

    /**
     * 创建单位矩阵，类似于 numpy.eye()
     *
     * @param i 矩阵维度（方阵边长）
     * @return 单位矩阵：主对角线上为 1.0，其余为 0.0
     * @throws IllegalArgumentException 如果维度为负
     */
    public static Num eye(int i) {
        if (i < 0) {
            throw new IllegalArgumentException("矩阵维度不能为负: " + i);
        }
        double[][] matrix = new double[i][i];
        for (int r = 0; r < i; r++) {
            matrix[r][r] = 1.0;
        }
        return new Num(matrix);
    }

    // ==================== 形状/底层数组工具 ====================

    private static int[] validateShape(int[] shape) {
        if (shape == null || shape.length == 0) {
            throw new IllegalArgumentException("形状不能为空");
        }
        int[] copy = shape.clone();
        long product = 1;
        for (int i = 0; i < copy.length; i++) {
            if (copy[i] < 0) {
                throw new IllegalArgumentException("形状第 " + i + " 维不能为负: " + copy[i]);
            }
            product *= copy[i];
            if (product > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("数组元素总数超过 int 上限: " + Arrays.toString(shape));
            }
        }
        return copy;
    }

    private static Object createArray(int[] shape, DType dtype) {
        return createNested(shape);
    }

    /**
     * 按形状创建嵌套 double 数组，支持任意维度（1D/2D/3D/4D...）。
     */
    private static Object createNested(int[] shape) {
        return Array.newInstance(double.class, shape);
    }

    private static void fillNested(Object array, double value) {
        if (array instanceof double[]) {
            Arrays.fill((double[]) array, value);
            return;
        }
        int length = Array.getLength(array);
        for (int i = 0; i < length; i++) {
            Object child = Array.get(array, i);
            if (child != null && child.getClass().isArray()) {
                fillNested(child, value);
            }
        }
    }

    private static double[] flattenValues(Object array) {
        List<Double> values = new ArrayList<>();
        collectValues(array, values);
        double[] result = new double[values.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = values.get(i);
        }
        return result;
    }

    private static void collectValues(Object value, List<Double> out) {
        if (value == null) {
            out.add(Double.NaN);
            return;
        }
        if (!value.getClass().isArray()) {
            out.add(asDouble(value));
            return;
        }
        int length = Array.getLength(value);
        for (int i = 0; i < length; i++) {
            collectValues(Array.get(value, i), out);
        }
    }

    private static double asDouble(Object value) {
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        if (value instanceof Boolean) {
            return ((Boolean) value) ? 1.0 : 0.0;
        }
        if (value instanceof Character) {
            return (Character) value;
        }
        if (value instanceof CharSequence) {
            try {
                return Double.parseDouble(value.toString());
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        throw new IllegalArgumentException("无法将值转换为 double: " + value);
    }

    /**
     * 按 C 顺序（行优先）把一维 values 重排为目标形状的嵌套 double 数组。
     */
    private static Object buildFromFlat(int[] shape, double[] flat) {
        Object array = Array.newInstance(double.class, shape);
        int[] cursor = {0};
        fillFlat(array, shape, 0, flat, cursor);
        return array;
    }

    private static void fillFlat(Object current, int[] shape, int dim, double[] flat, int[] cursor) {
        int length = shape[dim];
        if (dim == shape.length - 1) {
            for (int i = 0; i < length; i++) {
                Array.setDouble(current, i, flat[cursor[0]++]);
            }
            return;
        }
        for (int i = 0; i < length; i++) {
            Object child = Array.get(current, i);
            fillFlat(child, shape, dim + 1, flat, cursor);
        }
    }

    // ==================== 算术运算 ====================

    public Num add(Num other) {
        return elementWiseOp(other, (a, b) -> a + b);
    }

    public Num add(double scalar) {
        return elementWiseOp(scalar, (a, b) -> a + b);
    }

    public Num subtract(Num other) {
        return elementWiseOp(other, (a, b) -> a - b);
    }

    public Num subtract(double scalar) {
        return elementWiseOp(scalar, (a, b) -> a - b);
    }

    public Num multiply(Num other) {
        return elementWiseOp(other, (a, b) -> a * b);
    }

    public Num multiply(double scalar) {
        return elementWiseOp(scalar, (a, b) -> a * b);
    }

    // ==================== 统计方法 ====================

    public Num divide(Num other) {
        return elementWiseOp(other, (a, b) -> a / b);
    }

    public Num divide(double scalar) {
        return elementWiseOp(scalar, (a, b) -> a / b);
    }

    public Num pow(double exponent) {
        return elementWiseOp(exponent, Math::pow);
    }

    public double sum() {
        return reduce((a, b) -> a + b, 0.0);
    }

    public double mean() {
        return sum() / size;
    }

    public double max() {
        return reduce(Math::max, Double.NEGATIVE_INFINITY);
    }

    // ==================== 数组操作 ====================

    public double min() {
        return reduce(Math::min, Double.POSITIVE_INFINITY);
    }

    public double std() {
        return Math.sqrt(var());
    }

    public double var() {
        double mean = mean();
        return reduce((acc, val) -> acc + Math.pow(val - mean, 2), 0.0) / size;
    }

    // ==================== 数学函数 ====================

    /**
     * 重新调整数组形状，类似于 numpy.reshape()
     * <p>
     * 按 C 顺序重排真实数据（不只修改 shape 元信息），支持任意维度。
     *
     * @param newShape 新的形状
     * @return 形状改变后的 Num 实例
     * @throws IllegalArgumentException 如果新形状的元素总数与原数组不匹配
     */
    public Num reshape(int... newShape) {
        int[] normalized = validateShape(newShape);
        long newSize = 1;
        for (int dim : normalized) {
            newSize *= dim;
        }
        if (newSize != size) {
            throw new IllegalArgumentException("Cannot reshape array of size " + size + " into shape " + Arrays.toString(newShape));
        }
        double[] flat = flattenValues(array);
        Object rebuilt = buildFromFlat(normalized, flat);
        return new Num(rebuilt, normalized);
    }

    /**
     * 计算数组转置，类似于 numpy.transpose()
     * <p>
     * 对 N 维数组反转轴顺序（N=2 时即行列互换）。
     *
     * @return 转置后的 Num 实例
     */
    public Num transpose() {
        if (shape.length < 2) {
            return this;
        }
        int ndim = shape.length;
        int[] outShape = new int[ndim];
        for (int i = 0; i < ndim; i++) {
            outShape[i] = shape[ndim - 1 - i];
        }
        double[] flat = flattenValues(array);
        double[] reordered = new double[flat.length];
        // 原数组步长
        int[] strides = new int[ndim];
        strides[ndim - 1] = 1;
        for (int i = ndim - 2; i >= 0; i--) {
            strides[i] = strides[i + 1] * shape[i + 1];
        }
        int[] outCoords = new int[ndim];
        int total = flat.length;
        for (int linear = 0; linear < total; linear++) {
            int rem = linear;
            for (int d = ndim - 1; d >= 0; d--) {
                outCoords[d] = rem % outShape[d];
                rem /= outShape[d];
            }
            int inIndex = 0;
            for (int d = 0; d < ndim; d++) {
                int inCoord = outCoords[ndim - 1 - d];
                inIndex += inCoord * strides[d];
            }
            reordered[linear] = flat[inIndex];
        }
        Object result = buildFromFlat(outShape, reordered);
        return new Num(result, outShape);
    }

    /**
     * 将多维数组展平为一维数组，类似于 numpy.flatten()
     *
     * @return 展平后的 Num 实例
     */
    public Num flatten() {
        return reshape(size);
    }

    public Num sin() {
        return apply(Math::sin);
    }

    public Num cos() {
        return apply(Math::cos);
    }

    public Num tan() {
        return apply(Math::tan);
    }

    public Num exp() {
        return apply(Math::exp);
    }

    public Num log() {
        return apply(Math::log);
    }

    // ==================== 工具方法 ====================

    public Num log10() {
        return apply(Math::log10);
    }

    public Num sqrt() {
        return apply(Math::sqrt);
    }

    public Num abs() {
        return apply(Math::abs);
    }

    @Override
    public String toString() {
        return "Num(shape=" + Arrays.toString(shape) + ", dtype=" + dType + ", data=" + deepToString(array) + ")";
    }

    private static String deepToString(Object arr) {
        if (arr == null || !arr.getClass().isArray()) {
            return String.valueOf(arr);
        }
        int length = Array.getLength(arr);
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(deepToString(Array.get(arr, i)));
        }
        return sb.append(']').toString();
    }

    public int[] shape() {
        return shape.clone();
    }

    public int nDim() {
        return shape.length;
    }

    // ==================== 私有辅助方法 ====================

    public int size() {
        return size;
    }

    public DType dtype() {
        return dType;
    }

    public Object data() {
        return array;
    }

    private DType inferDType(Object array) {
        return DType.FLOAT64;
    }

    private int[] computeShape() {
        List<Integer> dims = new ArrayList<>();
        Object current = array;
        while (current.getClass().isArray()) {
            int length = Array.getLength(current);
            dims.add(length);
            if (length > 0) {
                current = Array.get(current, 0);
            } else {
                break;
            }
        }
        int[] result = new int[dims.size()];
        for (int i = 0; i < dims.size(); i++) {
            result[i] = dims.get(i);
        }
        return result;
    }

    private int computeSize() {
        return countElements(array);
    }

    private static int countElements(Object arr) {
        if (arr == null || !arr.getClass().isArray()) {
            return 1;
        }
        int length = Array.getLength(arr);
        int total = 0;
        for (int i = 0; i < length; i++) {
            total += countElements(Array.get(arr, i));
        }
        return total;
    }

    private Object copyArray() {
        return deepCopy(array);
    }

    private static Object deepCopy(Object source) {
        if (source == null || !source.getClass().isArray()) {
            return source;
        }
        int length = Array.getLength(source);
        Object copy = Array.newInstance(source.getClass().getComponentType(), length);
        for (int i = 0; i < length; i++) {
            Array.set(copy, i, deepCopy(Array.get(source, i)));
        }
        return copy;
    }

    private Num elementWiseOp(Num other, DoubleBinaryOperator op) {
        if (other == null) {
            throw new IllegalArgumentException("other 不能为空");
        }
        if (!Arrays.equals(shape, other.shape) || size != other.size) {
            throw new IllegalArgumentException("Shape mismatch for element-wise operation: "
                    + Arrays.toString(shape) + " vs " + Arrays.toString(other.shape));
        }
        double[] a = flattenValues(array);
        double[] b = flattenValues(other.array);
        if (a.length != b.length) {
            throw new IllegalArgumentException("元素数量不一致: " + a.length + " vs " + b.length);
        }
        double[] result = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            result[i] = op.applyAsDouble(a[i], b[i]);
        }
        return rebuilt(result);
    }

    private Num elementWiseOp(double scalar, DoubleBinaryOperator op) {
        double[] a = flattenValues(array);
        double[] result = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            result[i] = op.applyAsDouble(a[i], scalar);
        }
        return rebuilt(result);
    }

    private Num rebuilt(double[] flat) {
        if (shape.length == 0) {
            return new Num(flat);
        }
        Object result = buildFromFlat(shape, flat);
        return new Num(result, shape);
    }

    private double reduce(DoubleBinaryOperator op, double identity) {
        double[] values = flattenValues(array);
        double result = identity;
        for (double v : values) {
            result = op.applyAsDouble(result, v);
        }
        return result;
    }

    public Num apply(DoubleUnaryOperator op) {
        double[] a = flattenValues(array);
        double[] result = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            result[i] = op.applyAsDouble(a[i]);
        }
        return rebuilt(result);
    }
}
