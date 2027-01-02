package com.zifang.util.math.distribution;

import com.zifang.util.math.special.Beta;

/**
 * F 分布（分子自由度 d1，分母自由度 d2）。
 */
public class FDistribution implements RealDistribution {

    private final double numeratorDegreesOfFreedom;
    private final double denominatorDegreesOfFreedom;

    public FDistribution(double numeratorDegreesOfFreedom, double denominatorDegreesOfFreedom) {
        if (!(numeratorDegreesOfFreedom > 0.0) || !(denominatorDegreesOfFreedom > 0.0)) {
            throw new IllegalArgumentException("degrees of freedom must be > 0");
        }
        this.numeratorDegreesOfFreedom = numeratorDegreesOfFreedom;
        this.denominatorDegreesOfFreedom = denominatorDegreesOfFreedom;
    }

    @Override
    public double pdf(double x) {
        if (x <= 0.0) {
            return 0.0;
        }
        double d1 = numeratorDegreesOfFreedom;
        double d2 = denominatorDegreesOfFreedom;
        double log = 0.5 * (d1 * Math.log(d1 * x) + d2 * Math.log(d2)
                - (d1 + d2) * Math.log(d1 * x + d2))
                - Math.log(x) - Beta.logBeta(d1 / 2.0, d2 / 2.0);
        return Math.exp(log);
    }

    @Override
    public double cdf(double x) {
        if (x <= 0.0) {
            return 0.0;
        }
        double d1 = numeratorDegreesOfFreedom;
        double d2 = denominatorDegreesOfFreedom;
        return Beta.regularizedBeta(d1 * x / (d1 * x + d2), d1 / 2.0, d2 / 2.0);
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
        return DistributionUtils.inverseCdf(this, p, 0.0, 1.0);
    }

    @Override
    public double getMean() {
        return denominatorDegreesOfFreedom > 2.0
                ? denominatorDegreesOfFreedom / (denominatorDegreesOfFreedom - 2.0)
                : Double.NaN;
    }

    @Override
    public double getVariance() {
        double d1 = numeratorDegreesOfFreedom;
        double d2 = denominatorDegreesOfFreedom;
        if (d2 <= 4.0) {
            return Double.NaN;
        }
        return 2.0 * d2 * d2 * (d1 + d2 - 2.0)
                / (d1 * (d2 - 2.0) * (d2 - 2.0) * (d2 - 4.0));
    }
}
