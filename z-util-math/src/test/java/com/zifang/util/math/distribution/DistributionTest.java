package com.zifang.util.math.distribution;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistributionTest {

    private static void assertInverseConsistent(RealDistribution d, double p) {
        double x = d.inverseCumulativeProbability(p);
        assertEquals(p, d.cdf(x), 1.0e-8, "inverse cdf for p=" + p);
    }

    @Test
    void continuousDistributions() {
        NormalDistribution normal = new NormalDistribution(2.0, 3.0);
        assertEquals(1.0 / (3.0 * Math.sqrt(2.0 * Math.PI)), normal.pdf(2.0), 1.0e-12);
        assertEquals(0.5, normal.cdf(2.0), 1.0e-12);
        assertEquals(1.959963984540054, new NormalDistribution().inverseCumulativeProbability(0.975), 1.0e-8);
        assertEquals(9.0, normal.getVariance(), 0.0);
        assertInverseConsistent(normal, 0.8);

        UniformDistribution uniform = new UniformDistribution(2.0, 6.0);
        assertEquals(0.25, uniform.pdf(4.0), 0.0);
        assertEquals(0.5, uniform.cdf(4.0), 0.0);
        assertEquals(4.0, uniform.getMean(), 0.0);
        assertInverseConsistent(uniform, 0.3);

        ExponentialDistribution exponential = new ExponentialDistribution(0.5);
        assertEquals(1.0 - Math.exp(-1.0), exponential.cdf(2.0), 1.0e-12);
        assertEquals(2.0, exponential.getMean(), 0.0);
        assertEquals(-Math.log(0.25) / 0.5, exponential.inverseCumulativeProbability(0.75), 1.0e-12);

        GammaDistribution gamma = new GammaDistribution(2.0, 3.0);
        assertEquals(6.0, gamma.getMean(), 0.0);
        assertEquals(18.0, gamma.getVariance(), 0.0);
        assertInverseConsistent(gamma, 0.6);

        ChiSquaredDistribution chi2 = new ChiSquaredDistribution(4.0);
        assertEquals(1.0 - 2.0 * Math.exp(-1.0), chi2.cdf(2.0), 1.0e-12);
        assertInverseConsistent(chi2, 0.95);

        BetaDistribution beta = new BetaDistribution(2.0, 3.0);
        assertEquals(0.4, beta.getMean(), 1.0e-12);
        assertEquals(0.6875, beta.cdf(0.5), 1.0e-12);
        assertInverseConsistent(beta, 0.7);

        StudentTDistribution t = new StudentTDistribution(5.0);
        assertEquals(0.5, t.cdf(0.0), 0.0);
        assertTrue(t.cdf(-10.0) < 0.001);
        assertTrue(t.cdf(10.0) > 0.999);
        assertTrue(t.cdf(1.0) > 0.5);
        assertInverseConsistent(t, 0.9);
        assertEquals(5.0 / 3.0, t.getVariance(), 1.0e-12);

        FDistribution f = new FDistribution(4.0, 6.0);
        assertInverseConsistent(f, 0.9);
        assertEquals(1.5, f.getMean(), 1.0e-12);
        assertTrue(f.pdf(1.0) > 0.0);

        LogNormalDistribution logNormal = new LogNormalDistribution(0.0, 1.0);
        assertEquals(Math.exp(0.5), logNormal.getMean(), 1.0e-12);
        assertEquals(0.5, logNormal.cdf(1.0), 1.0e-12);
        assertInverseConsistent(logNormal, 0.4);

        WeibullDistribution weibull = new WeibullDistribution(2.0, 3.0);
        assertEquals(1.0 - Math.exp(-1.0), weibull.cdf(3.0), 1.0e-12);
        assertEquals(2.0 / 3.0 * Math.exp(-1.0), weibull.pdf(3.0), 1.0e-12);
        assertInverseConsistent(weibull, 0.5);

        CauchyDistribution cauchy = new CauchyDistribution(1.0, 2.0);
        assertEquals(0.5, cauchy.cdf(1.0), 0.0);
        assertTrue(Double.isNaN(cauchy.getMean()));
        assertInverseConsistent(cauchy, 0.25);

        LaplaceDistribution laplace = new LaplaceDistribution(0.0, 2.0);
        assertEquals(0.5, laplace.cdf(0.0), 0.0);
        assertEquals(8.0, laplace.getVariance(), 0.0);
        assertInverseConsistent(laplace, 0.5);

        TriangularDistribution triangular = new TriangularDistribution(0.0, 10.0, 4.0);
        assertEquals(14.0 / 3.0, triangular.getMean(), 1.0e-12);
        assertInverseConsistent(triangular, 0.8);
    }

    @Test
    void discreteDistributions() {
        BinomialDistribution binomial = new BinomialDistribution(10, 0.5);
        assertEquals(252.0 / 1024.0, binomial.probability(5), 1.0e-12);
        assertEquals(0.623046875, binomial.cumulativeProbability(5), 1.0e-12);
        assertEquals(5.0, binomial.getMean(), 0.0);
        assertEquals(2.5, binomial.getVariance(), 0.0);
        assertEquals(5, binomial.inverseCumulativeProbability(0.6));
        assertEquals(10, binomial.inverseCumulativeProbability(1.0));

        PoissonDistribution poisson = new PoissonDistribution(2.0);
        assertEquals(Math.exp(-2.0) * 2.0, poisson.probability(1), 1.0e-12);
        assertEquals(3.0 * Math.exp(-2.0), poisson.cumulativeProbability(1), 1.0e-12);
        assertEquals(2.0, poisson.getMean(), 0.0);
        assertEquals(2, poisson.inverseCumulativeProbability(0.6));
    }

    @Test
    void samplingProducesValidQuantiles() {
        NormalDistribution normal = new NormalDistribution(0.0, 1.0);
        java.util.Random random = new java.util.Random(42);
        int count = 1000;
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            double sample = normal.sample(random);
            assertTrue(Double.isFinite(sample));
            sum += sample;
        }
        assertTrue(Math.abs(sum / count) < 0.2);
    }
}
