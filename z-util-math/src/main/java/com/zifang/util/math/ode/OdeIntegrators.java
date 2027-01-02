package com.zifang.util.math.ode;

/**
 * 常微分方程数值积分器：Euler、经典 RK4、自适应 Dormand-Prince RK45。
 */
public final class OdeIntegrators {

    private OdeIntegrators() {
    }

    public static OdeResult euler(OdeFunction function, double t0, double t1, double[] y0, int steps) {
        if (steps <= 0) {
            throw new IllegalArgumentException("steps must be > 0");
        }
        double h = (t1 - t0) / steps;
        double[] y = y0.clone();
        double t = t0;
        for (int i = 0; i < steps; i++) {
            double[] k = function.compute(t, y);
            for (int j = 0; j < y.length; j++) {
                y[j] += h * k[j];
            }
            t += h;
        }
        return new OdeResult(t, y, steps);
    }

    public static OdeResult rk4(OdeFunction function, double t0, double t1, double[] y0, int steps) {
        if (steps <= 0) {
            throw new IllegalArgumentException("steps must be > 0");
        }
        double h = (t1 - t0) / steps;
        double[] y = y0.clone();
        double t = t0;
        for (int i = 0; i < steps; i++) {
            double[] k1 = function.compute(t, y);
            double[] y2 = addScaled(y, k1, 0.5 * h);
            double[] k2 = function.compute(t + 0.5 * h, y2);
            double[] y3 = addScaled(y, k2, 0.5 * h);
            double[] k3 = function.compute(t + 0.5 * h, y3);
            double[] y4 = addScaled(y, k3, h);
            double[] k4 = function.compute(t + h, y4);
            for (int j = 0; j < y.length; j++) {
                y[j] += h / 6.0 * (k1[j] + 2.0 * k2[j] + 2.0 * k3[j] + k4[j]);
            }
            t += h;
        }
        return new OdeResult(t, y, steps);
    }

    public static OdeResult rk45(OdeFunction function, double t0, double t1, double[] y0,
                                 double tolerance, double minStep, double maxStep) {
        double direction = t1 >= t0 ? 1.0 : -1.0;
        double t = t0;
        double[] y = y0.clone();
        double h = Math.min(maxStep, Math.abs(t1 - t0));
        if (h == 0.0) {
            return new OdeResult(t, y, 0);
        }
        h = direction * Math.max(minStep, Math.min(maxStep, h));
        int steps = 0;
        int maxSteps = 1_000_000;
        while (direction * (t - t1) < -1.0e-15 && steps < maxSteps) {
            if (direction * (t + h - t1) > 0.0) {
                h = t1 - t;
            }
            double[][] k = new double[7][];
            k[0] = function.compute(t, y);
            k[1] = function.compute(t + h / 5.0, addScaled(y, k[0], h / 5.0));
            k[2] = function.compute(t + 3.0 * h / 10.0,
                    addCombined(y, h, k[0], 3.0 / 40.0, k[1], 9.0 / 40.0));
            k[3] = function.compute(t + 4.0 * h / 5.0,
                    addCombined(y, h, k[0], 44.0 / 45.0, k[1], -56.0 / 15.0, k[2], 32.0 / 9.0));
            k[4] = function.compute(t + 8.0 * h / 9.0,
                    addCombined(y, h, k[0], 19372.0 / 6561.0, k[1], -25360.0 / 2187.0,
                            k[2], 64448.0 / 6561.0, k[3], -212.0 / 729.0));
            k[5] = function.compute(t + h,
                    addCombined(y, h, k[0], 9017.0 / 3168.0, k[1], -355.0 / 33.0,
                            k[2], 46732.0 / 5247.0, k[3], 49.0 / 176.0, k[4], -5103.0 / 18656.0));
            double[] y5 = addCombined(y, h, k[0], 35.0 / 384.0, k[2], 500.0 / 1113.0,
                    k[3], 125.0 / 192.0, k[4], -2187.0 / 6784.0, k[5], 11.0 / 84.0);
            k[6] = function.compute(t + h, y5);
            double[] y4 = addCombined(y, h, k[0], 5179.0 / 57600.0, k[2], 7571.0 / 16695.0,
                    k[3], 393.0 / 640.0, k[4], -92097.0 / 339200.0, k[5], 187.0 / 2100.0, k[6], 1.0 / 40.0);
            double error = 0.0;
            for (int i = 0; i < y.length; i++) {
                error += Math.abs(y5[i] - y4[i]);
            }
            error /= Math.max(1, y.length);
            if (error <= tolerance || Math.abs(h) <= minStep) {
                t += h;
                y = y5;
                steps++;
            }
            double factor = error == 0.0 ? 5.0 : 0.9 * Math.pow(tolerance / error, 0.2);
            factor = Math.max(0.2, Math.min(5.0, factor));
            h = direction * Math.max(minStep, Math.min(maxStep, Math.abs(h) * factor));
        }
        return new OdeResult(t, y, steps);
    }

    private static double[] addScaled(double[] y, double[] k, double factor) {
        double[] out = new double[y.length];
        for (int i = 0; i < y.length; i++) {
            out[i] = y[i] + factor * k[i];
        }
        return out;
    }

    private static double[] addCombined(double[] y, double h, Object... terms) {
        double[] out = y.clone();
        for (int t = 0; t + 1 < terms.length; t += 2) {
            double[] k = (double[]) terms[t];
            double coefficient = ((Number) terms[t + 1]).doubleValue();
            for (int i = 0; i < out.length; i++) {
                out[i] += h * coefficient * k[i];
            }
        }
        return out;
    }
}
