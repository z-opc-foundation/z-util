package com.zifang.util.math.distribution;

import com.zifang.util.math.special.Beta;

/**
 * Beta 分布 Beta(alpha, beta)。
 */
public class BetaDistribution implements RealDistribution {

    private final double alpha;
    private final double beta;

    public BetaDistribution(double alpha, double beta) {
        if (!(alpha > 0.0) || !(beta > 0.0)) {
            throw new IllegalArgumentException("alpha and beta must be > 0");
        }
        this.alpha = alpha;
        this.beta = beta;
    }

    @Override
    public double pdf(double x) {
        if (x < 0.0 || x > 1.0) {
            return 0.0;
        }
        if (x == 0.0) {
            return alpha < 1.0 ? Double.POSITIVE_INFINITY : alpha == 1.0 ? beta : 0.0;
        }
        if (x == 1.0) {
            return beta < 1.0 ? Double.POSITIVE_INFINITY : beta == 1.0 ? alpha : 0.0;
        }
        double log = (alpha - 1.0) * Math.log(x) + (beta - 1.0) * Math.log1p(-x) - Beta.logBeta(alpha, beta);
        return Math.exp(log);
    }

    @Override
    public double cdf(double x) {
        if (x <= 0.0) {
            return 0.0;
        }
        if (x >= 1.0) {
            return 1.0;
        }
        return Beta.regularizedBeta(x, alpha, beta);
    }

    @Override
    public double inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        if (p == 0.0) {
            return 0.0;
        }
        if (p == 1.0) {
            return 1.0;
        }
        return DistributionUtils.inverseCdf(this, p, 0.0, 1.0);
    }

    @Override
    public double getMean() {
        return alpha / (alpha + beta);
    }

    @Override
    public double getVariance() {
        double sum = alpha + beta;
        return alpha * beta / (sum * sum * (sum + 1.0));
    }

    public double getAlpha() {
        return alpha;
    }

    public double getBeta() {
        return beta;
    }
}
