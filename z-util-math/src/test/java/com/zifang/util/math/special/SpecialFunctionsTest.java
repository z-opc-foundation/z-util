package com.zifang.util.math.special;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpecialFunctionsTest {

    @Test
    void gamma() {
        assertEquals(24.0, SpecialFunctions.gamma(5.0), 1.0e-10);
        assertEquals(Math.sqrt(Math.PI), SpecialFunctions.gamma(0.5), 1.0e-10);
        assertEquals(-2.0 * Math.sqrt(Math.PI), SpecialFunctions.gamma(-0.5), 1.0e-10);
        assertEquals(Math.log(24.0), SpecialFunctions.logGamma(5.0), 1.0e-10);
        assertEquals(0.0, SpecialFunctions.logGamma(1.0), 1.0e-12);
        assertTrue(Double.isNaN(SpecialFunctions.gamma(0.0)));
        assertTrue(Double.isNaN(SpecialFunctions.gamma(-2.0)));
    }

    @Test
    void regularizedGamma() {
        double a = 1.0;
        double x = 2.0;
        assertEquals(1.0 - Math.exp(-x), SpecialFunctions.regularizedGammaP(a, x), 1.0e-12);
        assertEquals(Math.exp(-x), SpecialFunctions.regularizedGammaQ(a, x), 1.0e-12);
        assertEquals(1.0 - 3.0 * Math.exp(-2.0), SpecialFunctions.regularizedGammaP(2.0, 2.0), 1.0e-12);
        for (double[] pair : new double[][]{{0.5, 0.25}, {2.5, 3.0}, {10.0, 9.0}, {3.0, 15.0}}) {
            double sum = SpecialFunctions.regularizedGammaP(pair[0], pair[1])
                    + SpecialFunctions.regularizedGammaQ(pair[0], pair[1]);
            assertEquals(1.0, sum, 1.0e-12);
        }
    }

    @Test
    void betaAndErf() {
        assertEquals(1.0 / 12.0, SpecialFunctions.beta(2.0, 3.0), 1.0e-12);
        assertEquals(0.5, SpecialFunctions.regularizedBeta(0.5, 1.0, 1.0), 1.0e-12);
        double ib = SpecialFunctions.regularizedBeta(0.3, 2.0, 3.0);
        double complement = SpecialFunctions.regularizedBeta(0.7, 3.0, 2.0);
        assertEquals(1.0, ib + complement, 1.0e-12);
        assertEquals(0.0, SpecialFunctions.erf(0.0), 0.0);
        assertEquals(0.8427007929497149, SpecialFunctions.erf(1.0), 1.0e-12);
        assertEquals(0.15729920705028513, SpecialFunctions.erfc(1.0), 1.0e-12);
        assertEquals(-0.8427007929497149, SpecialFunctions.erf(-1.0), 1.0e-12);
        assertEquals(1.0, SpecialFunctions.erf(3.0) + SpecialFunctions.erfc(3.0), 1.0e-12);
    }
}
