package com.zifang.util.math.analysis;

/**
 * 多项式拟合与插值辅助。
 */
public final class Polynomials {

    private Polynomials() {
    }

    /**
     * 最小二乘拟合指定次数多项式（升幂系数）。
     */
    public static PolynomialFunction fit(double[] x, double[] y, int degree) {
        if (x == null || y == null || x.length != y.length || x.length == 0) {
            throw new IllegalArgumentException("x and y must be non-empty and same length");
        }
        if (degree < 0) {
            throw new IllegalArgumentException("degree must be >= 0");
        }
        int k = degree + 1;
        double[][] normal = new double[k][k + 1];
        for (int p = 0; p < x.length; p++) {
            double[] basis = new double[k];
            basis[0] = 1.0;
            for (int i = 1; i < k; i++) {
                basis[i] = basis[i - 1] * x[p];
            }
            for (int r = 0; r < k; r++) {
                for (int c = 0; c < k; c++) {
                    normal[r][c] += basis[r] * basis[c];
                }
                normal[r][k] += basis[r] * y[p];
            }
        }
        double[] coeffs = solveLinear(normal);
        return new PolynomialFunction(coeffs);
    }

    /**
     * 过所有给定点的插值多项式（拉格朗日展开为升幂系数）。
     */
    public static PolynomialFunction interpolate(double[] x, double[] y) {
        if (x == null || y == null || x.length != y.length || x.length == 0) {
            throw new IllegalArgumentException("x and y must be non-empty and same length");
        }
        int n = x.length;
        double[] result = new double[n];
        for (int i = 0; i < n; i++) {
            double[] basis = {1.0};
            double denominator = 1.0;
            for (int j = 0; j < n; j++) {
                if (i == j) {
                    continue;
                }
                double[] factor = {-x[j], 1.0};
                basis = multiply(basis, factor);
                denominator *= x[i] - x[j];
            }
            double scale = y[i] / denominator;
            for (int d = 0; d < basis.length; d++) {
                result[d] += scale * basis[d];
            }
        }
        return new PolynomialFunction(result);
    }

    private static double[] multiply(double[] a, double[] b) {
        double[] out = new double[a.length + b.length - 1];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < b.length; j++) {
                out[i + j] += a[i] * b[j];
            }
        }
        return out;
    }

    private static double[] solveLinear(double[][] augmented) {
        int n = augmented.length;
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(augmented[row][col]) > Math.abs(augmented[pivot][col])) {
                    pivot = row;
                }
            }
            if (Math.abs(augmented[pivot][col]) < 1.0e-15) {
                throw new IllegalArgumentException("singular system: data cannot determine polynomial");
            }
            double[] tmp = augmented[col];
            augmented[col] = augmented[pivot];
            augmented[pivot] = tmp;
            double div = augmented[col][col];
            for (int c = col; c <= n; c++) {
                augmented[col][c] /= div;
            }
            for (int row = 0; row < n; row++) {
                if (row == col) {
                    continue;
                }
                double factor = augmented[row][col];
                for (int c = col; c <= n; c++) {
                    augmented[row][c] -= factor * augmented[col][c];
                }
            }
        }
        double[] solution = new double[n];
        for (int i = 0; i < n; i++) {
            solution[i] = augmented[i][n];
        }
        return solution;
    }
}
