package com.zifang.util.math.ode;

/**
 * ODE 积分结果。
 */
public final class OdeResult {

    private final double t;
    private final double[] y;
    private final int steps;

    public OdeResult(double t, double[] y, int steps) {
        this.t = t;
        this.y = y.clone();
        this.steps = steps;
    }

    public double getT() {
        return t;
    }

    public double[] getY() {
        return y.clone();
    }

    public int getSteps() {
        return steps;
    }
}
