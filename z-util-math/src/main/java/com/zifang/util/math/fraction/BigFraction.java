package com.zifang.util.math.fraction;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/**
 * 任意精度有理数。
 */
public final class BigFraction implements Comparable<BigFraction> {

    public static final BigFraction ZERO = new BigFraction(BigInteger.ZERO, BigInteger.ONE);
    public static final BigFraction ONE = new BigFraction(BigInteger.ONE, BigInteger.ONE);

    private final BigInteger numerator;
    private final BigInteger denominator;

    public BigFraction(BigInteger numerator, BigInteger denominator) {
        if (denominator.signum() == 0) {
            throw new ArithmeticException("denominator must not be zero");
        }
        if (denominator.signum() < 0) {
            numerator = numerator.negate();
            denominator = denominator.negate();
        }
        BigInteger gcd = numerator.gcd(denominator);
        if (gcd.signum() == 0) {
            gcd = BigInteger.ONE;
        }
        this.numerator = numerator.divide(gcd);
        this.denominator = denominator.divide(gcd);
    }

    public static BigFraction of(BigInteger numerator, BigInteger denominator) {
        return new BigFraction(numerator, denominator);
    }

    public static BigFraction of(long numerator, long denominator) {
        return new BigFraction(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator));
    }

    public static BigFraction of(long value) {
        return new BigFraction(BigInteger.valueOf(value), BigInteger.ONE);
    }

    public static BigFraction parse(String text) {
        String s = text == null ? "" : text.trim();
        int slash = s.indexOf('/');
        if (slash >= 0) {
            return new BigFraction(new BigInteger(s.substring(0, slash).trim()),
                    new BigInteger(s.substring(slash + 1).trim()));
        }
        return new BigFraction(new BigInteger(s), BigInteger.ONE);
    }

    public BigInteger getNumerator() {
        return numerator;
    }

    public BigInteger getDenominator() {
        return denominator;
    }

    public BigFraction add(BigFraction other) {
        return new BigFraction(numerator.multiply(other.denominator).add(other.numerator.multiply(denominator)),
                denominator.multiply(other.denominator));
    }

    public BigFraction subtract(BigFraction other) {
        return new BigFraction(numerator.multiply(other.denominator).subtract(other.numerator.multiply(denominator)),
                denominator.multiply(other.denominator));
    }

    public BigFraction multiply(BigFraction other) {
        return new BigFraction(numerator.multiply(other.numerator), denominator.multiply(other.denominator));
    }

    public BigFraction divide(BigFraction other) {
        if (other.numerator.signum() == 0) {
            throw new ArithmeticException("division by zero");
        }
        return new BigFraction(numerator.multiply(other.denominator), denominator.multiply(other.numerator));
    }

    public BigFraction negate() {
        return new BigFraction(numerator.negate(), denominator);
    }

    public BigFraction reciprocal() {
        if (numerator.signum() == 0) {
            throw new ArithmeticException("division by zero");
        }
        return new BigFraction(denominator, numerator);
    }

    public double doubleValue() {
        return numerator.doubleValue() / denominator.doubleValue();
    }

    public BigDecimal bigDecimalValue(int scale, RoundingMode roundingMode) {
        return new BigDecimal(numerator).divide(new BigDecimal(denominator), scale, roundingMode);
    }

    @Override
    public int compareTo(BigFraction other) {
        return numerator.multiply(other.denominator).compareTo(other.numerator.multiply(denominator));
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof BigFraction)) {
            return false;
        }
        BigFraction other = (BigFraction) obj;
        return numerator.equals(other.numerator) && denominator.equals(other.denominator);
    }

    @Override
    public int hashCode() {
        return 31 * numerator.hashCode() + denominator.hashCode();
    }

    @Override
    public String toString() {
        return denominator.equals(BigInteger.ONE) ? numerator.toString() : numerator + "/" + denominator;
    }
}
