package com.zifang.util.math.stats;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatisticsEnhancementTest {

    @Test
    void descriptiveStatistics() {
        DescriptiveStatistics stats = new DescriptiveStatistics(new double[]{1, 2, 3, 4, 5});
        assertEquals(5, stats.getN());
        assertEquals(15.0, stats.getSum(), 0.0);
        assertEquals(3.0, stats.getMean(), 0.0);
        assertEquals(2.5, stats.getVariance(), 0.0);
        assertEquals(2.0, stats.getPopulationVariance(), 0.0);
        assertEquals(Math.sqrt(2.5), stats.getStandardDeviation(), 0.0);
        assertEquals(1.0, stats.getMin(), 0.0);
        assertEquals(5.0, stats.getMax(), 0.0);
        assertEquals(3.0, stats.getMedian(), 0.0);
        assertEquals(2.0, stats.percentile(25.0), 0.0);
        assertEquals(0.0, stats.getSkewness(), 1.0e-12);
        assertEquals(-1.2, stats.getKurtosis(), 1.0e-10);
        DescriptiveStatistics geometric = new DescriptiveStatistics(new double[]{2, 8});
        assertEquals(4.0, geometric.getGeometricMean(), 1.0e-12);
        stats.addValue(6.0);
        assertEquals(6, stats.getN());
        assertEquals(3.5, stats.getMean(), 0.0);
        assertEquals(21, stats.getSum(), 0.0);
    }

    @Test
    void regression() {
        double[] x = {1, 2, 3, 4, 5};
        double[] y = {3, 5, 7, 9, 11};
        SimpleRegression regression = new SimpleRegression(x, y);
        assertEquals(2.0, regression.getSlope(), 1.0e-12);
        assertEquals(1.0, regression.getIntercept(), 1.0e-12);
        assertEquals(13.0, regression.predict(6.0), 1.0e-12);
        assertEquals(1.0, regression.getR(), 1.0e-12);
        assertEquals(1.0, regression.getRSquare(), 1.0e-12);
        double[] residuals = regression.residuals();
        for (double residual : residuals) {
            assertEquals(0.0, residual, 1.0e-12);
        }
        assertEquals(0.0, regression.getMeanSquareError(), 0.0);
    }

    @Test
    void tTests() {
        double[] sample = {1, 2, 3, 4, 5};
        assertEquals(0.0, TTest.oneSampleT(sample, 3.0), 0.0);
        assertEquals(1.0, TTest.oneSamplePValue(sample, 3.0), 0.0);
        double t = TTest.oneSampleT(sample, 0.0);
        assertEquals(3.0 / (Math.sqrt(2.5) / Math.sqrt(5.0)), t, 1.0e-12);
        double p = TTest.oneSamplePValue(sample, 0.0);
        assertTrue(p > 0.0 && p < 0.02);

        double[] pairedBefore = {1, 2, 3};
        double[] pairedAfter = {2, 4, 6};
        assertEquals(2.0 * Math.sqrt(3.0), TTest.pairedT(pairedBefore, pairedAfter), 1.0e-12);
        assertTrue(TTest.pairedPValue(pairedBefore, pairedAfter) > 0.0);

        double[] a = {1, 2, 3, 4};
        double[] b = {2, 4, 6, 8};
        double twoSample = TTest.twoSampleT(a, b);
        double pooled = (3.0 * (5.0 / 3.0) + 3.0 * (20.0 / 3.0)) / 6.0;
        assertEquals((2.5 - 5.0) / Math.sqrt(pooled * 0.5), twoSample, 1.0e-12);
        assertTrue(TTest.twoSamplePValue(a, b) > 0.0);
    }

    @Test
    void chiSquareTests() {
        assertEquals(0.0, ChiSquareTest.goodnessOfFitStatistic(new double[]{10, 20}, new double[]{10, 20}), 0.0);
        assertEquals(1.0, ChiSquareTest.goodnessOfFitPValue(new double[]{10, 20}, new double[]{10, 20}), 0.0);
        double stat = ChiSquareTest.goodnessOfFitStatistic(new double[]{12, 18}, new double[]{10, 20});
        assertEquals(4.0 / 10.0 + 4.0 / 20.0, stat, 1.0e-12);
        double p = ChiSquareTest.goodnessOfFitPValue(new double[]{12, 18}, new double[]{10, 20});
        assertTrue(p > 0.3 && p < 0.6);

        double[][] table = {{10, 20}, {30, 40}};
        double chi2 = ChiSquareTest.independenceStatistic(table);
        assertEquals(0.7936507936507935, chi2, 1.0e-12);
        double independenceP = ChiSquareTest.independencePValue(table);
        assertTrue(independenceP > 0.35 && independenceP < 0.40);
    }
}
