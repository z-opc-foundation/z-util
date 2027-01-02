package com.zifang.util.math.analysis;

import org.junit.jupiter.api.Test;

import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalysisTest {

    @Test
    void polynomials() {
        PolynomialFunction p = new PolynomialFunction(1.0, 2.0, 3.0);
        assertEquals(2, p.degree());
        assertEquals(17.0, p.value(2.0), 0.0);
        assertEquals(2.0 + 6.0 * 2.0, p.derivative().value(2.0), 0.0);
        assertEquals(new PolynomialFunction(1.0, 2.0, 3.0), p);
        assertEquals(new PolynomialFunction(2.0, 4.0, 6.0), p.add(p));
        PolynomialFunction product = new PolynomialFunction(1.0, 1.0).multiply(new PolynomialFunction(1.0, -1.0));
        assertEquals(-24.0, product.value(5.0), 1.0e-12);
        assertEquals(1.0, product.value(0.0), 1.0e-12);

        double[] x = {0, 1, 2, 3};
        double[] y = {1, 3, 5, 7};
        PolynomialFunction line = Polynomials.fit(x, y, 1);
        assertEquals(1.0, line.getCoefficients()[0], 1.0e-10);
        assertEquals(2.0, line.getCoefficients()[1], 1.0e-10);

        double[] yQuad = {2, 3, 6, 11};
        PolynomialFunction quad = Polynomials.fit(x, yQuad, 2);
        assertEquals(2.0, quad.getCoefficients()[0], 1.0e-9);
        assertEquals(0.0, quad.getCoefficients()[1], 1.0e-9);
        assertEquals(1.0, quad.getCoefficients()[2], 1.0e-9);

        PolynomialFunction interpolated = Polynomials.interpolate(new double[]{-1, 0, 2},
                new double[]{-2, 0, 4});
        assertEquals(2.0, interpolated.value(1.0), 1.0e-10);
        assertEquals(-2.0, interpolated.value(-1.0), 1.0e-10);
        assertThrows(IllegalArgumentException.class, () -> Polynomials.fit(x, y, -1));
    }

    @Test
    void integration() {
        DoubleUnaryOperator sin = Math::sin;
        double exact = 2.0;
        assertEquals(exact, NumericalIntegration.simpson(sin, 0.0, Math.PI, 100), 1.0e-7);
        assertEquals(exact, NumericalIntegration.adaptiveSimpson(sin, 0.0, Math.PI, 1.0e-12), 1.0e-10);
        assertEquals(exact, NumericalIntegration.romberg(sin, 0.0, Math.PI, 1.0e-12), 1.0e-10);
        assertEquals(Math.exp(1.0) - 1.0,
                NumericalIntegration.romberg(Math::exp, 0.0, 1.0, 1.0e-12), 1.0e-10);
        assertEquals(-(Math.exp(1.0) - 1.0),
                NumericalIntegration.adaptiveSimpson(Math::exp, 1.0, 0.0, 1.0e-12), 1.0e-10);
        assertEquals(0.0, NumericalIntegration.adaptiveSimpson(Math::exp, 2.0, 2.0, 1.0e-12), 0.0);
        assertThrows(IllegalArgumentException.class, () -> NumericalIntegration.simpson(sin, 0, 1, 3));
    }

    @Test
    void differentiationAndRoots() {
        DoubleUnaryOperator sin = Math::sin;
        assertEquals(Math.cos(1.0), NumericalDifferentiation.centralDifference(sin, 1.0, 1.0e-6), 1.0e-9);
        assertEquals(Math.cos(1.0), NumericalDifferentiation.richardson(sin, 1.0), 1.0e-9);
        assertEquals(-Math.sin(1.0), NumericalDifferentiation.secondDerivative(sin, 1.0, 1.0e-5), 1.0e-6);

        DoubleUnaryOperator quadratic = x -> x * x - 2.0;
        double root = Math.sqrt(2.0);
        assertEquals(root, RootFinder.bisection(quadratic, 0.0, 2.0, 1.0e-12), 1.0e-10);
        assertEquals(root, RootFinder.newton(quadratic, x -> 2.0 * x, 1.0, 1.0e-12, 50), 1.0e-10);
        assertEquals(root, RootFinder.newton(quadratic, 1.0, 1.0e-7, 100), 1.0e-6);
        assertEquals(root, RootFinder.secant(quadratic, 1.0, 2.0, 1.0e-12, 50), 1.0e-10);
        assertEquals(root, RootFinder.brent(quadratic, 0.0, 2.0, 1.0e-12, 100), 1.0e-10);
        assertEquals(root, RootFinder.brent(quadratic, 2.0, 0.0, 1.0e-12), 1.0e-10);
        assertThrows(IllegalArgumentException.class, () -> RootFinder.bisection(quadratic, 2.0, 3.0, 1.0e-12));
    }

    @Test
    void interpolation() {
        double[] x = {0, 1, 2, 3};
        double[] y = {0, 1, 4, 9};
        assertEquals(2.5, Interpolation.linear(x, y, 1.5), 1.0e-12);
        assertEquals(2.25, Interpolation.lagrange(x, y, 1.5), 1.0e-10);
        CubicSpline spline = Interpolation.cubicSpline(x, y);
        assertEquals(0.0, spline.value(0.0), 0.0);
        assertEquals(1.0, spline.value(1.0), 0.0);
        assertEquals(4.0, spline.value(2.0), 0.0);
        assertEquals(9.0, spline.value(3.0), 0.0);
        assertTrue(spline.value(1.5) > 2.0 && spline.value(1.5) < 3.0);
        CubicSpline line = Interpolation.cubicSpline(new double[]{0, 1, 2}, new double[]{1, 3, 5});
        assertEquals(4.0, line.value(1.5), 1.0e-12);
        assertThrows(IllegalArgumentException.class, () -> Interpolation.cubicSpline(new double[]{0, 0}, new double[]{1, 2}));
    }
}
