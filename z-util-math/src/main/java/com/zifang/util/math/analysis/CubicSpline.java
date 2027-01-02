package com.zifang.util.math.analysis;

import java.util.Arrays;

/**
 * 自然三次样条插值。
 */
public final class CubicSpline {

    private final double[] x;
    private final double[] y;
    private final double[] m;

    public CubicSpline(double[] x, double[] y) {
        if (x == null || y == null || x.length != y.length || x.length < 2) {
            throw new IllegalArgumentException("need at least two points with matching x/y");
        }
        this.x = x.clone();
        this.y = y.clone();
        for (int i = 1; i < this.x.length; i++) {
            if (!(this.x[i] > this.x[i - 1])) {
                throw new IllegalArgumentException("x must be strictly increasing");
            }
        }
        this.m = solveSecondDerivatives(this.x, this.y);
    }

    public double value(double value) {
        int n = x.length;
        if (value < x[0] || value > x[n - 1]) {
            throw new IllegalArgumentException("x out of spline range");
        }
        int i = Arrays.binarySearch(x, value);
        if (i >= 0) {
            return y[i];
        }
        i = -i - 2;
        double h = x[i + 1] - x[i];
        double t = (value - x[i]) / h;
        double a = 1.0 - t;
        double b = t;
        double c = (a * a * a - a) * m[i] * h * h / 6.0;
        double d = (b * b * b - b) * m[i + 1] * h * h / 6.0;
        return a * y[i] + b * y[i + 1] + c + d;
    }

    private static double[] solveSecondDerivatives(double[] x, double[] y) {
        int n = x.length;
        double[] m = new double[n];
        if (n == 2) {
            return m;
        }
        double[] h = new double[n - 1];
        for (int i = 0; i < n - 1; i++) {
            h[i] = x[i + 1] - x[i];
        }
        // 三对角求解：m[0]=m[n-1]=0，未知量 m[1..n-2]
        int k = n - 2;
        double[] lower = new double[k];
        double[] diag = new double[k];
        double[] upper = new double[k];
        double[] rhs = new double[k];
        for (int i = 1; i <= n - 2; i++) {
            int idx = i - 1;
            lower[idx] = h[i - 1];
            diag[idx] = 2.0 * (h[i - 1] + h[i]);
            upper[idx] = h[i];
            rhs[idx] = 6.0 * ((y[i + 1] - y[i]) / h[i] - (y[i] - y[i - 1]) / h[i - 1]);
        }
        for (int i = 1; i < k; i++) {
            double factor = lower[i] / diag[i - 1];
            diag[i] -= factor * upper[i - 1];
            rhs[i] -= factor * rhs[i - 1];
        }
        double[] solution = new double[k];
        if (k > 0) {
            solution[k - 1] = rhs[k - 1] / diag[k - 1];
            for (int i = k - 2; i >= 0; i--) {
                solution[i] = (rhs[i] - upper[i] * solution[i + 1]) / diag[i];
            }
            System.arraycopy(solution, 0, m, 1, k);
        }
        return m;
    }
}
