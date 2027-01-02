package com.zifang.util.math.distribution;

/**
 * 对数正态分布：ln(X) ~ N(mu, sigma^2)。
 */
public class LogNormalDistribution implements RealDistribution {

    private final double mu;
    private final double sigma;

    public LogNormalDistribution(double mu, double sigma) {
        if (!(sigma > 0.0)) {
            throw new IllegalArgumentException("sigma must be > 0");
        }
        this.mu = mu;
        this.sigma = sigma;
    }

    @Override
    public double pdf(double x) {
        if (x <= 0.0) {
            return 0.0;
        }
        double z = (Math.log(x) - mu) / sigma;
        return Math.exp(-0.5 * z * z) / (x * sigma * Math.sqrt(2.0 * Math.PI));
    }

    @Override
    public double cdf(double x) {
        if (x <= 0.0) {
            return 0.0;
        }
        NormalDistribution normal = new NormalDistribution(mu, sigma);
        return normal.cdf(Math.log(x));
    }

    @Override
    public double inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        if (p == 0.0) {
            return 0.0;
        }
        if (p == 1.0) {
            return Double.POSITIVE_INFINITY;
        }
        NormalDistribution normal = new NormalDistribution(mu, sigma);
        return Math.exp(normal.inverseCumulativeProbability(p));
    }

    @Override
    public double getMean() {
        return Math.exp(mu + 0.5 * sigma * sigma);
    }

    @Override
    public double getVariance() {
        double s2 = sigma * sigma;
        return (Math.exp(s2) - 1.0) * Math.exp(2.0 * mu + s2);
    }
}
