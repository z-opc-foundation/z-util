package com.zifang.util.math.special;

/**
 * Gamma 函数族：gamma、logGamma、正则化不完全 Gamma 函数 P/Q。
 */
public final class Gamma {

    private static final double[] LANCZOS = {
            0.99999999999980993,
            676.5203681218851,
            -1259.1392167224028,
            771.32342877765313,
            -176.61502916214059,
            12.507343278686905,
            -0.13857109526572012,
            9.9843695780195716e-6,
            1.5056327351493116e-7
    };
    private static final double EPS = 1.0e-14;
    private static final int MAX_ITER = 300;

    private Gamma() {
    }

    public static double gamma(double x) {
        if (Double.isNaN(x)) {
            return Double.NaN;
        }
        if (x <= 0.0 && Math.floor(x) == x) {
            return Double.NaN;
        }
        if (x < 0.5) {
            return Math.PI / (Math.sin(Math.PI * x) * gamma(1.0 - x));
        }
        return Math.exp(logGamma(x));
    }

    public static double logGamma(double x) {
        if (Double.isNaN(x)) {
            return Double.NaN;
        }
        if (x <= 0.0 && Math.floor(x) == x) {
            return Double.NaN;
        }
        if (x < 0.5) {
            return Math.log(Math.PI / Math.abs(Math.sin(Math.PI * x))) - logGamma(1.0 - x);
        }
        double z = x - 1.0;
        double sum = LANCZOS[0];
        for (int i = 1; i < LANCZOS.length; i++) {
            sum += LANCZOS[i] / (z + i);
        }
        double t = z + 7.5;
        return 0.5 * Math.log(2.0 * Math.PI) + (z + 0.5) * Math.log(t) - t + Math.log(sum);
    }

    public static double regularizedGammaP(double a, double x) {
        if (a <= 0.0 || Double.isNaN(a) || Double.isNaN(x)) {
            return Double.NaN;
        }
        if (x <= 0.0) {
            return 0.0;
        }
        if (Double.isInfinite(x)) {
            return 1.0;
        }
        if (x < a + 1.0) {
            return seriesP(a, x);
        }
        return 1.0 - continuedFractionQ(a, x);
    }

    public static double regularizedGammaQ(double a, double x) {
        if (a <= 0.0 || Double.isNaN(a) || Double.isNaN(x)) {
            return Double.NaN;
        }
        if (x <= 0.0) {
            return 1.0;
        }
        if (Double.isInfinite(x)) {
            return 0.0;
        }
        if (x < a + 1.0) {
            return 1.0 - seriesP(a, x);
        }
        return continuedFractionQ(a, x);
    }

    private static double seriesP(double a, double x) {
        double ap = a;
        double sum = 1.0 / a;
        double term = sum;
        for (int i = 0; i < MAX_ITER; i++) {
            ap += 1.0;
            term *= x / ap;
            sum += term;
            if (Math.abs(term) <= Math.abs(sum) * EPS) {
                break;
            }
        }
        double logPre = a * Math.log(x) - x - logGamma(a);
        return sum * Math.exp(logPre);
    }

    private static double continuedFractionQ(double a, double x) {
        double b = x + 1.0 - a;
        double c = 1.0 / 1.0e-300;
        double d = 1.0 / b;
        double h = d;
        for (int i = 1; i <= MAX_ITER; i++) {
            double an = -i * (i - a);
            b += 2.0;
            d = an * d + b;
            if (Math.abs(d) < 1.0e-300) {
                d = 1.0e-300;
            }
            c = b + an / c;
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
        double logPre = a * Math.log(x) - x - logGamma(a);
        return Math.exp(logPre) * h;
    }
}
