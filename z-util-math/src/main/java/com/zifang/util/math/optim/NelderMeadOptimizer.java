package com.zifang.util.math.optim;

/**
 * Nelder-Mead 单纯形法求解无约束多元函数最小值。
 */
public final class NelderMeadOptimizer {

    private static final double ALPHA = 1.0;
    private static final double GAMMA = 2.0;
    private static final double RHO = 0.5;
    private static final double SIGMA = 0.5;

    private NelderMeadOptimizer() {
    }

    public static OptimizationResult minimize(MultivariateFunction function, double[] start) {
        return minimize(function, start, 1000, 1.0e-10);
    }

    public static OptimizationResult minimize(MultivariateFunction function, double[] start,
                                              int maxIterations, double tolerance) {
        if (start == null || start.length == 0) {
            throw new IllegalArgumentException("start point must not be empty");
        }
        int n = start.length;
        double[][] simplex = new double[n + 1][n];
        double[] values = new double[n + 1];
        simplex[0] = start.clone();
        values[0] = function.value(simplex[0]);
        double step = Math.max(0.05, 0.05 * Math.max(1.0, maxAbs(start)));
        for (int i = 0; i < n; i++) {
            simplex[i + 1] = start.clone();
            simplex[i + 1][i] += step;
            values[i + 1] = function.value(simplex[i + 1]);
        }

        for (int iteration = 1; iteration <= maxIterations; iteration++) {
            int best = 0;
            int worst = 0;
            int secondWorst = 0;
            for (int i = 1; i <= n; i++) {
                if (values[i] < values[best]) {
                    best = i;
                }
                if (values[i] > values[worst]) {
                    worst = i;
                }
            }
            secondWorst = -1;
            for (int i = 0; i <= n; i++) {
                if (i != worst && (secondWorst < 0 || values[i] > values[secondWorst])) {
                    secondWorst = i;
                }
            }
            double spread = Math.abs(values[worst] - values[best]);
            if (spread <= tolerance && maxSimplexDistance(simplex, best) <= tolerance) {
                return new OptimizationResult(simplex[best], values[best], iteration, true);
            }

            double[] centroid = centroid(simplex, worst, n);
            double[] reflected = combine(centroid, simplex[worst], ALPHA);
            double reflectedValue = function.value(reflected);

            if (reflectedValue < values[best]) {
                double[] expanded = combine(centroid, simplex[worst], GAMMA);
                double expandedValue = function.value(expanded);
                if (expandedValue < reflectedValue) {
                    simplex[worst] = expanded;
                    values[worst] = expandedValue;
                } else {
                    simplex[worst] = reflected;
                    values[worst] = reflectedValue;
                }
            } else if (reflectedValue < values[secondWorst]) {
                simplex[worst] = reflected;
                values[worst] = reflectedValue;
            } else {
                double[] contracted;
                if (reflectedValue < values[worst]) {
                    contracted = combine(centroid, simplex[worst], RHO);
                } else {
                    contracted = combine(centroid, simplex[worst], -RHO);
                }
                double contractedValue = function.value(contracted);
                if (contractedValue < Math.min(values[worst], reflectedValue)) {
                    simplex[worst] = contracted;
                    values[worst] = contractedValue;
                } else {
                    for (int i = 0; i <= n; i++) {
                        if (i == best) {
                            continue;
                        }
                        for (int j = 0; j < n; j++) {
                            simplex[i][j] = simplex[best][j] + SIGMA * (simplex[i][j] - simplex[best][j]);
                        }
                        values[i] = function.value(simplex[i]);
                    }
                }
            }
        }
        int best = 0;
        for (int i = 1; i <= n; i++) {
            if (values[i] < values[best]) {
                best = i;
            }
        }
        return new OptimizationResult(simplex[best], values[best], maxIterations, false);
    }

    private static double[] centroid(double[][] simplex, int excluded, int n) {
        double[] c = new double[n];
        for (int i = 0; i <= n; i++) {
            if (i == excluded) {
                continue;
            }
            for (int j = 0; j < n; j++) {
                c[j] += simplex[i][j];
            }
        }
        for (int j = 0; j < n; j++) {
            c[j] /= n;
        }
        return c;
    }

    private static double[] combine(double[] centroid, double[] worst, double factor) {
        double[] out = new double[centroid.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = centroid[i] + factor * (centroid[i] - worst[i]);
        }
        return out;
    }

    private static double maxSimplexDistance(double[][] simplex, int best) {
        double max = 0.0;
        for (int i = 0; i < simplex.length; i++) {
            for (int j = 0; j < simplex[i].length; j++) {
                max = Math.max(max, Math.abs(simplex[i][j] - simplex[best][j]));
            }
        }
        return max;
    }

    private static double maxAbs(double[] values) {
        double max = 0.0;
        for (double v : values) {
            max = Math.max(max, Math.abs(v));
        }
        return max;
    }
}
