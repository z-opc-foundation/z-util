package com.zifang.util.math.distribution;

import com.zifang.util.math.special.Gamma;

/**
 * Gamma 分布（shape / scale 参数化）。
 */
public class GammaDistribution implements RealDistribution {

    private final double shape;
    private final double scale;

    public GammaDistribution(double shape, double scale) {
        if (!(shape > 0.0) || !(scale > 0.0)) {
            throw new IllegalArgumentException("shape and scale must be > 0");
        }
        this.shape = shape;
        this.scale = scale;
    }

    @Override
    public double pdf(double x) {
        if (x <= 0.0) {
            return x == 0.0 && shape == 1.0 ? 1.0 / scale : 0.0;
        }
        double log = (shape - 1.0) * Math.log(x) - x / scale - Gamma.logGamma(shape) - shape * Math.log(scale);
        return Math.exp(log);
    }

    @Override
    public double cdf(double x) {
        if (x <= 0.0) {
            return 0.0;
        }
        return Gamma.regularizedGammaP(shape, x / scale);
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
        return DistributionUtils.inverseCdf(this, p, 0.0, Math.max(1.0, shape * scale * 4.0));
    }

    @Override
    public double getMean() {
        return shape * scale;
    }

    @Override
    public double getVariance() {
        return shape * scale * scale;
    }

    public double getShape() {
        return shape;
    }

    public double getScale() {
        return scale;
    }
}
