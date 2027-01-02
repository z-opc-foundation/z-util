package com.zifang.util.math.distribution;

/**
 * 指数分布，rate 为速率参数（均值 = 1 / rate）。
 */
public class ExponentialDistribution implements RealDistribution {

    private final double rate;

    public ExponentialDistribution(double rate) {
        if (!(rate > 0.0)) {
            throw new IllegalArgumentException("rate must be > 0");
        }
        this.rate = rate;
    }

    public ExponentialDistribution() {
        this(1.0);
    }

    @Override
    public double pdf(double x) {
        return x < 0.0 ? 0.0 : rate * Math.exp(-rate * x);
    }

    @Override
    public double cdf(double x) {
        return x <= 0.0 ? 0.0 : 1.0 - Math.exp(-rate * x);
    }

    @Override
    public double inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        if (p == 1.0) {
            return Double.POSITIVE_INFINITY;
        }
        return -Math.log1p(-p) / rate;
    }

    @Override
    public double getMean() {
        return 1.0 / rate;
    }

    @Override
    public double getVariance() {
        return 1.0 / (rate * rate);
    }

    public double getRate() {
        return rate;
    }
}
