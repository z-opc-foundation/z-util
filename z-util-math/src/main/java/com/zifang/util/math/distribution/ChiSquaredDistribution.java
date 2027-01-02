package com.zifang.util.math.distribution;

/**
 * 卡方分布（自由度为 degreesOfFreedom）。
 */
public class ChiSquaredDistribution extends GammaDistribution {

    private final double degreesOfFreedom;

    public ChiSquaredDistribution(double degreesOfFreedom) {
        super(degreesOfFreedom / 2.0, 2.0);
        if (!(degreesOfFreedom > 0.0)) {
            throw new IllegalArgumentException("degrees of freedom must be > 0");
        }
        this.degreesOfFreedom = degreesOfFreedom;
    }

    public double getDegreesOfFreedom() {
        return degreesOfFreedom;
    }
}
