package com.zifang.util.math.special;

/**
 * 误差函数 erf 与互补误差函数 erfc。
 */
public final class Erf {

    private Erf() {
    }

    public static double erf(double x) {
        if (Double.isNaN(x)) {
            return Double.NaN;
        }
        if (x == 0.0) {
            return 0.0;
        }
        double sign = Math.signum(x);
        double abs = Math.abs(x);
        double p = Gamma.regularizedGammaP(0.5, abs * abs);
        return sign * p;
    }

    public static double erfc(double x) {
        if (Double.isNaN(x)) {
            return Double.NaN;
        }
        if (x >= 0.0) {
            return Gamma.regularizedGammaQ(0.5, x * x);
        }
        return 1.0 + erf(-x);
    }
}
