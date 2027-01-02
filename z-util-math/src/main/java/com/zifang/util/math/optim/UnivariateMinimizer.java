package com.zifang.util.math.optim;

import java.util.function.DoubleUnaryOperator;

/**
 * 一元函数最小化：黄金分割法。
 */
public final class UnivariateMinimizer {

    private UnivariateMinimizer() {
    }

    public static double minimize(DoubleUnaryOperator function, double lower, double upper, double tolerance) {
        if (lower == upper) {
            throw new IllegalArgumentException("bounds must differ");
        }
        final double invPhi = (Math.sqrt(5.0) - 1.0) / 2.0;
        double a = Math.min(lower, upper);
        double b = Math.max(lower, upper);
        double c = b - invPhi * (b - a);
        double d = a + invPhi * (b - a);
        double fc = function.applyAsDouble(c);
        double fd = function.applyAsDouble(d);
        for (int i = 0; i < 200 && Math.abs(b - a) > tolerance; i++) {
            if (fc < fd) {
                b = d;
                d = c;
                fd = fc;
                c = b - invPhi * (b - a);
                fc = function.applyAsDouble(c);
            } else {
                a = c;
                c = d;
                fc = fd;
                d = a + invPhi * (b - a);
                fd = function.applyAsDouble(d);
            }
        }
        return 0.5 * (a + b);
    }
}
