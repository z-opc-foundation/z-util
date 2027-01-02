package com.zifang.util.math.distribution;

import com.zifang.util.math.special.Beta;
import com.zifang.util.math.special.Gamma;

/**
 * Student's t 分布（自由度为 degreesOfFreedom）。
 */
public class StudentTDistribution implements RealDistribution {

    private final double degreesOfFreedom;

    public StudentTDistribution(double degreesOfFreedom) {
        if (!(degreesOfFreedom > 0.0)) {
            throw new IllegalArgumentException("degrees of freedom must be > 0");
        }
        this.degreesOfFreedom = degreesOfFreedom;
    }

    @Override
    public double pdf(double x) {
        double v = degreesOfFreedom;
        double log = Gamma.logGamma((v + 1.0) / 2.0) - Gamma.logGamma(v / 2.0)
                - 0.5 * Math.log(v * Math.PI)
                - ((v + 1.0) / 2.0) * Math.log1p(x * x / v);
        return Math.exp(log);
    }

    @Override
    public double cdf(double x) {
        if (x == 0.0) {
            return 0.5;
        }
        double v = degreesOfFreedom;
        double t = v / (v + x * x);
        double ib = Beta.regularizedBeta(t, v / 2.0, 0.5);
        return x > 0.0 ? 1.0 - 0.5 * ib : 0.5 * ib;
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
        if (p == 0.5) {
            return 0.0;
        }
        return DistributionUtils.inverseCdf(this, p, -10.0, 10.0);
    }

    @Override
    public double getMean() {
        return degreesOfFreedom > 1.0 ? 0.0 : Double.NaN;
    }

    @Override
    public double getVariance() {
        if (degreesOfFreedom > 2.0) {
            return degreesOfFreedom / (degreesOfFreedom - 2.0);
        }
        if (degreesOfFreedom > 1.0) {
            return Double.POSITIVE_INFINITY;
        }
        return Double.NaN;
    }

    public double getDegreesOfFreedom() {
        return degreesOfFreedom;
    }
}
