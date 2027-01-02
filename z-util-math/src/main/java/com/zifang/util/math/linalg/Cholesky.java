package com.zifang.util.math.linalg;

/**
 * 对称正定矩阵的 Cholesky 分解 A = L L^T。
 */
public class Cholesky {

    private final double[][] lower;

    public Cholesky(double[][] matrix) {
        if (matrix == null || matrix.length == 0) {
            throw new IllegalArgumentException("matrix must not be empty");
        }
        int n = matrix.length;
        for (double[] row : matrix) {
            if (row == null || row.length != n) {
                throw new IllegalArgumentException("matrix must be square");
            }
        }
        this.lower = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j <= i; j++) {
                double sum = matrix[i][j];
                for (int k = 0; k < j; k++) {
                    sum -= lower[i][k] * lower[j][k];
                }
                if (i == j) {
                    if (sum <= 0.0) {
                        throw new IllegalArgumentException("matrix is not positive definite");
                    }
                    lower[i][j] = Math.sqrt(sum);
                } else {
                    lower[i][j] = sum / lower[j][j];
                }
            }
        }
    }

    public double[][] getL() {
        return copy(lower);
    }

    public double getDeterminant() {
        double det = 1.0;
        for (int i = 0; i < lower.length; i++) {
            det *= lower[i][i] * lower[i][i];
        }
        return det;
    }

    public double[] solve(double[] b) {
        int n = lower.length;
        if (b == null || b.length != n) {
            throw new IllegalArgumentException("vector length mismatch");
        }
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = b[i];
            for (int j = 0; j < i; j++) {
                sum -= lower[i][j] * y[j];
            }
            y[i] = sum / lower[i][i];
        }
        double[] x = new double[n];
        for (int i = n - 1; i >= 0; i--) {
            double sum = y[i];
            for (int j = i + 1; j < n; j++) {
                sum -= lower[j][i] * x[j];
            }
            x[i] = sum / lower[i][i];
        }
        return x;
    }

    private static double[][] copy(double[][] matrix) {
        double[][] out = new double[matrix.length][];
        for (int i = 0; i < matrix.length; i++) {
            out[i] = matrix[i].clone();
        }
        return out;
    }
}
