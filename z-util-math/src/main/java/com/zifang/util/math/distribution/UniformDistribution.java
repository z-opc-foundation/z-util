package com.zifang.util.math.distribution;

/**
 * 连续均匀分布 U(lower, upper)。
 */
public class UniformDistribution implements RealDistribution {

    private final double lower;
    private final double upper;

    public UniformDistribution(double lower, double upper) {
        if (!(upper > lower)) {
            throw new IllegalArgumentException("upper must be > lower");
        }
        this.lower = lower;
        this.upper = upper;
    }

    public UniformDistribution() {
        this(0.0, 1.0);
    }

    @Override
    public double pdf(double x) {
        return x < lower || x > upper ? 0.0 : 1.0 / (upper - lower);
    }

    @Override
    public double cdf(double x) {
        if (x <= lower) {
            return 0.0;
        }
        if (x >= upper) {
            return 1.0;
        }
        return (x - lower) / (upper - lower);
    }

    @Override
    public double inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        return lower + p * (upper - lower);
    }

    @Override
    public double getMean() {
        return 0.5 * (lower + upper);
    }

    @Override
    public double getVariance() {
        double d = upper - lower;
        return d * d / 12.0;
    }

    public double getLower() {
        return lower;
    }

    public double getUpper() {
        return upper;
    }
}
