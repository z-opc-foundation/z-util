package com.zifang.util.math.stats;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 描述性统计：均值、方差、标准差、分位数、偏度与峰度。
 */
public class DescriptiveStatistics {

    private final List<Double> values = new ArrayList<>();

    public DescriptiveStatistics() {
    }

    public DescriptiveStatistics(double[] data) {
        addValues(data);
    }

    public DescriptiveStatistics addValue(double value) {
        values.add(value);
        return this;
    }

    public DescriptiveStatistics addValues(double[] data) {
        for (double v : data) {
            values.add(v);
        }
        return this;
    }

    public long getN() {
        return values.size();
    }

    public double getSum() {
        double sum = 0.0;
        for (double v : values) {
            sum += v;
        }
        return sum;
    }

    public double getMean() {
        if (values.isEmpty()) {
            return Double.NaN;
        }
        return getSum() / values.size();
    }

    public double getVariance() {
        return variance(true);
    }

    public double getPopulationVariance() {
        return variance(false);
    }

    public double getStandardDeviation() {
        return Math.sqrt(getVariance());
    }

    public double getPopulationStandardDeviation() {
        return Math.sqrt(getPopulationVariance());
    }

    public double getMin() {
        if (values.isEmpty()) {
            return Double.NaN;
        }
        double min = Double.POSITIVE_INFINITY;
        for (double v : values) {
            min = Math.min(min, v);
        }
        return min;
    }

    public double getMax() {
        if (values.isEmpty()) {
            return Double.NaN;
        }
        double max = Double.NEGATIVE_INFINITY;
        for (double v : values) {
            max = Math.max(max, v);
        }
        return max;
    }

    public double getMedian() {
        return percentile(50.0);
    }

    /**
     * 线性插值分位数，p 取 0~100。
     */
    public double percentile(double p) {
        if (values.isEmpty()) {
            return Double.NaN;
        }
        if (p < 0.0 || p > 100.0) {
            throw new IllegalArgumentException("percentile must be in [0, 100]");
        }
        double[] sorted = sortedValues();
        if (sorted.length == 1) {
            return sorted[0];
        }
        double position = p / 100.0 * (sorted.length - 1);
        int lower = (int) Math.floor(position);
        int upper = (int) Math.ceil(position);
        double fraction = position - lower;
        return sorted[lower] + fraction * (sorted[upper] - sorted[lower]);
    }

    public double getSkewness() {
        long n = values.size();
        if (n < 3) {
            return Double.NaN;
        }
        double mean = getMean();
        double sd = getStandardDeviation();
        if (sd == 0.0) {
            return Double.NaN;
        }
        double sum = 0.0;
        for (double v : values) {
            double z = (v - mean) / sd;
            sum += z * z * z;
        }
        return n / ((double) (n - 1) * (n - 2)) * sum;
    }

    public double getKurtosis() {
        long n = values.size();
        if (n < 4) {
            return Double.NaN;
        }
        double mean = getMean();
        double sd = getStandardDeviation();
        if (sd == 0.0) {
            return Double.NaN;
        }
        double sum = 0.0;
        for (double v : values) {
            double z = (v - mean) / sd;
            sum += z * z * z * z;
        }
        double numerator = n * (n + 1.0) * sum;
        double denominator = (double) (n - 1) * (n - 2) * (n - 3);
        return numerator / denominator - 3.0 * (n - 1.0) * (n - 1.0) / ((double) (n - 2) * (n - 3));
    }

    public double getGeometricMean() {
        if (values.isEmpty()) {
            return Double.NaN;
        }
        double sumLog = 0.0;
        for (double v : values) {
            if (v <= 0.0) {
                return Double.NaN;
            }
            sumLog += Math.log(v);
        }
        return Math.exp(sumLog / values.size());
    }

    public double[] getValues() {
        double[] out = new double[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    private double[] sortedValues() {
        double[] arr = getValues();
        Arrays.sort(arr);
        return arr;
    }

    private double variance(boolean unbiased) {
        int n = values.size();
        if (n == 0 || (unbiased && n == 1)) {
            return Double.NaN;
        }
        double mean = getMean();
        double sum = 0.0;
        for (double v : values) {
            double d = v - mean;
            sum += d * d;
        }
        return unbiased ? sum / (n - 1.0) : sum / n;
    }
}
