package com.zifang.util.math.stats;

import com.zifang.util.math.distribution.StudentTDistribution;

/**
 * t 检验：单样本、独立双样本（假定方差齐性）与配对样本。
 */
public final class TTest {

    private TTest() {
    }

    public static double oneSampleT(double[] sample, double mu) {
        if (sample == null || sample.length < 2) {
            throw new IllegalArgumentException("need at least two observations");
        }
        DescriptiveStatistics stats = new DescriptiveStatistics(sample);
        return (stats.getMean() - mu) / (stats.getStandardDeviation() / Math.sqrt(sample.length));
    }

    public static double oneSamplePValue(double[] sample, double mu) {
        double t = oneSampleT(sample, mu);
        StudentTDistribution distribution = new StudentTDistribution(sample.length - 1);
        return 2.0 * (1.0 - distribution.cdf(Math.abs(t)));
    }

    public static double twoSampleT(double[] sample1, double[] sample2) {
        if (sample1 == null || sample2 == null || sample1.length < 2 || sample2.length < 2) {
            throw new IllegalArgumentException("each sample needs at least two observations");
        }
        DescriptiveStatistics s1 = new DescriptiveStatistics(sample1);
        DescriptiveStatistics s2 = new DescriptiveStatistics(sample2);
        int n1 = sample1.length;
        int n2 = sample2.length;
        double pooledVariance = ((n1 - 1.0) * s1.getVariance() + (n2 - 1.0) * s2.getVariance()) / (n1 + n2 - 2.0);
        return (s1.getMean() - s2.getMean()) / Math.sqrt(pooledVariance * (1.0 / n1 + 1.0 / n2));
    }

    public static double twoSamplePValue(double[] sample1, double[] sample2) {
        double t = twoSampleT(sample1, sample2);
        int df = sample1.length + sample2.length - 2;
        StudentTDistribution distribution = new StudentTDistribution(df);
        return 2.0 * (1.0 - distribution.cdf(Math.abs(t)));
    }

    public static double pairedT(double[] before, double[] after) {
        if (before == null || after == null || before.length != after.length || before.length < 2) {
            throw new IllegalArgumentException("paired samples must have the same length >= 2");
        }
        double[] differences = new double[before.length];
        for (int i = 0; i < before.length; i++) {
            differences[i] = after[i] - before[i];
        }
        return oneSampleT(differences, 0.0);
    }

    public static double pairedPValue(double[] before, double[] after) {
        if (before == null || after == null || before.length != after.length || before.length < 2) {
            throw new IllegalArgumentException("paired samples must have the same length >= 2");
        }
        double[] differences = new double[before.length];
        for (int i = 0; i < before.length; i++) {
            differences[i] = after[i] - before[i];
        }
        return oneSamplePValue(differences, 0.0);
    }
}
