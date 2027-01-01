package com.zifang.util.pandas.matrix;

import com.zifang.util.pandas.num.Num;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for pandas matrix Linalg placeholders/norm recursion.
 */
class PandasLinalgRegressionTest {

    private static double[][] toMatrix(Num n) {
        return (double[][]) n.data();
    }

    @Test
    void testDetInvSolveAndRank() {
        Num a = new Num(new double[][]{{4, 7}, {2, 6}});
        assertEquals(10.0, Linalg.det(a), 1e-10);

        Num inv = Linalg.inv(a);
        double[][] invD = toMatrix(inv);
        double[][] expectedInv = {{0.6, -0.7}, {-0.2, 0.4}};
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                assertEquals(expectedInv[i][j], invD[i][j], 1e-8);
            }
        }

        Num b = new Num(new double[]{1, 0});
        Num x = Linalg.solve(a, b);
        double[] xD = (double[]) x.data();
        assertEquals(0.6, xD[0], 1e-8);
        assertEquals(-0.2, xD[1], 1e-8);

        Num singular = new Num(new double[][]{{1, 2}, {2, 4}});
        assertEquals(1, Linalg.matrix_rank(singular));
        // 3x3 determinant (old implementation returned 0 for n > 3 / special cased)
        Num d3 = new Num(new double[][]{{1, 2, 3}, {0, 1, 4}, {5, 6, 0}});
        assertEquals(1.0, Linalg.det(d3), 1e-8);
    }

    @Test
    void testSvdQrCholeskyReconstruction() {
        Num a = new Num(new double[][]{{1, 2}, {3, 4}, {5, 6}});
        Linalg.SVDResult svd = Linalg.svd(a);
        double[][] u = toMatrix(svd.U);
        double[][] vt = toMatrix(svd.Vh);
        double[] s = (double[]) svd.S.data();
        double[][] rec = new double[3][2];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 2; j++) {
                for (int k = 0; k < 2; k++) {
                    rec[i][j] += u[i][k] * s[k] * vt[k][j];
                }
            }
        }
        double[][] aD = toMatrix(a);
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 2; j++) {
                assertEquals(aD[i][j], rec[i][j], 1e-8);
            }
        }
        assertTrue(s[0] >= s[1] && s[1] > 0);

        Num tall = new Num(new double[][]{{1, 2}, {3, 4}, {5, 6}});
        Linalg.QRResult qr = Linalg.qr(tall);
        double[][] q = toMatrix(qr.Q);
        double[][] r = toMatrix(qr.R);
        double[][] qrRec = new double[3][2];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 2; j++) {
                for (int k = 0; k < 2; k++) qrRec[i][j] += q[i][k] * r[k][j];
            }
        }
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 2; j++) {
                assertEquals(aD[i][j], qrRec[i][j], 1e-8);
            }
        }

        Num pd = new Num(new double[][]{{4, 2}, {2, 3}});
        Num l = Linalg.cholesky(pd);
        double[][] ld = toMatrix(l);
        double[][] llt = new double[2][2];
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                llt[i][j] = ld[i][0] * ld[j][0] + ld[i][1] * ld[j][1];
            }
        }
        double[][] pdD = toMatrix(pd);
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                assertEquals(pdD[i][j], llt[i][j], 1e-8);
            }
        }
    }

    @Test
    void testPinvLstsqAndNormNoRecursion() {
        Num rankDef = new Num(new double[][]{{1, 1}, {2, 2}});
        Num pinv = Linalg.pinv(rankDef);
        double[][] pD = toMatrix(pinv);
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                assertTrue(Double.isFinite(pD[i][j]));
            }
        }
        Num b = new Num(new double[]{1, 2});
        Num x = Linalg.lstsq(rankDef, b);
        double[] xD = (double[]) x.data();
        assertTrue(Double.isFinite(xD[0]) && Double.isFinite(xD[1]));

        Num m = new Num(new double[][]{{3, 0}, {0, 4}});
        assertEquals(5.0, Linalg.norm(m), 1e-10);
        assertEquals(5.0, Linalg.norm(m, "fro"), 1e-10);
        assertEquals(4.0, Linalg.norm(m, 2), 1e-10);
        assertEquals(4.0, Linalg.norm(m, "inf"), 1e-10);
        assertEquals(4.0, Linalg.norm(m, Integer.MAX_VALUE), 1e-10);
        Num v = new Num(new double[]{-3, 4});
        assertEquals(4.0, Linalg.norm(v, "inf"), 1e-10);
        assertEquals(5.0, Linalg.norm(v), 1e-10);
    }
}
