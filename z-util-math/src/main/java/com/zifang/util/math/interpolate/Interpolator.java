package com.zifang.util.math.interpolate;

import com.zifang.util.math.series.Series;

import java.util.ArrayList;
import java.util.List;

/**
 * Interpolator - missing value interpolation.
 * Mirrors pandas DataFrame/Series.interpolate for linear, forward, backward,
 * polynomial and natural cubic spline methods.
 */
public class Interpolator {

    public static Series linear(Series series) {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        System.arraycopy(data, 0, result, 0, data.length);

        int lastValidIndex = -1;
        double lastValidValue = Double.NaN;

        for (int i = 0; i < data.length; i++) {
            if (!Double.isNaN(data[i])) {
                if (lastValidIndex != -1 && i > lastValidIndex + 1) {
                    double step = (data[i] - lastValidValue) / (i - lastValidIndex);
                    for (int j = lastValidIndex + 1; j < i; j++) {
                        result[j] = lastValidValue + step * (j - lastValidIndex);
                    }
                }
                lastValidIndex = i;
                lastValidValue = data[i];
            }
        }

        return new Series(result, series.index(), series.name(), null);
    }

    public static Series forward(Series series) {
        double[] data = series.toArray();
        double[] result = new double[data.length];

        double lastValid = Double.NaN;
        for (int i = 0; i < data.length; i++) {
            if (!Double.isNaN(data[i])) {
                lastValid = data[i];
                result[i] = data[i];
            } else if (!Double.isNaN(lastValid)) {
                result[i] = lastValid;
            } else {
                result[i] = Double.NaN;
            }
        }

        return new Series(result, series.index(), series.name(), null);
    }

    public static Series backward(Series series) {
        double[] data = series.toArray();
        double[] result = new double[data.length];

        double nextValid = Double.NaN;
        for (int i = data.length - 1; i >= 0; i--) {
            if (!Double.isNaN(data[i])) {
                nextValid = data[i];
                result[i] = data[i];
            } else if (!Double.isNaN(nextValid)) {
                result[i] = nextValid;
            } else {
                result[i] = Double.NaN;
            }
        }

        return new Series(result, series.index(), series.name(), null);
    }

    /**
     * Polynomial interpolation: fits a least-squares polynomial of the given
     * order to all valid observations and evaluates it at interior gaps.
     */
    public static Series polynomial(Series series, int order) {
        if (order < 0) {
            throw new IllegalArgumentException("Polynomial order must be >= 0");
        }
        double[] data = series.toArray();
        double[] result = new double[data.length];
        System.arraycopy(data, 0, result, 0, data.length);

        List<Integer> xs = new ArrayList<>();
        List<Double> ys = new ArrayList<>();
        for (int i = 0; i < data.length; i++) {
            if (!Double.isNaN(data[i])) {
                xs.add(i);
                ys.add(data[i]);
            }
        }
        if (xs.isEmpty()) {
            return new Series(result, series.index(), series.name(), null);
        }
        int first = xs.get(0);
        int last = xs.get(xs.size() - 1);
        int degree = Math.min(order, xs.size() - 1);
        double minX = first;
        double maxX = last;
        double span = maxX - minX;

        int k = degree + 1;
        double[][] normal = new double[k][k + 1];
        for (int p = 0; p < xs.size(); p++) {
            double t = span == 0 ? 0.0 : (xs.get(p) - minX) / span;
            double[] basis = new double[k];
            basis[0] = 1.0;
            for (int d = 1; d < k; d++) {
                basis[d] = basis[d - 1] * t;
            }
            double y = ys.get(p);
            for (int r = 0; r < k; r++) {
                for (int c = 0; c < k; c++) {
                    normal[r][c] += basis[r] * basis[c];
                }
                normal[r][k] += basis[r] * y;
            }
        }
        double[] coeffs = solveLinearSystem(normal);
        if (coeffs == null) {
            return linear(series);
        }
        for (int i = first + 1; i < last; i++) {
            if (Double.isNaN(data[i])) {
                double t = span == 0 ? 0.0 : (i - minX) / span;
                double value = 0.0;
                double power = 1.0;
                for (int d = 0; d < k; d++) {
                    value += coeffs[d] * power;
                    power *= t;
                }
                result[i] = value;
            }
        }
        return new Series(result, series.index(), series.name(), null);
    }

