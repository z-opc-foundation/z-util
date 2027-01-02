package com.zifang.util.math.window;

import com.zifang.util.math.series.Series;

import java.util.function.Function;

/**
 * Rolling 类 - 滚动窗口计算
 * 对标 pandas.Series.rolling
 */
public class Rolling {

    private final Series series;
    private final int window;
    private final int minPeriods;
    private final boolean center;

    public Rolling(Series series, int window) {
        this(series, window, window, false);
    }

    public Rolling(Series series, int window, int minPeriods, boolean center) {
        if (window <= 0) {
            throw new IllegalArgumentException("window must be >= 1");
        }
        if (minPeriods < 0) {
            throw new IllegalArgumentException("minPeriods must be >= 0");
        }
        this.series = series;
        this.window = window;
        this.minPeriods = minPeriods;
        this.center = center;
    }

    public Series mean() {
        return applyWindow(values -> {
            if (values.length == 0) return Double.NaN;
            double sum = 0;
            for (double v : values) sum += v;
            return sum / values.length;
        });
    }

    public Series sum() {
        return applyWindow(values -> {
            double sum = 0;
            for (double v : values) sum += v;
            return sum;
        });
    }

    public Series max() {
        return applyWindow(values -> {
            if (values.length == 0) return Double.NaN;
            double max = Double.NEGATIVE_INFINITY;
            for (double v : values) if (v > max) max = v;
            return max;
        });
    }

    public Series min() {
        return applyWindow(values -> {
            if (values.length == 0) return Double.NaN;
            double min = Double.POSITIVE_INFINITY;
            for (double v : values) if (v < min) min = v;
            return min;
        });
    }

    /** 标准差，pandas 默认 ddof=1。 */
    public Series std() {
        return std(1);
    }

    public Series std(int ddof) {
        return applyWindow(values -> {
            if (values.length == 0 || values.length <= ddof) return Double.NaN;
            double mean = 0;
            for (double v : values) mean += v;
            mean /= values.length;
            double sumSq = 0;
            for (double v : values) sumSq += (v - mean) * (v - mean);
            return Math.sqrt(sumSq / (values.length - ddof));
        });
    }

    /** 方差，pandas 默认 ddof=1。 */
    public Series var() {
        return var(1);
    }

    public Series var(int ddof) {
        return applyWindow(values -> {
            if (values.length == 0 || values.length <= ddof) return Double.NaN;
            double mean = 0;
            for (double v : values) mean += v;
            mean /= values.length;
            double sumSq = 0;
            for (double v : values) sumSq += (v - mean) * (v - mean);
            return sumSq / (values.length - ddof);
        });
    }

    public Series count() {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        for (int i = 0; i < data.length; i++) {
            int[] bounds = windowBounds(i, data.length);
            int count = 0;
            for (int j = bounds[0]; j < bounds[1]; j++) {
                if (!Double.isNaN(data[j])) count++;
            }
            result[i] = count >= minPeriods ? count : Double.NaN;
        }
        return new Series(result, series.index(), series.name(), null);
    }

    public Series apply(Function<Series, Double> func) {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        for (int i = 0; i < data.length; i++) {
            int[] bounds = windowBounds(i, data.length);
            int start = bounds[0], end = bounds[1];
            double[] windowData = new double[end - start];
            int validCount = 0;
            for (int j = start; j < end; j++) {
                if (!Double.isNaN(data[j])) windowData[validCount++] = data[j];
            }
            if (validCount >= minPeriods && validCount > 0) {
                double[] validData = new double[validCount];
                System.arraycopy(windowData, 0, validData, 0, validCount);
                result[i] = func.apply(new Series(validData));
            } else {
                result[i] = Double.NaN;
            }
        }
        return new Series(result, series.index(), series.name(), null);
    }

    private int[] windowBounds(int i, int n) {
        if (center) {
            int offset = (window - 1) / 2;
            int start = Math.max(0, i - window + 1 + offset);
            int end = Math.min(n, i + offset + 1);
            return new int[]{start, end};
        }
        int start = Math.max(0, i - window + 1);
        int end = Math.min(n, i + 1);
        return new int[]{start, end};
    }

    private Series applyWindow(Function<double[], Double> aggregator) {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        for (int i = 0; i < data.length; i++) {
            int[] bounds = windowBounds(i, data.length);
            int start = bounds[0], end = bounds[1];
            double[] windowData = new double[end - start];
            int validCount = 0;
            for (int j = start; j < end; j++) {
                if (!Double.isNaN(data[j])) windowData[validCount++] = data[j];
            }
            if (validCount >= minPeriods) {
                double[] validData = new double[validCount];
                System.arraycopy(windowData, 0, validData, 0, validCount);
                result[i] = aggregator.apply(validData);
            } else {
                result[i] = Double.NaN;
            }
        }
        return new Series(result, series.index(), series.name(), null);
    }
}
