package com.zifang.util.math.analysis;

/**
 * 函数插值：线性、拉格朗日多项式、自然三次样条。
 */
public final class Interpolation {

    private Interpolation() {
    }

    public static double linear(double[] x, double[] y, double value) {
        validate(x, y);
        if (value < x[0] || value > x[x.length - 1]) {
            throw new IllegalArgumentException("x out of range");
        }
        for (int i = 1; i < x.length; i++) {
            if (value <= x[i]) {
                double t = (value - x[i - 1]) / (x[i] - x[i - 1]);
                return y[i - 1] + t * (y[i] - y[i - 1]);
            }
        }
        return y[y.length - 1];
    }

    public static double lagrange(double[] x, double[] y, double value) {
        validate(x, y);
        double result = 0.0;
        for (int i = 0; i < x.length; i++) {
            double basis = 1.0;
            for (int j = 0; j < x.length; j++) {
                if (i != j) {
                    basis *= (value - x[j]) / (x[i] - x[j]);
                }
            }
            result += y[i] * basis;
        }
        return result;
    }

    public static CubicSpline cubicSpline(double[] x, double[] y) {
        return new CubicSpline(x, y);
    }

    private static void validate(double[] x, double[] y) {
        if (x == null || y == null || x.length != y.length || x.length < 2) {
            throw new IllegalArgumentException("need at least two points with matching x/y");
        }
    }
}
