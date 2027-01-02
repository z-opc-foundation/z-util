package com.zifang.util.math.distribution;

/**
 * 二项分布 Binomial(n, p)。
 */
public class BinomialDistribution implements IntegerDistribution {

    private final int numberOfTrials;
    private final double probabilityOfSuccess;

    public BinomialDistribution(int numberOfTrials, double probabilityOfSuccess) {
        if (numberOfTrials < 0) {
            throw new IllegalArgumentException("number of trials must be >= 0");
        }
        if (probabilityOfSuccess < 0.0 || probabilityOfSuccess > 1.0 || Double.isNaN(probabilityOfSuccess)) {
            throw new IllegalArgumentException("probability of success must be in [0, 1]");
        }
        this.numberOfTrials = numberOfTrials;
        this.probabilityOfSuccess = probabilityOfSuccess;
    }

    public double pmf(int x) {
        return probability(x);
    }

    @Override
    public double probability(int x) {
        if (x < 0 || x > numberOfTrials) {
            return 0.0;
        }
        if (probabilityOfSuccess == 0.0) {
            return x == 0 ? 1.0 : 0.0;
        }
        if (probabilityOfSuccess == 1.0) {
            return x == numberOfTrials ? 1.0 : 0.0;
        }
        double log = logBinomial(numberOfTrials, x)
                + x * Math.log(probabilityOfSuccess)
                + (numberOfTrials - x) * Math.log1p(-probabilityOfSuccess);
        return Math.exp(log);
    }

    @Override
    public double cumulativeProbability(int x) {
        if (x < 0) {
            return 0.0;
        }
        if (x >= numberOfTrials) {
            return 1.0;
        }
        double sum = 0.0;
        for (int k = 0; k <= x; k++) {
            sum += probability(k);
        }
        return Math.min(1.0, sum);
    }

    @Override
    public int inverseCumulativeProbability(double p) {
        DistributionUtils.validateProbability(p);
        if (p == 0.0) {
            return 0;
        }
        if (p == 1.0) {
            return numberOfTrials;
        }
        double cumulative = 0.0;
        for (int k = 0; k <= numberOfTrials; k++) {
            cumulative += probability(k);
            if (cumulative >= p) {
                return k;
            }
        }
        return numberOfTrials;
    }

    @Override
    public double getMean() {
        return numberOfTrials * probabilityOfSuccess;
    }

    @Override
    public double getVariance() {
        return numberOfTrials * probabilityOfSuccess * (1.0 - probabilityOfSuccess);
    }

    private static double logBinomial(int n, int k) {
        return com.zifang.util.math.special.Gamma.logGamma(n + 1.0)
                - com.zifang.util.math.special.Gamma.logGamma(k + 1.0)
                - com.zifang.util.math.special.Gamma.logGamma(n - k + 1.0);
    }
}
