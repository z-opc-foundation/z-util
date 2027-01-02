package com.zifang.util.math.distribution;

import com.zifang.util.math.special.Erf;

/**
 * 正态分布 N(mean, standardDeviation^2)。
 */
public class NormalDistribution implements RealDistribution {

    private final double mean;
    private final double standardDeviation;
    private final double variance;

    public NormalDistribution(double mean, double standardDeviation) {
        if (!(standardDeviation > 0.0) || Double.isInfinite(standardDeviation)) {
            throw new IllegalArgumentException("standard deviation must be finite and > 0");
        }
        this.mean = mean;
        this.standardDeviation = standardDeviation;
        this.variance = standardDeviation * standardDeviation;
    }

    public NormalDistribution() {
        this(0.0, 1.0);
    }

    @Override
    public double pdf(double x) {
        double z = (x - mean) / standardDeviation;
        return Math.exp(-0.5 * z * z) / (standardDeviation * Math.sqrt(2.0 * Math.PI));
    }

    @Override
    public double cdf(double x) {
        return 0.5 * (1.0 + Erf.erf((x - mean) / (standardDeviation * Math.sqrt(2.0))));
    }

    @Override
    public double inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        if (p == 0.0) {
            return Double.NEGATIVE_INFINITY;
        }
        if (p == 1.0) {
            return Double.POSITIVE_INFINITY;
        }
        return mean + standardDeviation * inverseStandardNormal(p);
    }

    static double inverseStandardNormal(double p) {
        double[] a = {-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
                1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00};
        double[] b = {-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
                6.680131188771972e+01, -1.328068155288572e+01};
        double[] c = {-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
                -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00};
        double[] d = {7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00,
                3.754408661907416e+00};
        double pLow = 0.02425;
        double pHigh = 1.0 - pLow;
        double q;
        double r;
        if (p < pLow) {
            q = Math.sqrt(-2.0 * Math.log(p));
            return (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0);
        }
        if (p <= pHigh) {
            q = p - 0.5;
            r = q * q;
            return (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q
                    / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1.0);
        }
        q = Math.sqrt(-2.0 * Math.log(1.0 - p));
        return -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0);
    }

    @Override
    public double getMean() {
        return mean;
    }

    @Override
    public double getVariance() {
        return variance;
    }

    public double getStandardDeviation() {
        return standardDeviation;
    }
}
