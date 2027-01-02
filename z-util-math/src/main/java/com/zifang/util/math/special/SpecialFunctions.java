package com.zifang.util.math.special;

/**
 * 特殊函数统一入口。
 */
public final class SpecialFunctions {

    private SpecialFunctions() {
    }

    public static double gamma(double x) {
        return Gamma.gamma(x);
    }

    public static double logGamma(double x) {
        return Gamma.logGamma(x);
    }

    public static double regularizedGammaP(double a, double x) {
        return Gamma.regularizedGammaP(a, x);
    }

    public static double regularizedGammaQ(double a, double x) {
        return Gamma.regularizedGammaQ(a, x);
    }

    public static double beta(double a, double b) {
        return Beta.beta(a, b);
    }

    public static double logBeta(double a, double b) {
        return Beta.logBeta(a, b);
    }

    public static double regularizedBeta(double x, double a, double b) {
        return Beta.regularizedBeta(x, a, b);
    }

    public static double erf(double x) {
        return Erf.erf(x);
    }

    public static double erfc(double x) {
        return Erf.erfc(x);
    }
}
