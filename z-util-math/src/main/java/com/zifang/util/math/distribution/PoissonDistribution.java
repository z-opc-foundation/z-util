package com.zifang.util.math.distribution;

import com.zifang.util.math.special.Gamma;

/**
 * 泊松分布 Poisson(lambda)。
 */
public class PoissonDistribution implements IntegerDistribution {

    private final double mean;

    public PoissonDistribution(double mean) {
        if (!(mean > 0.0) || Double.isInfinite(mean)) {
            throw new IllegalArgumentException("mean must be finite and > 0");
        }
        this.mean = mean;
    }

    public double pmf(int x) {
        return probability(x);
    }

    @Override
    public double probability(int x) {
        if (x < 0) {
            return 0.0;
        }
        return Math.exp(-mean + x * Math.log(mean) - Gamma.logGamma(x + 1.0));
    }

    @Override
    public double cumulativeProbability(int x) {
        if (x < 0) {
            return 0.0;
        }
        return Gamma.regularizedGammaQ(x + 1.0, mean);
    }

    @Override
    public int inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        if (p == 0.0) {
            return 0;
        }
        if (p == 1.0) {
            return Integer.MAX_VALUE;
        }
        double cumulative = 0.0;
        int k = 0;
        while (true) {
            cumulative += probability(k);
            if (cumulative >= p) {
                return k;
            }
            k++;
            if (k > 1_000_000) {
                throw new IllegalStateException("inverse CDF did not converge");
            }
        }
    }

    @Override
    public double getMean() {
        return mean;
    }

    @Override
    public double getVariance() {
        return mean;
    }
}
