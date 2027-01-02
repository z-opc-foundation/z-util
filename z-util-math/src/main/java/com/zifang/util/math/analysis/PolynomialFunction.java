package com.zifang.util.math.analysis;

import java.util.Arrays;

/**
 * 实系数多项式，系数按升幂排列：c[0] + c[1]x + c[2]x^2 + ...。
 */
public final class PolynomialFunction {

    private final double[] coefficients;

    public PolynomialFunction(double... coefficients) {
        if (coefficients == null || coefficients.length == 0) {
            throw new IllegalArgumentException("coefficients must not be empty");
        }
        this.coefficients = coefficients.clone();
    }

    public int degree() {
        int d = coefficients.length - 1;
        while (d > 0 && coefficients[d] == 0.0) {
            d--;
        }
        return d;
    }

    public double[] getCoefficients() {
        return coefficients.clone();
    }

    public double value(double x) {
        double result = 0.0;
        for (int i = coefficients.length - 1; i >= 0; i--) {
            result = result * x + coefficients[i];
        }
        return result;
    }

    public double[] values(double[] xs) {
        double[] out = new double[xs.length];
        for (int i = 0; i < xs.length; i++) {
            out[i] = value(xs[i]);
        }
        return out;
    }

    public PolynomialFunction derivative() {
        if (coefficients.length <= 1) {
            return new PolynomialFunction(0.0);
        }
        double[] d = new double[coefficients.length - 1];
        for (int i = 1; i < coefficients.length; i++) {
            d[i - 1] = coefficients[i] * i;
        }
        return new PolynomialFunction(d);
    }

    public PolynomialFunction add(PolynomialFunction other) {
        int n = Math.max(coefficients.length, other.coefficients.length);
        double[] sum = new double[n];
        for (int i = 0; i < coefficients.length; i++) {
            sum[i] += coefficients[i];
        }
        for (int i = 0; i < other.coefficients.length; i++) {
            sum[i] += other.coefficients[i];
        }
        return new PolynomialFunction(sum);
    }

    public PolynomialFunction multiply(PolynomialFunction other) {
        double[] product = new double[coefficients.length + other.coefficients.length - 1];
        for (int i = 0; i < coefficients.length; i++) {
            for (int j = 0; j < other.coefficients.length; j++) {
                product[i + j] += coefficients[i] * other.coefficients[j];
            }
        }
        return new PolynomialFunction(product);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PolynomialFunction)) {
            return false;
        }
        return Arrays.equals(coefficients, ((PolynomialFunction) obj).coefficients);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(coefficients);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < coefficients.length; i++) {
            double c = coefficients[i];
            if (c == 0.0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(c >= 0 ? " + " : " - ");
            } else if (c < 0) {
                sb.append('-');
            }
            double abs = Math.abs(c);
            if (i == 0) {
                sb.append(abs);
            } else if (i == 1) {
                sb.append(abs).append("x");
            } else {
                sb.append(abs).append("x^").append(i);
            }
        }
        return sb.length() == 0 ? "0" : sb.toString();
    }
}
