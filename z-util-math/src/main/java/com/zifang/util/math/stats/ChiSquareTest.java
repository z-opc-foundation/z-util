package com.zifang.util.math.stats;

import com.zifang.util.math.special.Gamma;

/**
 * 卡方检验：拟合优度检验与独立性检验。
 */
public final class ChiSquareTest {

    private ChiSquareTest() {
    }

    public static double goodnessOfFitStatistic(double[] observed, double[] expected) {
        if (observed == null || expected == null || observed.length != expected.length || observed.length == 0) {
            throw new IllegalArgumentException("observed and expected must be non-empty and same length");
        }
        double stat = 0.0;
        for (int i = 0; i < observed.length; i++) {
            if (!(expected[i] > 0.0)) {
                throw new IllegalArgumentException("expected counts must be > 0");
            }
            double diff = observed[i] - expected[i];
            stat += diff * diff / expected[i];
        }
        return stat;
    }

    public static double goodnessOfFitPValue(double[] observed, double[] expected) {
        double stat = goodnessOfFitStatistic(observed, expected);
        double df = observed.length - 1.0;
        if (df <= 0.0) {
            return 1.0;
        }
        return Gamma.regularizedGammaQ(df / 2.0, stat / 2.0);
    }

    public static double independenceStatistic(double[][] contingencyTable) {
        if (contingencyTable == null || contingencyTable.length == 0) {
            throw new IllegalArgumentException("contingency table must not be empty");
        }
        int rows = contingencyTable.length;
        int cols = contingencyTable[0].length;
        if (cols == 0) {
            throw new IllegalArgumentException("contingency table must not be empty");
        }
        double[] rowSums = new double[rows];
        double[] colSums = new double[cols];
        double total = 0.0;
        for (int r = 0; r < rows; r++) {
            if (contingencyTable[r].length != cols) {
                throw new IllegalArgumentException("rows must have same length");
            }
            for (int c = 0; c < cols; c++) {
                double value = contingencyTable[r][c];
                if (value < 0.0) {
                    throw new IllegalArgumentException("counts must be >= 0");
                }
                rowSums[r] += value;
                colSums[c] += value;
                total += value;
            }
        }
        if (total == 0.0) {
            throw new IllegalArgumentException("table total must be > 0");
        }
        double stat = 0.0;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                double expected = rowSums[r] * colSums[c] / total;
                if (expected > 0.0) {
                    double diff = contingencyTable[r][c] - expected;
                    stat += diff * diff / expected;
                }
            }
        }
        return stat;
    }

    public static double independencePValue(double[][] contingencyTable) {
        int rows = contingencyTable.length;
        int cols = contingencyTable[0].length;
        double df = (double) (rows - 1) * (cols - 1);
        if (df <= 0.0) {
            return 1.0;
        }
        double stat = independenceStatistic(contingencyTable);
        return Gamma.regularizedGammaQ(df / 2.0, stat / 2.0);
    }
}
