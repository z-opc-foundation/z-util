package com.zifang.util.math.analysis;

import java.util.function.DoubleUnaryOperator;

/**
 * 数值微分：前向/中心差分与 Richardson 外推。
 */
public final class NumericalDifferentiation {

    private NumericalDifferentiation() {
    }

    public static double forwardDifference(DoubleUnaryOperator f, double x, double h) {
        return (f.applyAsDouble(x + h) - f.applyAsDouble(x)) / h;
    }

    public static double backwardDifference(DoubleUnaryOperator f, double x, double h) {
        return (f.applyAsDouble(x) - f.applyAsDouble(x - h)) / h;
    }

    public static double centralDifference(DoubleUnaryOperator f, double x, double h) {
        return (f.applyAsDouble(x + h) - f.applyAsDouble(x - h)) / (2.0 * h);
    }

    public static double richardson(DoubleUnaryOperator f, double x) {
        double h = Math.max(1.0, Math.abs(x)) * 1.0e-5;
        double d1 = centralDifference(f, x, h);
        double d2 = centralDifference(f, x, h / 2.0);
        return (4.0 * d2 - d1) / 3.0;
    }

    public static double secondDerivative(DoubleUnaryOperator f, double x, double h) {
        return (f.applyAsDouble(x + h) - 2.0 * f.applyAsDouble(x) + f.applyAsDouble(x - h)) / (h * h);
    }
}
