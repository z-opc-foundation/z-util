package com.zifang.util.math.optim;

/**
 * 带回溯线搜索的梯度下降优化器。
 */
public final class GradientDescentOptimizer {

    private GradientDescentOptimizer() {
    }

    public static OptimizationResult minimize(MultivariateFunction function, double[] start) {
        return minimize(function, start, null, 0.1, 1.0e-8, 1000);
    }

    public static OptimizationResult minimize(GradientFunction function, double[] start) {
        return minimize(function, start, function, 0.1, 1.0e-8, 1000);
    }

    public static OptimizationResult minimize(MultivariateFunction function, double[] start,
                                              double learningRate, double tolerance, int maxIterations) {
        return minimize(function, start, null, learningRate, tolerance, maxIterations);
    }

    public static OptimizationResult minimize(MultivariateFunction function, double[] start,
                                              GradientFunction gradient, double learningRate,
                                              double tolerance, int maxIterations) {
        if (start == null || start.length == 0) {
            throw new IllegalArgumentException("start point must not be empty");
        }
        int n = start.length;
        double[] x = start.clone();
        double value = function.value(x);
        if (learningRate <= 0.0) {
            learningRate = 0.1;
        }
        for (int iteration = 1; iteration <= maxIterations; iteration++) {
            double[] g = gradient == null ? finiteGradient(function, x) : gradient.gradient(x);
            double norm = 0.0;
            for (double v : g) {
                norm += v * v;
            }
            norm = Math.sqrt(norm);
            if (norm <= tolerance) {
                return new OptimizationResult(x, value, iteration, true);
            }
            double step = learningRate;
            boolean accepted = false;
            double[] candidate = new double[n];
            double candidateValue = value;
            for (int ls = 0; ls < 40; ls++, step *= 0.5) {
                for (int i = 0; i < n; i++) {
                    candidate[i] = x[i] - step * g[i];
                }
                candidateValue = function.value(candidate);
                if (candidateValue < value) {
                    accepted = true;
                    break;
                }
            }
            if (!accepted) {
                return new OptimizationResult(x, value, iteration, false);
            }
            double maxMove = 0.0;
            for (int i = 0; i < n; i++) {
                maxMove = Math.max(maxMove, Math.abs(candidate[i] - x[i]));
            }
            x = candidate;
            value = candidateValue;
            if (maxMove <= tolerance) {
                return new OptimizationResult(x, value, iteration, true);
            }
        }
        return new OptimizationResult(x, value, maxIterations, false);
    }

    private static double[] finiteGradient(MultivariateFunction function, double[] x) {
        double[] g = new double[x.length];
        for (int i = 0; i < x.length; i++) {
            double h = Math.max(1.0e-6, Math.abs(x[i]) * 1.0e-6);
            double original = x[i];
            x[i] = original + h;
            double f1 = function.value(x);
            x[i] = original - h;
            double f2 = function.value(x);
            x[i] = original;
            g[i] = (f1 - f2) / (2.0 * h);
        }
        return g;
    }
}
