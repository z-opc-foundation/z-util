package com.zifang.util.math.optim;

/**
 * 多元实值目标函数。
 */
@FunctionalInterface
public interface MultivariateFunction {

    double value(double[] x);
}
