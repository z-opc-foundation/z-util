package com.zifang.util.math.linalg;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecompositionTest {

    @Test
    void cholesky() {
        double[][] matrix = {{4, 2}, {2, 3}};
        Cholesky cholesky = new Cholesky(matrix);
        double[][] l = cholesky.getL();
        assertEquals(2.0, l[0][0], 0.0);
        assertEquals(1.0, l[1][0], 0.0);
        assertEquals(Math.sqrt(2.0), l[1][1], 1.0e-12);
        assertEquals(0.0, l[0][1], 0.0);
        assertEquals(8.0, cholesky.getDeterminant(), 1.0e-12);
        double[] x = cholesky.solve(new double[]{6.0, 7.0});
        assertEquals(0.5, x[0], 1.0e-12);
        assertEquals(2.0, x[1], 1.0e-12);
        assertThrows(IllegalArgumentException.class, () -> new Cholesky(new double[][]{{1, 2}, {2, 1}}));
        assertThrows(IllegalArgumentException.class, () -> new Cholesky(new double[][]{{1, 0}, {0, -1}}));
    }

    @Test
    void luDecomposition() {
        double[][] matrix = {{2, 1, 1}, {4, -6, 0}, {-2, 7, 2}};
        LuDecomposition lu = new LuDecomposition(matrix);
        assertFalse(lu.isSingular());
        assertEquals(-16.0, lu.getDeterminant(), 1.0e-10);
        double[] x = lu.solve(new double[]{7.0, -8.0, 18.0});
        assertEquals(1.0, x[0], 1.0e-10);
        assertEquals(2.0, x[1], 1.0e-10);
        assertEquals(3.0, x[2], 1.0e-10);

        double[][] l = lu.getL();
        double[][] u = lu.getU();
        assertEquals(1.0, l[0][0], 0.0);
        assertEquals(0.0, l[0][1], 0.0);
        assertEquals(0.0, u[1][0], 0.0);
        double[][] product = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                for (int k = 0; k < 3; k++) {
                    product[i][j] += l[i][k] * u[k][j];
                }
            }
        }
        double[] permutedB = {-8.0, 7.0, 18.0};
        for (int i = 0; i < 3; i++) {
            double actual = 0.0;
            for (int j = 0; j < 3; j++) {
                actual += product[i][j] * x[j];
            }
            assertEquals(permutedB[i], actual, 1.0e-8);
        }

        LuDecomposition swap = new LuDecomposition(new double[][]{{0, 1}, {1, 0}});
        assertEquals(-1.0, swap.getDeterminant(), 1.0e-12);
        double[] swapped = swap.solve(new double[]{3.0, 2.0});
        assertEquals(2.0, swapped[0], 1.0e-12);
        assertEquals(3.0, swapped[1], 1.0e-12);

        LuDecomposition singular = new LuDecomposition(new double[][]{{1, 2}, {2, 4}});
        assertTrue(singular.isSingular());
        assertEquals(0.0, singular.getDeterminant(), 0.0);
        assertThrows(IllegalStateException.class, () -> singular.solve(new double[]{1.0, 2.0}));
    }
}
