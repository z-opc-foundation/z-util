package com.zifang.util.math.linalg;

import com.zifang.util.math.array.Array;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for numpy Linalg (P0/P1 audit fixes).
 */
class LinalgRegressionTest {

    private static NdArray mat(double[][] m) {
        int rows = m.length;
        int cols = rows == 0 ? 0 : m[0].length;
        double[] flat = new double[rows * cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) flat[i * cols + j] = m[i][j];
        }
        return NdArray.array(flat, DType.FLOAT64).reshape(rows, cols);
    }

    private static NdArray vec(double... v) {
        return NdArray.array(v, DType.FLOAT64);
    }

    private static double get(NdArray a, int... idx) {
        int flat = 0;
        for (int i = 0; i < idx.length; i++) flat = flat * a.getShape().get(i) + idx[i];
        return ((Number) com.zifang.util.math.array.Array.get(a.getData(), flat)).doubleValue();
    }

    @Test
    void testDot1DAndMixedShapes() {
        NdArray a = vec(1, 2, 3);
        NdArray b = vec(4, 5, 6);
        NdArray r = Linalg.dot(a, b);
        assertEquals(1, r.size());
        assertEquals(32.0, get(r, 0), 1e-12);

        NdArray m = mat(new double[][]{{1, 2}, {3, 4}});
        NdArray v = vec(1, 1);
        NdArray mv = Linalg.dot(m, v);
        assertEquals(3.0, get(mv, 0), 1e-12);
        assertEquals(7.0, get(mv, 1), 1e-12);

        NdArray vm = Linalg.dot(v, m);
        assertEquals(4.0, get(vm, 0), 1e-12);
        assertEquals(6.0, get(vm, 1), 1e-12);
    }

    @Test
    void testNormVectorAndMatrixOrders() {
        assertEquals(5.0, Linalg.norm(vec(3, 4), 2), 1e-12);
        assertEquals(5.0, Linalg.norm(vec(3, 4)), 1e-12);
        assertEquals(6.0, Linalg.norm(vec(1, -2, 3), 1), 1e-12);

        NdArray diag = mat(new double[][]{{3, 0}, {0, 4}});
        assertEquals(5.0, Linalg.norm(diag), 1e-12);
        assertEquals(4.0, Linalg.norm(diag, 2), 1e-12);
        assertEquals(4.0, Linalg.norm(diag, 1), 1e-12);
        assertEquals(4.0, Linalg.norm(diag, Integer.MAX_VALUE), 1e-12);

        NdArray m = mat(new double[][]{{1, 2}, {3, 4}});
        assertEquals(6.0, Linalg.norm(m, 1), 1e-10);
        assertEquals(7.0, Linalg.norm(m, Integer.MAX_VALUE), 1e-10);
        assertEquals(Math.sqrt(30.0), Linalg.norm(m), 1e-10);
        // spectral norm = largest singular value of [[1,2],[3,4]]
        assertEquals(5.4649857042, Linalg.norm(m, 2), 1e-6);
    }

    @Test
    void testSvdOrthonormalUAndReconstruction() {
        double[][] data = {{1, 2}, {3, 4}, {5, 6}};
        NdArray a = mat(data);
        NdArray[] svd = Linalg.svd(a);
        NdArray u = svd[0];
        NdArray s = svd[1];
        NdArray vt = svd[2];
        assertEquals(3, u.getShape().get(0));
        assertEquals(2, u.getShape().get(1));

        // U has orthonormal columns
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                double dot = 0;
                for (int r = 0; r < 3; r++) dot += get(u, r, i) * get(u, r, j);
                assertEquals(i == j ? 1.0 : 0.0, dot, 1e-8);
            }
        }
        // Reconstruct U * S * Vt (reduced SVD: U is 3x2, S is 3x2 diagonal, Vt is 2x2)
        assertEquals(3, s.getShape().get(0));
        assertEquals(2, s.getShape().get(1));
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 2; j++) {
                double rec = 0;
                for (int k = 0; k < 2; k++) {
                    rec += get(u, i, k) * get(s, k, k) * get(vt, k, j);
                }
                assertEquals(data[i][j], rec, 1e-8);
            }
        }
    }

    @Test
    void testNonSymmetricEigenvaluesAreSolved() {
        NdArray upper = mat(new double[][]{{2, 1, 0}, {0, 3, 1}, {0, 0, 4}});
        NdArray w = Linalg.eig(upper)[0];
        boolean[] found = new boolean[3];
        double[] expected = {2, 3, 4};
        for (int i = 0; i < 3; i++) {
            double v = get(w, i);
            for (int j = 0; j < 3; j++) {
                if (Math.abs(v - expected[j]) < 1e-7) found[j] = true;
            }
        }
        assertTrue(found[0] && found[1] && found[2], "Non-symmetric eigenvalues incorrect");

        NdArray b = mat(new double[][]{{0, 1}, {-2, -3}});
        NdArray wb = Linalg.eig(b)[0];
        double e0 = get(wb, 0), e1 = get(wb, 1);
        assertTrue((Math.abs(e0 + 1) < 1e-7 && Math.abs(e1 + 2) < 1e-7)
                || (Math.abs(e0 + 2) < 1e-7 && Math.abs(e1 + 1) < 1e-7));
    }

    @Test
    void testSymmetricEigenAvoidsPowerIterationBreak() {
        // Eigenvector of largest eigenvalue is orthogonal to e1
        NdArray a = mat(new double[][]{{1.0, 0.0}, {0.0, 5.0}});
        NdArray[] eig = Linalg.eig(a);
        NdArray w = eig[0];
        NdArray v = eig[1];
        double[] expected = {1.0, 5.0};
        for (int i = 0; i < 2; i++) {
            double lambda = get(w, i);
            assertEquals(expected[i], lambda, 1e-8);
            // v rows are eigenvectors: A * v_row = lambda * v_row
            double av0 = get(a, 0, 0) * get(v, i, 0) + get(a, 0, 1) * get(v, i, 1);
            double av1 = get(a, 1, 0) * get(v, i, 0) + get(a, 1, 1) * get(v, i, 1);
            assertEquals(lambda * get(v, i, 0), av0, 1e-8);
            assertEquals(lambda * get(v, i, 1), av1, 1e-8);
        }
    }

    @Test
    void testQrRankDeficientAndLstsqTolerance() {
        NdArray a = mat(new double[][]{{1, 1}, {2, 2}, {3, 3}});
        NdArray[] qr = Linalg.qr(a);
        NdArray q = qr[0];
        NdArray r = qr[1];
        NdArray rec = Linalg.dot(q, r);
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 2; j++) {
                assertEquals(get(a, i, j), get(rec, i, j), 1e-8);
                assertTrue(Double.isFinite(get(rec, i, j)));
            }
        }

        NdArray b = vec(1, 2, 3);
        NdArray x = Linalg.lstsq(a, b);
        assertEquals(2, x.size());
        for (int i = 0; i < 2; i++) {
            assertTrue(Double.isFinite(get(x, i)), "lstsq must not divide by zero singular value");
        }
        // Residual A*x - b should be ~0 for consistent system
        NdArray ax = Linalg.dot(a, x);
        for (int i = 0; i < 3; i++) {
            assertEquals(get(b, i), get(ax, i), 1e-8);
        }
    }

    @Test
    void testSolve1DReturns1D() {
        NdArray a = mat(new double[][]{{2, 0}, {0, 4}});
        NdArray b = vec(2, 4);
        NdArray x = Linalg.solve(a, b);
        assertEquals(1, x.ndim());
        assertEquals(2, x.getShape().get(0));
        assertEquals(1.0, get(x, 0), 1e-12);
        assertEquals(1.0, get(x, 1), 1e-12);
    }

    @Test
    void testSymmetricEigenNonDiagonalRowsAreEigenvectors() {
        NdArray a = mat(new double[][]{{2, 1}, {1, 2}});
        NdArray[] eig = Linalg.eig(a);
        NdArray w = eig[0];
        NdArray v = eig[1];
        for (int i = 0; i < 2; i++) {
            double lambda = get(w, i);
            double av0 = get(a, 0, 0) * get(v, i, 0) + get(a, 0, 1) * get(v, i, 1);
            double av1 = get(a, 1, 0) * get(v, i, 0) + get(a, 1, 1) * get(v, i, 1);
            assertEquals(lambda * get(v, i, 0), av0, 1e-8);
            assertEquals(lambda * get(v, i, 1), av1, 1e-8);
            assertEquals(1.0, get(v, i, 0) * get(v, i, 0) + get(v, i, 1) * get(v, i, 1), 1e-8);
        }
    }
}
