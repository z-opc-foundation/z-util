package com.zifang.util.math.distribution;

/**
 * 三角分布（a 下限，b 上限，c 众数）。
 */
public class TriangularDistribution implements RealDistribution {

    private final double lower;
    private final double upper;
    private final double mode;

    public TriangularDistribution(double lower, double upper, double mode) {
        if (!(upper > lower) || mode < lower || mode > upper) {
            throw new IllegalArgumentException("require lower < upper and lower <= mode <= upper");
        }
        this.lower = lower;
        this.upper = upper;
        this.mode = mode;
    }

    @Override
    public double pdf(double x) {
        if (x < lower || x > upper) {
            return 0.0;
        }
        if (x <= mode) {
            if (mode == lower) {
                return x == lower ? 2.0 / (upper - lower) : 0.0;
            }
            return 2.0 * (x - lower) / ((upper - lower) * (mode - lower));
        }
        if (mode == upper) {
            return x == upper ? 2.0 / (upper - lower) : 0.0;
        }
        return 2.0 * (upper - x) / ((upper - lower) * (upper - mode));
    }

    @Override
    public double cdf(double x) {
        if (x <= lower) {
            return 0.0;
        }
        if (x >= upper) {
            return 1.0;
        }
        if (x <= mode) {
            return (x - lower) * (x - lower) / ((upper - lower) * (mode - lower));
        }
        return 1.0 - (upper - x) * (upper - x) / ((upper - lower) * (upper - mode));
    }

    @Override
    public double inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        if (p == 0.0) {
            return lower;
        }
        if (p == 1.0) {
            return upper;
        }
        double fc = (mode - lower) / (upper - lower);
        if (p < fc) {
            return lower + Math.sqrt(p * (upper - lower) * (mode - lower));
        }
        return upper - Math.sqrt((1.0 - p) * (upper - lower) * (upper - mode));
    }

    @Override
    public double getMean() {
        return (lower + upper + mode) / 3.0;
    }

    @Override
    public double getVariance() {
        return (lower * lower + upper * upper + mode * mode - lower * upper - lower * mode - upper * mode) / 18.0;
    }
}
