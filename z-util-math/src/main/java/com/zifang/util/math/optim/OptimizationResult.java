package com.zifang.util.math.optim;

/**
 * 优化结果。
 */
public final class OptimizationResult {

    private final double[] point;
    private final double value;
    private final int iterations;
    private final boolean converged;

    public OptimizationResult(double[] point, double value, int iterations, boolean converged) {
        this.point = point.clone();
        this.value = value;
        this.iterations = iterations;
        this.converged = converged;
    }

    public double[] getPoint() {
        return point.clone();
    }

    public double getValue() {
        return value;
    }

    public int getIterations() {
        return iterations;
    }

    public boolean isConverged() {
        return converged;
    }
}
