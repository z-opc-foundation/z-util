package com.zifang.util.math.distribution;

import java.util.Random;

/**
 * 连续型概率分布统一接口。
 */
public interface RealDistribution {

    double pdf(double x);

    double cdf(double x);

    double inverseCumulativeProbability(double p);

    double getMean();

    double getVariance();

    default double sample(Random random) {
        return inverseCumulativeProbability(random.nextDouble());
    }
}
