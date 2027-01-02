package com.zifang.util.math.distribution;

/**
 * 拉普拉斯分布（双指数分布）。
 */
public class LaplaceDistribution implements RealDistribution {

    private final double location;
    private final double scale;

    public LaplaceDistribution(double location, double scale) {
        if (!(scale > 0.0)) {
            throw new IllegalArgumentException("scale must be > 0");
        }
        this.location = location;
        this.scale = scale;
    }

    @Override
    public double pdf(double x) {
        return Math.exp(-Math.abs(x - location) / scale) / (2.0 * scale);
    }

    @Override
    public double cdf(double x) {
        double diff = x - location;
        if (diff <= 0.0) {
            return 0.5 * Math.exp(diff / scale);
        }
        return 1.0 - 0.5 * Math.exp(-diff / scale);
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
        if (p < 0.5) {
            return location + scale * Math.log(2.0 * p);
        }
        return location - scale * Math.log(2.0 * (1.0 - p));
    }

    @Override
    public double getMean() {
        return location;
    }

    @Override
    public double getVariance() {
        return 2.0 * scale * scale;
    }
}
