package com.zifang.util.math.fraction;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FractionTest {

    @Test
    void normalizationAndParsing() {
        Fraction f = Fraction.of(6, -8);
        assertEquals(-3, f.getNumerator());
        assertEquals(4, f.getDenominator());
        assertEquals(Fraction.of(-3, 4), Fraction.parse("6/-8"));
        assertEquals(2, Fraction.parse("2").getNumerator());
        assertThrows(ArithmeticException.class, () -> Fraction.of(1, 0));
    }

    @Test
    void arithmetic() {
        Fraction a = Fraction.of(1, 2);
        Fraction b = Fraction.of(1, 3);
        assertEquals(Fraction.of(5, 6), a.add(b));
        assertEquals(Fraction.of(1, 6), a.subtract(b));
        assertEquals(Fraction.of(1, 6), a.multiply(b));
        assertEquals(Fraction.of(3, 2), a.divide(b));
        assertEquals(Fraction.of(-1, 2), a.negate());
        assertEquals(Fraction.of(2, 1), a.reciprocal());
        assertEquals(0.5, a.doubleValue(), 0.0);
        assertTrue(a.compareTo(b) > 0);
        assertThrows(ArithmeticException.class, () -> Fraction.of(Integer.MAX_VALUE, 1).add(Fraction.ONE));
        assertThrows(ArithmeticException.class, () -> a.divide(Fraction.ZERO));
    }

    @Test
    void bigFraction() {
        BigFraction a = BigFraction.parse("12345678901234567890/3");
        BigInteger expected = new BigInteger("4115226300411522630");
        assertEquals(expected, a.getNumerator());
        assertEquals(BigInteger.ONE, a.getDenominator());
        BigFraction b = BigFraction.of(1, 7);
        BigFraction sum = b.add(b).add(b);
        assertEquals(BigFraction.of(3, 7), sum);
        assertEquals(b.divide(b), BigFraction.ONE);
        assertEquals(new BigDecimal("0.142857"), b.bigDecimalValue(6, RoundingMode.HALF_UP));
        assertEquals(1.0 / 7.0, b.doubleValue(), 0.0);
        assertEquals(BigFraction.of(1, 2), BigFraction.of(2, 4));
    }
}
