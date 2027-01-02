package com.zifang.util.math.complex;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ComplexTest {

    private static final double EPS = 1.0e-12;

    @Test
    void arithmetic() {
        Complex a = Complex.of(3.0, 4.0);
        Complex b = Complex.of(1.0, -2.0);
        assertEquals(4.0, a.add(b).real(), EPS);
        assertEquals(2.0, a.add(b).imaginary(), EPS);
        assertEquals(2.0, a.subtract(b).real(), EPS);
        assertEquals(6.0, a.subtract(b).imaginary(), EPS);
        assertEquals(11.0, a.multiply(b).real(), EPS);
        assertEquals(-2.0, a.multiply(b).imaginary(), EPS);
        Complex quotient = a.divide(b);
        assertEquals(-1.0, quotient.real(), EPS);
        assertEquals(2.0, quotient.imaginary(), EPS);
        assertEquals(1.5, a.divide(2.0).real(), 0.0);
        assertEquals(2.0, a.divide(2.0).imaginary(), 0.0);
        assertEquals(5.0, a.abs(), EPS);
        assertEquals(Math.atan2(4.0, 3.0), a.arg(), EPS);
        assertEquals(-4.0, a.conjugate().imaginary(), 0.0);
        Complex product = a.multiply(a.reciprocal());
        assertEquals(1.0, product.real(), EPS);
        assertEquals(0.0, product.imaginary(), EPS);
        Complex iSquared = Complex.I.pow(2);
        assertEquals(-1.0, iSquared.real(), 0.0);
        assertEquals(0.0, iSquared.imaginary(), 0.0);
        assertEquals(Complex.valueOf(2.0), Complex.of(2.0, 0.0));
    }

    @Test
    void expLogSqrtPow() {
        Complex z = Complex.of(1.0, 2.0);
        Complex logExp = z.exp().log();
        assertEquals(z.real(), logExp.real(), 1.0e-10);
        assertEquals(z.imaginary(), logExp.imaginary(), 1.0e-10);
        Complex square = z.multiply(z);
        Complex root = square.sqrt();
        assertEquals(Math.abs(z.real()), Math.abs(root.real()), 1.0e-10);
        assertEquals(Math.abs(z.imaginary()), Math.abs(root.imaginary()), 1.0e-10);
        Complex pow = z.pow(3);
        Complex expected = z.multiply(z).multiply(z);
        assertEquals(expected.real(), pow.real(), 1.0e-10);
        assertEquals(expected.imaginary(), pow.imaginary(), 1.0e-10);
        Complex polar = Complex.polar(2.0, Math.PI / 2.0);
        assertEquals(0.0, polar.real(), 1.0e-12);
        assertEquals(2.0, polar.imaginary(), 1.0e-12);
    }

    @Test
    void trigIdentities() {
        Complex z = Complex.of(0.5, 0.75);
        Complex cos = z.cos();
        Complex sin = z.sin();
        Complex identity = cos.multiply(cos).add(sin.multiply(sin));
        assertEquals(1.0, identity.real(), 1.0e-12);
        assertEquals(0.0, identity.imaginary(), 1.0e-12);
        Complex sinOfI = Complex.I.sin();
        assertEquals(0.0, sinOfI.real(), 1.0e-12);
        assertEquals(Math.sinh(1.0), sinOfI.imaginary(), 1.0e-12);
        Complex expByIdentity = z.cosh().add(z.sinh());
        Complex exp = z.exp();
        assertEquals(exp.real(), expByIdentity.real(), 1.0e-12);
        assertEquals(exp.imaginary(), expByIdentity.imaginary(), 1.0e-12);
    }
}
