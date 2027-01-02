package com.zifang.util.math.analysis;

import java.util.function.DoubleUnaryOperator;

/**
 * 数值积分：复合 Simpson、自适应 Simpson、Romberg。
 */
public final class NumericalIntegration {

    private NumericalIntegration() {
    }

    public static double simpson(DoubleUnaryOperator f, double a, double b, int intervals) {
        if (intervals <= 0 || intervals % 2 != 0) {
            throw new IllegalArgumentException("intervals must be a positive even number");
        }
        if (a == b) {
            return 0.0;
        }
        double h = (b - a) / intervals;
        double sum = f.applyAsDouble(a) + f.applyAsDouble(b);
        for (int i = 1; i < intervals; i++) {
            double x = a + i * h;
            sum += (i % 2 == 1 ? 4.0 : 2.0) * f.applyAsDouble(x);
        }
        return sum * h / 3.0;
    }

    public static double adaptiveSimpson(DoubleUnaryOperator f, double a, double b, double tolerance) {
        if (a == b) {
            return 0.0;
        }
        int sign = 1;
        if (a > b) {
            double tmp = a;
            a = b;
            b = tmp;
            sign = -1;
        }
        return sign * adaptiveSimpson(f, a, b, tolerance, simpson(f, a, b, 2), 1);
    }

    private static double adaptiveSimpson(DoubleUnaryOperator f, double a, double b,
                                          double tolerance, double whole, int depth) {
        double mid = 0.5 * (a + b);
        double left = simpson(f, a, mid, 2);
        double right = simpson(f, mid, b, 2);
        double delta = left + right - whole;
        if (depth >= 20 || Math.abs(delta) <= 15.0 * tolerance) {
            return left + right + delta / 15.0;
        }
        return adaptiveSimpson(f, a, mid, tolerance / 2.0, left, depth + 1)
                + adaptiveSimpson(f, mid, b, tolerance / 2.0, right, depth + 1);
    }

    public static double romberg(DoubleUnaryOperator f, double a, double b, double tolerance) {
        if (a == b) {
            return 0.0;
        }
        final int maxLevel = 20;
        double[] prev = new double[maxLevel + 1];
        double[] curr = new double[maxLevel + 1];
        double h = b - a;
        double trapezoid = 0.5 * h * (f.applyAsDouble(a) + f.applyAsDouble(b));
        prev[0] = trapezoid;
        for (int level = 1; level < maxLevel; level++) {
            h *= 0.5;
            double sum = 0.0;
            double x = a + h;
            for (int i = 0; i < (1 << (level - 1)); i++) {
                sum += f.applyAsDouble(x);
                x += 2.0 * h;
            }
            trapezoid = 0.5 * trapezoid + h * sum;
            curr[0] = trapezoid;
            double factor = 4.0;
            for (int j = 1; j <= level; j++) {
                curr[j] = curr[j - 1] + (curr[j - 1] - prev[j - 1]) / (factor - 1.0);
                factor *= 4.0;
            }
            if (Math.abs(curr[level] - prev[level - 1]) <= tolerance) {
                return curr[level];
            }
            double[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[maxLevel - 1];
    }
}
