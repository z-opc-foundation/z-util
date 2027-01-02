package com.zifang.util.math.distribution;

/**
 * Weibull 分布（shape 为形状参数，scale 为尺度参数）。
 */
public class WeibullDistribution implements RealDistribution {

    private final double shape;
    private final double scale;

    public WeibullDistribution(double shape, double scale) {
        if (!(shape > 0.0) || !(scale > 0.0)) {
            throw new IllegalArgumentException("shape and scale must be > 0");
        }
        this.shape = shape;
        this.scale = scale;
    }

    @Override
    public double pdf(double x) {
        if (x < 0.0) {
            return 0.0;
        }
        if (x == 0.0) {
            return shape == 1.0 ? 1.0 / scale : shape > 1.0 ? 0.0 : Double.POSITIVE_INFINITY;
        }
        double z = x / scale;
        return (shape / scale) * Math.pow(z, shape - 1.0) * Math.exp(-Math.pow(z, shape));
    }

    @Override
    public double cdf(double x) {
        if (x <= 0.0) {
            return 0.0;
        }
        return 1.0 - Math.exp(-Math.pow(x / scale, shape));
    }

    @Override
    public double inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        if (p == 1.0) {
            return Double.POSITIVE_INFINITY;
        }
        return scale * Math.pow(-Math.log1p(-p), 1.0 / shape);
    }

    @Override
    public double getMean() {
        return scale * com.zifang.util.math.special.Gamma.gamma(1.0 + 1.0 / shape);
    }

    @Override
    public double getVariance() {
        double g1 = com.zifang.util.math.special.Gamma.gamma(1.0 + 1.0 / shape);
        double g2 = com.zifang.util.math.special.Gamma.gamma(1.0 + 2.0 / shape);
        return scale * scale * (g2 - g1 * g1);
    }
}
