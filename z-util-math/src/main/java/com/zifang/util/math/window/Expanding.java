package com.zifang.util.math.window;

import com.zifang.util.math.series.Series;

import java.util.function.Function;

/**
 * Expanding 类 - 扩展窗口计算
 * 对标 pandas.Series.expanding
 */
public class Expanding {

    private final Series series;
    private final int minPeriods;

    public Expanding(Series series) {
        this(series, 1);
    }

    public Expanding(Series series, int minPeriods) {
        if (minPeriods < 0) {
            throw new IllegalArgumentException("minPeriods must be >= 0");
        }
        this.series = series;
        this.minPeriods = minPeriods;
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
            int count = 0;
            for (int j = 0; j <= i; j++) if (!Double.isNaN(data[j])) count++;
            result[i] = count >= minPeriods ? count : Double.NaN;
        }
        return new Series(result, series.index(), series.name(), null);
    }

    public Series apply(Function<Series, Double> func) {
        return applyWindow(values -> {
            if (values.length == 0) return Double.NaN;
            return func.apply(new Series(values));
        });
    }

    private Series applyWindow(Function<double[], Double> aggregator) {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        for (int i = 0; i < data.length; i++) {
            double[] windowData = new double[i + 1];
            int validCount = 0;
            for (int j = 0; j <= i; j++) {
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
