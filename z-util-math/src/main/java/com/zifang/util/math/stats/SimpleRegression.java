package com.zifang.util.math.stats;

/**
 * 一元线性回归 y = intercept + slope * x。
 */
public class SimpleRegression {

    private final double[] x;
    private final double[] y;
    private double slope;
    private double intercept;
    private double r;
    private double sumSquaredErrors;
    private boolean fitted;

    public SimpleRegression(double[] x, double[] y) {
        if (x == null || y == null || x.length != y.length || x.length < 2) {
            throw new IllegalArgumentException("need at least two paired observations");
        }
        this.x = x.clone();
        this.y = y.clone();
        fit();
    }

    public void fit() {
        int n = x.length;
        double meanX = 0.0;
        double meanY = 0.0;
        for (int i = 0; i < n; i++) {
            meanX += x[i];
            meanY += y[i];
        }
        meanX /= n;
        meanY /= n;
        double sxx = 0.0;
        double sxy = 0.0;
        double syy = 0.0;
        for (int i = 0; i < n; i++) {
            double dx = x[i] - meanX;
            double dy = y[i] - meanY;
            sxx += dx * dx;
            sxy += dx * dy;
            syy += dy * dy;
        }
        if (sxx == 0.0) {
            throw new IllegalArgumentException("x has zero variance");
        }
        slope = sxy / sxx;
        intercept = meanY - slope * meanX;
        r = syy == 0.0 ? Double.NaN : sxy / Math.sqrt(sxx * syy);
        sumSquaredErrors = 0.0;
        for (int i = 0; i < n; i++) {
            double residual = y[i] - (intercept + slope * x[i]);
            sumSquaredErrors += residual * residual;
        }
        fitted = true;
    }

    public double getSlope() {
        checkFitted();
        return slope;
    }

    public double getIntercept() {
        checkFitted();
        return intercept;
    }

    public double predict(double value) {
        checkFitted();
        return intercept + slope * value;
    }

    public double getR() {
        checkFitted();
        return r;
    }

    public double getRSquare() {
        return getR() * getR();
    }

    public double getMeanSquareError() {
        checkFitted();
        return x.length <= 2 ? Double.NaN : sumSquaredErrors / (x.length - 2.0);
    }

    public double getSlopeStandardError() {
        checkFitted();
        double meanX = 0.0;
        for (double v : x) {
            meanX += v;
        }
        meanX /= x.length;
        double sxx = 0.0;
        for (double v : x) {
            double d = v - meanX;
            sxx += d * d;
        }
        return Math.sqrt(getMeanSquareError() / sxx);
    }

    public double getInterceptStandardError() {
        checkFitted();
        double meanX = 0.0;
        for (double v : x) {
            meanX += v;
        }
        meanX /= x.length;
        double sxx = 0.0;
        for (double v : x) {
            double d = v - meanX;
            sxx += d * d;
        }
        return Math.sqrt(getMeanSquareError() * (1.0 / x.length + meanX * meanX / sxx));
    }

    public double[] residuals() {
        checkFitted();
        double[] out = new double[x.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = y[i] - predict(x[i]);
        }
        return out;
    }

    private void checkFitted() {
        if (!fitted) {
            throw new IllegalStateException("regression is not fitted");
        }
    }
}
