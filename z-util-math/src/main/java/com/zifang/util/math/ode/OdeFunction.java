package com.zifang.util.math.ode;

/**
 * 一阶常微分方程组 dy/dt = f(t, y)。
 */
@FunctionalInterface
public interface OdeFunction {

    double[] compute(double t, double[] y);
}
