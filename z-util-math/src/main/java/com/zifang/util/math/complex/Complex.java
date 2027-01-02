package com.zifang.util.math.complex;

/**
 * 复数，支持基本算术、幂、三角函数与双曲函数。
 */
public final class Complex {

    public static final Complex ZERO = new Complex(0.0, 0.0);
    public static final Complex ONE = new Complex(1.0, 0.0);
    public static final Complex I = new Complex(0.0, 1.0);

    private final double real;
    private final double imaginary;

    public Complex(double real, double imaginary) {
        this.real = real;
        this.imaginary = imaginary;
    }

    public static Complex valueOf(double real) {
        return new Complex(real, 0.0);
    }

    public static Complex of(double real, double imaginary) {
        return new Complex(real, imaginary);
    }

    public static Complex polar(double modulus, double argument) {
        return new Complex(modulus * Math.cos(argument), modulus * Math.sin(argument));
    }

    public double real() {
        return real;
    }

    public double imaginary() {
        return imaginary;
    }

    public Complex add(Complex other) {
        return new Complex(real + other.real, imaginary + other.imaginary);
    }

    public Complex add(double value) {
        return new Complex(real + value, imaginary);
    }

    public Complex subtract(Complex other) {
        return new Complex(real - other.real, imaginary - other.imaginary);
    }

    public Complex subtract(double value) {
        return new Complex(real - value, imaginary);
    }

    public Complex multiply(Complex other) {
        return new Complex(
                real * other.real - imaginary * other.imaginary,
                real * other.imaginary + imaginary * other.real);
    }

    public Complex multiply(double factor) {
        return new Complex(real * factor, imaginary * factor);
    }

    public Complex divide(Complex other) {
        double denom = other.real * other.real + other.imaginary * other.imaginary;
        return new Complex(
                (real * other.real + imaginary * other.imaginary) / denom,
                (imaginary * other.real - real * other.imaginary) / denom);
    }

    public Complex divide(double divisor) {
        return new Complex(real / divisor, imaginary / divisor);
    }

    public Complex negate() {
        return new Complex(-real, -imaginary);
    }

    public Complex conjugate() {
        return new Complex(real, -imaginary);
    }

    public double abs() {
        return Math.hypot(real, imaginary);
    }

    public double arg() {
        return Math.atan2(imaginary, real);
    }

    public Complex reciprocal() {
        double denom = real * real + imaginary * imaginary;
        return new Complex(real / denom, -imaginary / denom);
    }

    public Complex sqrt() {
        if (real == 0.0 && imaginary == 0.0) {
            return ZERO;
        }
        double r = abs();
        double re = Math.sqrt((r + real) / 2.0);
        double im = Math.copySign(Math.sqrt(Math.max(0.0, (r - real) / 2.0)), imaginary);
        return new Complex(re, im);
    }

    public Complex exp() {
        double e = Math.exp(real);
        return new Complex(e * Math.cos(imaginary), e * Math.sin(imaginary));
    }

    public Complex log() {
        return new Complex(Math.log(abs()), arg());
    }

    public Complex pow(double exponent) {
        if (exponent == 0.0) {
            return ONE;
        }
        if (real == 0.0 && imaginary == 0.0) {
            return ZERO;
        }
        return polar(Math.pow(abs(), exponent), exponent * arg());
    }

    public Complex pow(int exponent) {
        if (exponent == 0) {
            return ONE;
        }
        if (exponent < 0) {
            return reciprocal().pow(-exponent);
        }
        Complex result = ONE;
        Complex base = this;
        int n = exponent;
        while (n > 0) {
            if ((n & 1) == 1) {
                result = result.multiply(base);
            }
            base = base.multiply(base);
            n >>= 1;
        }
        return result;
    }

    public Complex sin() {
        return new Complex(Math.sin(real) * Math.cosh(imaginary), Math.cos(real) * Math.sinh(imaginary));
    }

    public Complex cos() {
        return new Complex(Math.cos(real) * Math.cosh(imaginary), -Math.sin(real) * Math.sinh(imaginary));
    }

    public Complex tan() {
        return sin().divide(cos());
    }

    public Complex sinh() {
        return new Complex(Math.sinh(real) * Math.cos(imaginary), Math.cosh(real) * Math.sin(imaginary));
    }

    public Complex cosh() {
        return new Complex(Math.cosh(real) * Math.cos(imaginary), Math.sinh(real) * Math.sin(imaginary));
    }

    public Complex tanh() {
        return sinh().divide(cosh());
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Complex)) {
            return false;
        }
        Complex other = (Complex) obj;
        return Double.compare(real, other.real) == 0 && Double.compare(imaginary, other.imaginary) == 0;
    }

    @Override
    public int hashCode() {
        return 31 * Double.hashCode(real) + Double.hashCode(imaginary);
    }

    @Override
    public String toString() {
        if (imaginary == 0.0) {
            return Double.toString(real);
        }
        if (real == 0.0) {
            return imaginary + "i";
        }
        return imaginary < 0 ? real + " - " + (-imaginary) + "i" : real + " + " + imaginary + "i";
    }
}