    /**
     * Natural cubic spline interpolation through all valid observations,
     * filling interior gaps.
     */
    public static Series spline(Series series) {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        System.arraycopy(data, 0, result, 0, data.length);

        List<Integer> xs = new ArrayList<>();
        List<Double> ys = new ArrayList<>();
        for (int i = 0; i < data.length; i++) {
            if (!Double.isNaN(data[i])) {
                xs.add(i);
                ys.add(data[i]);
            }
        }
        int n = xs.size();
        if (n == 0) {
            return new Series(result, series.index(), series.name(), null);
        }
        int first = xs.get(0);
        int last = xs.get(n - 1);
        if (n == 1) {
            for (int i = first + 1; i < last; i++) {
                if (Double.isNaN(data[i])) {
                    result[i] = ys.get(0);
                }
            }
            return new Series(result, series.index(), series.name(), null);
        }
        double[] second = new double[n];
        if (n >= 3) {
            int m = n - 2;
            double[] lower = new double[m];
            double[] diag = new double[m];
            double[] upper = new double[m];
            double[] rhs = new double[m];
            for (int i = 1; i <= n - 2; i++) {
                double hPrev = xs.get(i) - xs.get(i - 1);
                double hNext = xs.get(i + 1) - xs.get(i);
                lower[i - 1] = hPrev;
                diag[i - 1] = 2.0 * (hPrev + hNext);
                upper[i - 1] = hNext;
                double slopePrev = (ys.get(i) - ys.get(i - 1)) / hPrev;
                double slopeNext = (ys.get(i + 1) - ys.get(i)) / hNext;
                rhs[i - 1] = 6.0 * (slopeNext - slopePrev);
            }
            double[] sol = solveTridiagonal(lower, diag, upper, rhs);
            for (int i = 1; i <= n - 2; i++) {
                second[i] = sol[i - 1];
            }
        }
        for (int i = first + 1; i < last; i++) {
            if (!Double.isNaN(data[i])) {
                continue;
            }
            int seg = 0;
            while (seg < n - 2 && xs.get(seg + 1) < i) {
                seg++;
            }
            double x0 = xs.get(seg);
            double x1 = xs.get(seg + 1);
            double h = x1 - x0;
            double y0 = ys.get(seg);
            double y1 = ys.get(seg + 1);
            double m0 = second[seg];
            double m1 = second[seg + 1];
            double a = (x1 - i) / h;
            double b = (i - x0) / h;
            double value = m0 * h * h * a * (a * a - 1.0) / 6.0
                    + m1 * h * h * b * (b * b - 1.0) / 6.0
                    + y0 * a + y1 * b;
            result[i] = value;
        }
        return new Series(result, series.index(), series.name(), null);
    }

    /** Solves an augmented linear system with partial pivoting; returns null if singular. */
    private static double[] solveLinearSystem(double[][] a) {
        int n = a.length;
        for (int col = 0; col < n; col++) {
            int pivot = col;
            double best = Math.abs(a[col][col]);
            for (int row = col + 1; row < n; row++) {
                double v = Math.abs(a[row][col]);
                if (v > best) {
                    best = v;
                    pivot = row;
                }
            }
            if (best < 1e-12) {
                return null;
            }
            if (pivot != col) {
                double[] tmp = a[col];
                a[col] = a[pivot];
                a[pivot] = tmp;
            }
            double div = a[col][col];
            for (int j = col; j <= n; j++) {
                a[col][j] /= div;
            }
            for (int row = 0; row < n; row++) {
                if (row == col) {
                    continue;
                }
                double factor = a[row][col];
                if (factor == 0.0) {
                    continue;
                }
                for (int j = col; j <= n; j++) {
                    a[row][j] -= factor * a[col][j];
                }
            }
        }
        double[] x = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = a[i][n];
        }
        return x;
    }

    /** Thomas algorithm for a tridiagonal system. */
    private static double[] solveTridiagonal(double[] lower, double[] diag, double[] upper, double[] rhs) {
        int n = diag.length;
        double[] c = new double[n];
        double[] d = new double[n];
        c[0] = upper[0] / diag[0];
        d[0] = rhs[0] / diag[0];
        for (int i = 1; i < n; i++) {
            double denom = diag[i] - lower[i] * c[i - 1];
            if (i < n - 1) {
                c[i] = upper[i] / denom;
            }
            d[i] = (rhs[i] - lower[i] * d[i - 1]) / denom;
        }
        double[] x = new double[n];
        x[n - 1] = d[n - 1];
        for (int i = n - 2; i >= 0; i--) {
            x[i] = d[i] - c[i] * x[i + 1];
        }
        return x;
    }
}
