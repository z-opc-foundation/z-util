package com.zifang.util.math.analysis;

import java.util.function.DoubleUnaryOperator;

/**
 * 一元非线性方程求根：二分、Newton、割线、Brent。
 */
public final class RootFinder {

    private RootFinder() {
    }

    public static double bisection(DoubleUnaryOperator f, double a, double b, double tolerance) {
        double fa = f.applyAsDouble(a);
        double fb = f.applyAsDouble(b);
        if (fa == 0.0) {
            return a;
        }
        if (fb == 0.0) {
            return b;
        }
        if (fa * fb > 0.0) {
            throw new IllegalArgumentException("function values at endpoints have same sign");
        }
        for (int i = 0; i < 200; i++) {
            double mid = 0.5 * (a + b);
            double fm = f.applyAsDouble(mid);
            if (Math.abs(fm) <= tolerance || Math.abs(b - a) <= tolerance * Math.max(1.0, Math.abs(mid))) {
                return mid;
            }
            if (fa * fm < 0.0) {
                b = mid;
                fb = fm;
            } else {
                a = mid;
                fa = fm;
            }
        }
        return 0.5 * (a + b);
    }

    public static double newton(DoubleUnaryOperator f, DoubleUnaryOperator derivative, double initialGuess,
                                double tolerance, int maxIterations) {
        double x = initialGuess;
        for (int i = 0; i < maxIterations; i++) {
            double fx = f.applyAsDouble(x);
            if (Math.abs(fx) <= tolerance) {
                return x;
            }
            double df = derivative.applyAsDouble(x);
            if (df == 0.0 || Double.isNaN(df)) {
                throw new ArithmeticException("zero derivative at iteration " + i);
            }
            double next = x - fx / df;
            if (Math.abs(next - x) <= tolerance * Math.max(1.0, Math.abs(next))) {
                return next;
            }
            x = next;
        }
        throw new IllegalStateException("newton did not converge in " + maxIterations + " iterations");
    }

    public static double newton(DoubleUnaryOperator f, double initialGuess, double tolerance, int maxIterations) {
        return newton(f, x -> NumericalDifferentiation.richardson(f, x), initialGuess, tolerance, maxIterations);
    }

    public static double secant(DoubleUnaryOperator f, double x0, double x1, double tolerance, int maxIterations) {
        double f0 = f.applyAsDouble(x0);
        double f1 = f.applyAsDouble(x1);
        for (int i = 0; i < maxIterations; i++) {
            if (Math.abs(f1) <= tolerance) {
                return x1;
            }
            if (f1 == f0) {
                throw new ArithmeticException("secant denominator is zero");
            }
            double x2 = x1 - f1 * (x1 - x0) / (f1 - f0);
            x0 = x1;
            f0 = f1;
            x1 = x2;
            f1 = f.applyAsDouble(x1);
        }
        throw new IllegalStateException("secant did not converge in " + maxIterations + " iterations");
    }

    public static double brent(DoubleUnaryOperator f, double a, double b, double tolerance, int maxIterations) {
        double fa = f.applyAsDouble(a);
        double fb = f.applyAsDouble(b);
        if (fa == 0.0) {
            return a;
        }
        if (fb == 0.0) {
            return b;
        }
        if (fa * fb > 0.0) {
            throw new IllegalArgumentException("function values at endpoints have same sign");
        }
        double c = a;
        double fc = fa;
        double d = b - a;
        double e = d;
        for (int iter = 0; iter < maxIterations; iter++) {
            if (fb * fc > 0.0) {
                c = a;
                fc = fa;
                d = b - a;
                e = d;
            }
            if (Math.abs(fc) < Math.abs(fb)) {
                a = b;
                b = c;
                c = a;
                fa = fb;
                fb = fc;
                fc = fa;
            }
            double tol = 2.0 * 2.220446049250313e-16 * Math.abs(b) + 0.5 * tolerance;
            double m = 0.5 * (c - b);
            if (Math.abs(m) <= tol || fb == 0.0) {
                return b;
            }
            if (Math.abs(e) >= tol && Math.abs(fa) > Math.abs(fb)) {
                double s = fb / fa;
                double p;
                double q;
                if (a == c) {
                    p = 2.0 * m * s;
                    q = 1.0 - s;
                } else {
                    q = fa / fc;
                    double r = fb / fc;
                    p = s * (2.0 * m * q * (q - r) - (b - a) * (r - 1.0));
                    q = (q - 1.0) * (r - 1.0) * (s - 1.0);
                }
                if (p > 0.0) {
                    q = -q;
                } else {
                    p = -p;
                }
                if (2.0 * p < Math.min(3.0 * m * q - Math.abs(tol * q), Math.abs(e * q))) {
                    e = d;
                    d = p / q;
                } else {
                    d = m;
                    e = d;
                }
            } else {
                d = m;
                e = d;
            }
            a = b;
            fa = fb;
            if (Math.abs(d) > tol) {
                b += d;
            } else {
                b += (m >= 0 ? tol : -tol);
            }
            fb = f.applyAsDouble(b);
        }
        return b;
    }

    public static double brent(DoubleUnaryOperator f, double a, double b, double tolerance) {
        return brent(f, a, b, tolerance, 100);
    }
}
