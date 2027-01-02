package com.zifang.util.math.linalg;

/**
 * 带部分主元的 LU 分解：P A = L U。
 */
public class LuDecomposition {

    private final double[][] lu;
    private final int[] permutation;
    private final boolean singular;

    public LuDecomposition(double[][] matrix) {
        if (matrix == null || matrix.length == 0) {
            throw new IllegalArgumentException("matrix must not be empty");
        }
        int n = matrix.length;
        for (double[] row : matrix) {
            if (row == null || row.length != n) {
                throw new IllegalArgumentException("matrix must be square");
            }
        }
        this.lu = new double[n][n];
        for (int i = 0; i < n; i++) {
            lu[i] = matrix[i].clone();
        }
        this.permutation = new int[n];
        for (int i = 0; i < n; i++) {
            permutation[i] = i;
        }
        boolean isSingular = false;
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(lu[row][col]) > Math.abs(lu[pivot][col])) {
                    pivot = row;
                }
            }
            if (Math.abs(lu[pivot][col]) < 1.0e-14) {
                isSingular = true;
            }
            if (pivot != col) {
                double[] tmp = lu[col];
                lu[col] = lu[pivot];
                lu[pivot] = tmp;
                int t = permutation[col];
                permutation[col] = permutation[pivot];
                permutation[pivot] = t;
            }
            for (int row = col + 1; row < n; row++) {
                lu[row][col] /= lu[col][col];
                for (int c = col + 1; c < n; c++) {
                    lu[row][c] -= lu[row][col] * lu[col][c];
                }
            }
        }
        this.singular = isSingular;
    }

    public boolean isSingular() {
        return singular;
    }

    public double[][] getL() {
        int n = lu.length;
        double[][] l = new double[n][n];
        for (int i = 0; i < n; i++) {
            l[i][i] = 1.0;
            for (int j = 0; j < i; j++) {
                l[i][j] = lu[i][j];
            }
        }
        return l;
    }

    public double[][] getU() {
        int n = lu.length;
        double[][] u = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = i; j < n; j++) {
                u[i][j] = lu[i][j];
            }
        }
        return u;
    }

    public double getDeterminant() {
        if (singular) {
            return 0.0;
        }
        double det = 1.0;
        for (int i = 0; i < lu.length; i++) {
            det *= lu[i][i];
        }
        return permutationSign() * det;
    }

    public double[] solve(double[] b) {
        if (singular) {
            throw new IllegalStateException("matrix is singular");
        }
        int n = lu.length;
        if (b == null || b.length != n) {
            throw new IllegalArgumentException("vector length mismatch");
        }
        double[] x = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = b[permutation[i]];
            for (int j = 0; j < i; j++) {
                sum -= lu[i][j] * x[j];
            }
            x[i] = sum;
        }
        for (int i = n - 1; i >= 0; i--) {
            double sum = x[i];
            for (int j = i + 1; j < n; j++) {
                sum -= lu[i][j] * x[j];
            }
            x[i] = sum / lu[i][i];
        }
        return x;
    }

    private int permutationSign() {
        int swaps = 0;
        boolean[] seen = new boolean[permutation.length];
        for (int i = 0; i < permutation.length; i++) {
            if (seen[i]) {
                continue;
            }
            int j = i;
            int cycle = 0;
            while (!seen[j]) {
                seen[j] = true;
                j = permutation[j];
                cycle++;
            }
            swaps += cycle - 1;
        }
        return swaps % 2 == 0 ? 1 : -1;
    }
}
