package com.zifang.util.math.optim;

/**
 * 带梯度的多元目标函数。
 */
public interface GradientFunction extends MultivariateFunction {

    double[] gradient(double[] x);
}
