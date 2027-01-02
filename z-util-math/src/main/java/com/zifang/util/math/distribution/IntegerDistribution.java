package com.zifang.util.math.distribution;

import java.util.Random;

/**
 * 离散型整数概率分布统一接口。
 */
public interface IntegerDistribution {

    double probability(int x);

    double cumulativeProbability(int x);

    int inverseCumulativeProbability(double p);

    double getMean();

    double getVariance();

    default int sample(Random random) {
        return inverseCumulativeProbability(random.nextDouble());
    }
}
