package com.zifang.util.math.distribution;

/**
 * Cauchy 分布（location 位置，scale 尺度）。
 */
public class CauchyDistribution implements RealDistribution {

    private final double location;
    private final double scale;

    public CauchyDistribution(double location, double scale) {
        if (!(scale > 0.0)) {
            throw new IllegalArgumentException("scale must be > 0");
        }
        this.location = location;
        this.scale = scale;
    }

    @Override
    public double pdf(double x) {
        double z = (x - location) / scale;
        return 1.0 / (Math.PI * scale * (1.0 + z * z));
    }

    @Override
    public double cdf(double x) {
        return 0.5 + Math.atan((x - location) / scale) / Math.PI;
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
        return location + scale * Math.tan(Math.PI * (p - 0.5));
    }

    @Override
    public double getMean() {
        return Double.NaN;
    }

    @Override
    public double getVariance() {
        return Double.NaN;
    }
}
