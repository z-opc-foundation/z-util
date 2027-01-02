package com.zifang.util.math.special;

/**
 * Beta 函数与正则化不完全 Beta 函数。
 */
public final class Beta {

    private static final double EPS = 1.0e-14;
    private static final int MAX_ITER = 300;

    private Beta() {
    }

    public static double logBeta(double a, double b) {
        if (a <= 0.0 || b <= 0.0 || Double.isNaN(a) || Double.isNaN(b)) {
            return Double.NaN;
        }
        return Gamma.logGamma(a) + Gamma.logGamma(b) - Gamma.logGamma(a + b);
    }

    public static double beta(double a, double b) {
        if (a <= 0.0 || b <= 0.0 || Double.isNaN(a) || Double.isNaN(b)) {
            return Double.NaN;
        }
        return Math.exp(logBeta(a, b));
    }

    public static double regularizedBeta(double x, double a, double b) {
        if (Double.isNaN(x) || Double.isNaN(a) || Double.isNaN(b) || a <= 0.0 || b <= 0.0) {
            return Double.NaN;
        }
        if (x <= 0.0) {
            return 0.0;
        }
        if (x >= 1.0) {
            return 1.0;
        }
        double logFactor = a * Math.log(x) + b * Math.log1p(-x) - logBeta(a, b);
        if (x < (a + 1.0) / (a + b + 2.0)) {
            return Math.exp(logFactor) * continuedFraction(x, a, b) / a;
        }
        return 1.0 - Math.exp(logFactor) * continuedFraction(1.0 - x, b, a) / b;
    }

    private static double continuedFraction(double x, double a, double b) {
        double qab = a + b;
        double qap = a + 1.0;
        double qam = a - 1.0;
        double c = 1.0;
        double d = 1.0 - qab * x / qap;
        if (Math.abs(d) < 1.0e-300) {
            d = 1.0e-300;
        }
        d = 1.0 / d;
        double h = d;
        for (int m = 1; m <= MAX_ITER; m++) {
            int m2 = 2 * m;
            double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < 1.0e-300) {
                d = 1.0e-300;
            }
            c = 1.0 + aa / c;
            if (Math.abs(c) < 1.0e-300) {
                c = 1.0e-300;
            }
            d = 1.0 / d;
            h *= d * c;
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < 1.0e-300) {
                d = 1.0e-300;
            }
            c = 1.0 + aa / c;
            if (Math.abs(c) < 1.0e-300) {
                c = 1.0e-300;
            }
            d = 1.0 / d;
            double delta = d * c;
            h *= delta;
            if (Math.abs(delta - 1.0) <= EPS) {
                break;
            }
        }
        return h;
    }
}
