package com.zifang.util.math.linalg;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

import java.util.Arrays;

/**
 * Linear algebra operations for 1D/2D arrays.
 * Provides numpy.linalg equivalent functionality.
 */
public class Linalg {

    private static double getDouble(NdArray a, int... indices) {
        Object val = a.get(indices);
        if (val instanceof Number) {
            return ((Number) val).doubleValue();
        }
        throw new IllegalArgumentException("Expected numeric value");
    }

    private static double[][] toMatrix(NdArray a) {
        if (a.ndim() != 2) {
            throw new IllegalArgumentException("Expected a 2D array, got ndim=" + a.ndim());
        }
        int rows = a.getShape().get(0);
        int cols = a.getShape().get(1);
        double[][] out = new double[rows][cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                out[i][j] = getDouble(a, i, j);
            }
        }
        return out;
    }

    private static double[] toVector(NdArray a) {
        if (a.ndim() != 1) {
            throw new IllegalArgumentException("Expected a 1D array, got ndim=" + a.ndim());
        }
        int n = a.getShape().get(0);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = getDouble(a, i);
        }
        return out;
    }

    private static NdArray fromDoubleArray(double[][] data) {
        int rows = data.length;
        int cols = rows == 0 ? 0 : data[0].length;
        double[] flat = new double[rows * cols];
        int idx = 0;
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                flat[idx++] = data[i][j];
            }
        }
        return NdArray.create(flat, DType.FLOAT64, new Shape(rows, cols));
    }

    private static NdArray fromDoubleArray1D(double[] data) {
        return NdArray.create(data, DType.FLOAT64, new Shape(data.length));
    }

    /**
     * Dot product of two 1D or 2D arrays (numpy.dot semantics for 1D/2D).
     */
    public static NdArray dot(NdArray a, NdArray b) {
        int ad = a.ndim();
        int bd = b.ndim();
        if (ad == 1 && bd == 1) {
            int n = a.getShape().get(0);
            if (n != b.getShape().get(0)) {
                throw new IllegalArgumentException("Vectors must have same length for dot product");
            }
            double sum = 0;
            for (int i = 0; i < n; i++) {
                sum += getDouble(a, i) * getDouble(b, i);
            }
            return fromDoubleArray1D(new double[]{sum});
        }
        if (ad == 1 && bd == 2) {
            int n = a.getShape().get(0);
            int bRows = b.getShape().get(0);
            int bCols = b.getShape().get(1);
            if (n != bRows) {
                throw new IllegalArgumentException("Incompatible dimensions for dot product: " + n + " != " + bRows);
            }
            double[] out = new double[bCols];
            for (int j = 0; j < bCols; j++) {
                double sum = 0;
                for (int k = 0; k < n; k++) {
                    sum += getDouble(a, k) * getDouble(b, k, j);
                }
                out[j] = sum;
            }
            return fromDoubleArray1D(out);
        }
        if (ad == 2 && bd == 1) {
            int aRows = a.getShape().get(0);
            int aCols = a.getShape().get(1);
            int n = b.getShape().get(0);
            if (aCols != n) {
                throw new IllegalArgumentException("Incompatible dimensions for dot product: " + aCols + " != " + n);
            }
            double[] out = new double[aRows];
            for (int i = 0; i < aRows; i++) {
                double sum = 0;
                for (int k = 0; k < aCols; k++) {
                    sum += getDouble(a, i, k) * getDouble(b, k);
                }
                out[i] = sum;
            }
            return fromDoubleArray1D(out);
        }
        if (ad == 2 && bd == 2) {
            int aRows = a.getShape().get(0);
            int aCols = a.getShape().get(1);
            int bRows = b.getShape().get(0);
            int bCols = b.getShape().get(1);
            if (aCols != bRows) {
                throw new IllegalArgumentException(
                        "Matrix dimensions incompatible for dot product: " + aCols + " != " + bRows);
            }
            double[][] result = new double[aRows][bCols];
            for (int i = 0; i < aRows; i++) {
                for (int j = 0; j < bCols; j++) {
                    double sum = 0;
                    for (int k = 0; k < aCols; k++) {
                        sum += getDouble(a, i, k) * getDouble(b, k, j);
                    }
                    result[i][j] = sum;
                }
            }
            return fromDoubleArray(result);
        }
        throw new IllegalArgumentException("dot supports only 1D and 2D arrays");
    }

    public static NdArray matmul(NdArray a, NdArray b) {
        return dot(a, b);
    }

    public static NdArray transpose(NdArray a) {
        return a.transpose();
    }

    /**
     * Matrix inverse for square matrices (Gauss-Jordan with partial pivoting).
     */
    public static NdArray inv(NdArray a) {
        double[][] m = toMatrix(a);
        int n = m.length;
        if (n == 0 || m[0].length != n) {
            throw new IllegalArgumentException("Matrix must be square for inversion");
        }
        double maxAbs = 0;
        for (double[] row : m) {
            for (double v : row) maxAbs = Math.max(maxAbs, Math.abs(v));
        }
        double tol = 1e-12 * Math.max(1.0, maxAbs);
        double[][] aug = new double[n][2 * n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(m[i], 0, aug[i], 0, n);
            aug[i][n + i] = 1.0;
        }
        for (int col = 0; col < n; col++) {
            int pivotRow = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(aug[row][col]) > Math.abs(aug[pivotRow][col])) pivotRow = row;
            }
            if (Math.abs(aug[pivotRow][col]) <= tol) {
                throw new ArithmeticException("Matrix is singular and cannot be inverted");
            }
            double[] tmp = aug[col];
            aug[col] = aug[pivotRow];
            aug[pivotRow] = tmp;
            double pivot = aug[col][col];
            for (int j = 0; j < 2 * n; j++) aug[col][j] /= pivot;
            for (int row = 0; row < n; row++) {
                if (row == col) continue;
                double factor = aug[row][col];
                if (factor == 0.0) continue;
                for (int j = 0; j < 2 * n; j++) aug[row][j] -= factor * aug[col][j];
            }
        }
        double[][] result = new double[n][n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(aug[i], n, result[i], 0, n);
        }
        return fromDoubleArray(result);
    }

    /**
     * Determinant of a square matrix (LU decomposition with partial pivoting).
     */
    public static double det(NdArray a) {
        double[][] m = toMatrix(a);
        return determinant(m.clone());
    }

    private static double determinant(double[][] a) {
        int n = a.length;
        if (n == 0) return 1.0;
        if (a[0].length != n) {
            throw new IllegalArgumentException("Matrix must be square for determinant");
        }
        double det = 1.0;
        for (int col = 0; col < n; col++) {
            int pivotRow = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(a[row][col]) > Math.abs(a[pivotRow][col])) pivotRow = row;
            }
            if (a[pivotRow][col] == 0.0) return 0.0;
            if (pivotRow != col) {
                double[] tmp = a[col];
                a[col] = a[pivotRow];
                a[pivotRow] = tmp;
                det = -det;
            }
            double pivot = a[col][col];
            det *= pivot;
            for (int row = col + 1; row < n; row++) {
                double factor = a[row][col] / pivot;
                if (factor == 0.0) continue;
                for (int j = col; j < n; j++) {
                    a[row][j] -= factor * a[col][j];
                }
            }
        }
        return det;
    }

    /**
     * Eigenvalues and eigenvectors of a square matrix.
     * Returns [eigenvalues (1D), eigenvectors (rows are eigenvectors)].
     */
    public static NdArray[] eig(NdArray a) {
        double[][] m = toMatrix(a);
        int n = m.length;
        if (n == 0 || m[0].length != n) {
            throw new IllegalArgumentException("Matrix must be square for eigenvalue decomposition");
        }
        double maxAbs = 0;
        double asym = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                maxAbs = Math.max(maxAbs, Math.abs(m[i][j]));
                asym = Math.max(asym, Math.abs(m[i][j] - m[j][i]));
            }
        }
        double[] values = new double[n];
        double[][] vectors = new double[n][n];
        if (asym <= 1e-10 * Math.max(1.0, maxAbs)) {
            double[][] sym = new double[n][n];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    sym[i][j] = 0.5 * (m[i][j] + m[j][i]);
                }
            }
            jacobiEigen(sym, values, vectors);
        } else {
            generalEigen(m, values, vectors);
        }
        return new NdArray[]{fromDoubleArray1D(values), fromDoubleArray(vectors)};
    }

    /** Jacobi eigenvalue algorithm for symmetric matrices; internally vectors[row][col] = component row of eigenvector col. */
    private static void jacobiEigen(double[][] a, double[] values, double[][] vectors) {
        int n = a.length;
        double maxAbs = 0;
        for (double[] row : a) for (double v : row) maxAbs = Math.max(maxAbs, Math.abs(v));
        double tol = 1e-13 * Math.max(1.0, maxAbs);
        for (int i = 0; i < n; i++) {
            vectors[i][i] = 1.0;
        }
        int maxIter = 100 * Math.max(1, n * n);
        for (int iter = 0; iter < maxIter; iter++) {
            int p = 0, q = 1;
            double maxOff = 0;
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    if (Math.abs(a[i][j]) > maxOff) {
                        maxOff = Math.abs(a[i][j]);
                        p = i;
                        q = j;
                    }
                }
            }
            if (n < 2 || maxOff <= tol) break;
            double theta = (a[q][q] - a[p][p]) / (2 * a[p][q]);
            double t = (theta >= 0 ? 1 : -1) / (Math.abs(theta) + Math.sqrt(1 + theta * theta));
            double c = 1 / Math.sqrt(1 + t * t);
            double s = t * c;
            double mpq = a[p][q], mpp = a[p][p], mqq = a[q][q];
            a[p][p] = c * c * mpp - 2 * c * s * mpq + s * s * mqq;
            a[q][q] = s * s * mpp + 2 * c * s * mpq + c * c * mqq;
            a[p][q] = 0;
            a[q][p] = 0;
            for (int k = 0; k < n; k++) {
                if (k != p && k != q) {
                    double mpk = a[p][k], mqk = a[q][k];
                    a[p][k] = c * mpk - s * mqk;
                    a[q][k] = s * mpk + c * mqk;
                    a[k][p] = a[p][k];
                    a[k][q] = a[q][k];
                }
            }
            for (int k = 0; k < n; k++) {
                double vpk = vectors[k][p], vqk = vectors[k][q];
                vectors[k][p] = c * vpk - s * vqk;
                vectors[k][q] = s * vpk + c * vqk;
            }
        }
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        Arrays.sort(idx, (x, y) -> Double.compare(a[x][x], a[y][y]));
        double[] sortedValues = new double[n];
        double[][] sortedVectors = new double[n][n];
        for (int j = 0; j < n; j++) {
            sortedValues[j] = a[idx[j]][idx[j]];
            for (int i = 0; i < n; i++) sortedVectors[j][i] = vectors[i][idx[j]];
        }
        System.arraycopy(sortedValues, 0, values, 0, n);
        for (int i = 0; i < n; i++) System.arraycopy(sortedVectors[i], 0, vectors[i], 0, n);
    }

    /** General real eigenvalue decomposition via shifted QR iteration and null-space eigenvectors. */
    private static void generalEigen(double[][] original, double[] values, double[][] vectors) {
        int n = original.length;
        if (n == 1) {
            values[0] = original[0][0];
            vectors[0][0] = 1.0;
            return;
        }
        double maxAbs = 0;
        for (double[] row : original) for (double v : row) maxAbs = Math.max(maxAbs, Math.abs(v));
        double tol = 1e-13 * Math.max(1.0, maxAbs);
        double[][] h = new double[n][n];
        for (int i = 0; i < n; i++) System.arraycopy(original[i], 0, h[i], 0, n);
        int m = n;
        int iter = 0;
        int maxIter = 2000 * n;
        int out = 0;
        while (m > 0) {
            if (m == 1) {
                values[out++] = h[0][0];
                m = 0;
                break;
            }
            double scale2 = Math.abs(h[m - 2][m - 2]) + Math.abs(h[m - 1][m - 1]);
            if (scale2 == 0) scale2 = 1.0;
            if (Math.abs(h[m - 1][m - 2]) <= tol * scale2) {
                values[out++] = h[m - 1][m - 1];
                m--;
                iter = 0;
                continue;
            }
            // Isolated 2x2 block at the bottom?
            boolean isolated2 = (m == 2) ||
                    Math.abs(h[m - 2][m - 3]) <= tol * (Math.abs(h[m - 3][m - 3]) + Math.abs(h[m - 2][m - 2]) + 1e-300);
            if (isolated2) {
                double a = h[m - 2][m - 2], b = h[m - 2][m - 1];
                double c = h[m - 1][m - 2], d = h[m - 1][m - 1];
                double tr = a + d;
                double disc = (a - d) * (a - d) + 4 * b * c;
                if (disc < -1e-10 * Math.max(1.0, Math.abs(tr) * Math.abs(tr))) {
                    throw new UnsupportedOperationException("Complex eigenvalues are not supported");
                }
                double s = Math.sqrt(Math.max(0.0, disc));
                values[out++] = (tr + s) / 2.0;
                values[out++] = (tr - s) / 2.0;
                m -= 2;
                iter = 0;
                continue;
            }
            if (++iter > maxIter) {
                throw new ArithmeticException("QR iteration did not converge");
            }
            // Wilkinson shift from bottom 2x2 block
            double a = h[m - 2][m - 2], b = h[m - 2][m - 1];
            double c = h[m - 1][m - 2], d = h[m - 1][m - 1];
            double tr = a + d;
            double disc = (a - d) * (a - d) + 4 * b * c;
            double shift;
            if (disc >= 0) {
                double s = Math.sqrt(disc);
                double l1 = (tr + s) / 2, l2 = (tr - s) / 2;
                shift = Math.abs(l1 - d) < Math.abs(l2 - d) ? l1 : l2;
            } else {
                shift = tr / 2.0;
            }
            // QR step on leading m x m block with shift, using Householder QR
            double[][] block = new double[m][m];
            for (int i = 0; i < m; i++) {
                System.arraycopy(h[i], 0, block[i], 0, m);
                block[i][i] -= shift;
            }
            double[][] q = householderQ(block);
            double[][] r = multiplySquare(transposeSquare(q), block);
            double[][] next = multiplySquare(r, q);
            for (int i = 0; i < m; i++) {
                for (int j = 0; j < m; j++) {
                    h[i][j] = next[i][j] + (i == j ? shift : 0.0);
                }
            }
        }
        // compute eigenvectors via null space of (A - lambda I)
        for (int k = 0; k < n; k++) {
            double lambda = values[k];
            double[][] shifted = new double[n][n];
            for (int i = 0; i < n; i++) {
                System.arraycopy(original[i], 0, shifted[i], 0, n);
                shifted[i][i] -= lambda;
            }
            double[] v = nullVector(shifted);
            double norm = Math.sqrt(dotVec(v, v));
            if (norm > 0) {
                for (int i = 0; i < n; i++) vectors[k][i] = v[i] / norm;
            } else {
                vectors[k][k] = 1.0;
            }
        }
    }

    private static double dotVec(double[] a, double[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) s += a[i] * b[i];
        return s;
    }

    private static double[][] transposeSquare(double[][] a) {
        int n = a.length;
        double[][] t = new double[n][n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) t[i][j] = a[j][i];
        return t;
    }

    private static double[][] multiplySquare(double[][] a, double[][] b) {
        int n = a.length;
        double[][] c = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < n; k++) {
                double aik = a[i][k];
                if (aik == 0.0) continue;
                for (int j = 0; j < n; j++) c[i][j] += aik * b[k][j];
            }
        }
        return c;
    }

    /** Computes the orthogonal factor Q of a square matrix via Householder reflectors. */
    private static double[][] householderQ(double[][] a) {
        int n = a.length;
        double[][] r = new double[n][n];
        for (int i = 0; i < n; i++) System.arraycopy(a[i], 0, r[i], 0, n);
        double[][] vs = new double[n][n];
        double[] betas = new double[n];
        for (int j = 0; j < n; j++) {
            double norm2 = 0;
            for (int i = j; i < n; i++) norm2 += r[i][j] * r[i][j];
            double norm = Math.sqrt(norm2);
            if (norm == 0.0) continue;
            double alpha = r[j][j] >= 0 ? -norm : norm;
            double[] v = new double[n];
            for (int i = j; i < n; i++) v[i] = r[i][j];
            v[j] -= alpha;
            double vv = dotVec(v, v);
            if (vv == 0.0) continue;
            double beta = 2.0 / vv;
            vs[j] = v;
            betas[j] = beta;
            for (int col = j; col < n; col++) {
                double dot = 0;
                for (int i = j; i < n; i++) dot += v[i] * r[i][col];
                double factor = beta * dot;
                for (int i = j; i < n; i++) r[i][col] -= factor * v[i];
            }
        }
        double[][] q = new double[n][n];
        for (int i = 0; i < n; i++) q[i][i] = 1.0;
        for (int j = n - 1; j >= 0; j--) {
            if (vs[j] == null) continue;
            double[] v = vs[j];
            double beta = betas[j];
            for (int col = 0; col < n; col++) {
                double dot = 0;
                for (int i = j; i < n; i++) dot += v[i] * q[i][col];
                double factor = beta * dot;
                for (int i = j; i < n; i++) q[i][col] -= factor * v[i];
            }
        }
        return q;
    }

    private static double[] nullVector(double[][] m) {
        int n = m.length;
        double scale = 0;
        for (double[] row : m) for (double v : row) scale = Math.max(scale, Math.abs(v));
        double tol = 1e-10 * Math.max(1.0, scale);
        double[][] a = new double[n][n];
        for (int i = 0; i < n; i++) System.arraycopy(m[i], 0, a[i], 0, n);
        int rank = 0;
        boolean[] isPivot = new boolean[n];
        int[] pivotCol = new int[n];
        for (int col = 0; col < n && rank < n; col++) {
            int sel = rank;
            for (int row = rank + 1; row < n; row++) {
                if (Math.abs(a[row][col]) > Math.abs(a[sel][col])) sel = row;
            }
            if (Math.abs(a[sel][col]) <= tol) continue;
            double[] tmp = a[rank]; a[rank] = a[sel]; a[sel] = tmp;
            double piv = a[rank][col];
            for (int j = col; j < n; j++) a[rank][j] /= piv;
            for (int row = 0; row < n; row++) {
                if (row == rank) continue;
                double f = a[row][col];
                if (f == 0.0) continue;
                for (int j = col; j < n; j++) a[row][j] -= f * a[rank][j];
            }
            pivotCol[rank] = col;
            isPivot[col] = true;
            rank++;
        }
        if (rank < n) {
            int free = -1;
            for (int j = 0; j < n; j++) if (!isPivot[j]) { free = j; break; }
            double[] x = new double[n];
            x[free] = 1.0;
            for (int row = 0; row < rank; row++) {
                int pc = pivotCol[row];
                x[pc] = -a[row][free];
            }
            return x;
        }
        // Fallback: smallest right singular vector of m
        SvdResult svd = svdMatrix(m);
        double[] x = new double[n];
        int last = n - 1;
        for (int i = 0; i < n; i++) x[i] = svd.v[i][last];
        return x;
    }

    /**
     * Solve linear system Ax = b. b may be 1D (vector) or 2D (multiple right-hand sides).
     */
    public static NdArray solve(NdArray a, NdArray b) {
        double[][] mat = toMatrix(a);
        int n = mat.length;
        if (n == 0 || mat[0].length != n) {
            throw new IllegalArgumentException("Matrix A must be square");
        }
        double maxAbs = 0;
        for (double[] row : mat) for (double v : row) maxAbs = Math.max(maxAbs, Math.abs(v));
        double tol = 1e-12 * Math.max(1.0, maxAbs);
        boolean bVector = b.ndim() == 1;
        int rowsB = b.getShape().get(0);
        if (rowsB != n || b.ndim() > 2) {
            throw new IllegalArgumentException("Vector b must have same length as matrix A");
        }
        int nrhs = bVector ? 1 : b.getShape().get(1);
        double[][] rhs = new double[n][nrhs];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < nrhs; j++) {
                rhs[i][j] = bVector ? getDouble(b, i) : getDouble(b, i, j);
            }
        }
        double[][] lu = new double[n][n];
        for (int i = 0; i < n; i++) System.arraycopy(mat[i], 0, lu[i], 0, n);
        int[] perm = new int[n];
        for (int i = 0; i < n; i++) perm[i] = i;
        for (int col = 0; col < n; col++) {
            int piv = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(lu[row][col]) > Math.abs(lu[piv][col])) piv = row;
            }
            if (Math.abs(lu[piv][col]) <= tol) {
                throw new ArithmeticException("Matrix is singular");
            }
            if (piv != col) {
                double[] tmp = lu[col]; lu[col] = lu[piv]; lu[piv] = tmp;
                int ti = perm[col]; perm[col] = perm[piv]; perm[piv] = ti;
            }
            for (int row = col + 1; row < n; row++) {
                lu[row][col] /= lu[col][col];
                double f = lu[row][col];
                for (int j = col + 1; j < n; j++) lu[row][j] -= f * lu[col][j];
            }
        }
        // forward substitution with permutation
        double[][] y = new double[n][nrhs];
        for (int i = 0; i < n; i++) {
            int pi = perm[i];
            for (int k = 0; k < nrhs; k++) {
                double sum = rhs[pi][k];
                for (int j = 0; j < i; j++) sum -= lu[i][j] * y[j][k];
                y[i][k] = sum;
            }
        }
        // back substitution
        double[][] x = new double[n][nrhs];
        for (int i = n - 1; i >= 0; i--) {
            for (int k = 0; k < nrhs; k++) {
                double sum = y[i][k];
                for (int j = i + 1; j < n; j++) sum -= lu[i][j] * x[j][k];
                x[i][k] = sum / lu[i][i];
            }
        }
        if (bVector) {
            double[] out = new double[n];
            for (int i = 0; i < n; i++) out[i] = x[i][0];
            return fromDoubleArray1D(out);
        }
        return fromDoubleArray(x);
    }

    /**
     * Matrix/vector norm. For 1D vectors supports classic vector norms.
     * For 2D matrices: ord=1 max column sum, ord=2 spectral norm, ord=Integer.MAX_VALUE max row sum.
     */
    public static double norm(NdArray a, int ord) {
        if (a.ndim() == 1) {
            double[] v = toVector(a);
            if (ord == 1) {
                double s = 0;
                for (double x : v) s += Math.abs(x);
                return s;
            }
            if (ord == 2) {
                double s = 0;
                for (double x : v) s += x * x;
                return Math.sqrt(s);
            }
            if (ord == Integer.MAX_VALUE || ord == Integer.MIN_VALUE) {
                double m = 0;
                for (double x : v) m = Math.max(m, Math.abs(x));
                return m;
            }
            if (ord == 0) {
                int c = 0;
                for (double x : v) if (x != 0) c++;
                return c;
            }
            double s = 0;
            for (double x : v) s += Math.pow(Math.abs(x), ord);
            return Math.pow(s, 1.0 / ord);
        }
        double[][] m = toMatrix(a);
        int rows = m.length;
        int cols = rows == 0 ? 0 : m[0].length;
        if (ord == Integer.MAX_VALUE) {
            double max = 0;
            for (int i = 0; i < rows; i++) {
                double s = 0;
                for (int j = 0; j < cols; j++) s += Math.abs(m[i][j]);
                max = Math.max(max, s);
            }
            return max;
        }
        if (ord == Integer.MIN_VALUE) {
            double min = Double.POSITIVE_INFINITY;
            for (int i = 0; i < rows; i++) {
                double s = 0;
                for (int j = 0; j < cols; j++) s += Math.abs(m[i][j]);
                min = Math.min(min, s);
            }
            return rows == 0 ? 0 : min;
        }
        if (ord == 1) {
            double max = 0;
            for (int j = 0; j < cols; j++) {
                double s = 0;
                for (int i = 0; i < rows; i++) s += Math.abs(m[i][j]);
                max = Math.max(max, s);
            }
            return max;
        }
        if (ord == -1) {
            double min = Double.POSITIVE_INFINITY;
            for (int j = 0; j < cols; j++) {
                double s = 0;
                for (int i = 0; i < rows; i++) s += Math.abs(m[i][j]);
                min = Math.min(min, s);
            }
            return cols == 0 ? 0 : min;
        }
        if (ord == 2 || ord == -2) {
            SvdResult svd = svdMatrix(m);
            if (svd.singular.length == 0) return 0.0;
            return ord == 2 ? svd.singular[0] : svd.singular[svd.singular.length - 1];
        }
        throw new IllegalArgumentException("Unsupported matrix norm order: " + ord);
    }

    /**
     * Default norm: L2 norm for vectors, Frobenius norm for matrices.
     */
    public static double norm(NdArray a) {
        if (a.ndim() == 1) {
            return norm(a, 2);
        }
        double[][] m = toMatrix(a);
        double sumSquares = 0;
        for (double[] row : m) {
            for (double v : row) sumSquares += v * v;
        }
        return Math.sqrt(sumSquares);
    }

    /**
     * Singular Value Decomposition.
     * Returns [U, S, Vt] where A = U * S * Vt, U is (m x n), S is (m x n), Vt is (n x n).
     */
    public static NdArray[] svd(NdArray a) {
        double[][] m = toMatrix(a);
        SvdResult res = svdMatrix(m);
        return new NdArray[]{
                fromDoubleArray(res.u),
                fromDoubleArray(res.s),
                fromDoubleArray(transposeRect(res.v))
        };
    }

    private static double[][] transposeRect(double[][] a) {
        int rows = a.length;
        int cols = rows == 0 ? 0 : a[0].length;
        double[][] t = new double[cols][rows];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) t[j][i] = a[i][j];
        }
        return t;
    }

    private static final class SvdResult {
        final double[][] u;   // m x n
        final double[][] s;   // m x n
        final double[][] v;   // n x n, columns are right singular vectors
        final double[] singular;

        SvdResult(double[][] u, double[][] s, double[][] v, double[] singular) {
            this.u = u;
            this.s = s;
            this.v = v;
            this.singular = singular;
        }
    }

    private static SvdResult svdMatrix(double[][] a) {
        int m = a.length;
        int n = m == 0 ? 0 : a[0].length;
        double[][] u = new double[m][n];
        double[][] sMat = new double[m][n];
        double[][] v = new double[n][n];
        double[] singular = new double[Math.min(m, n)];
        if (m == 0 || n == 0) {
            return new SvdResult(u, sMat, v, singular);
        }
        // A^T A (symmetric PSD)
        double[][] ata = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = i; j < n; j++) {
                double sum = 0;
                for (int k = 0; k < m; k++) sum += a[k][i] * a[k][j];
                ata[i][j] = sum;
                ata[j][i] = sum;
            }
        }
        double[] vals = new double[n];
        double[][] vecs = new double[n][n];
        jacobiEigen(ata, vals, vecs);
        double[] sv = new double[n];
        double maxS = 0;
        for (int i = 0; i < n; i++) {
            double val = vals[i];
            // guard small negative numerical noise
            sv[i] = val > 0 ? Math.sqrt(val) : 0.0;
            maxS = Math.max(maxS, sv[i]);
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, (x, y) -> Double.compare(sv[y], sv[x]));
        double[] sortedS = new double[n];
        for (int i = 0; i < n; i++) {
            sortedS[i] = sv[order[i]];
            for (int r = 0; r < n; r++) {
                v[r][i] = vecs[order[i]][r];
            }
        }
        int k = Math.min(m, n);
        double tol = 2.220446049250313E-16 * Math.max(m, n) * Math.max(maxS, 1e-300);
        // ensure U columns are orthonormal
        boolean[] validCol = new boolean[n];
        for (int j = 0; j < n; j++) {
            double sj = sortedS[j];
            if (j < k) singular[j] = sj;
            if (sj <= tol) continue;
            double[] col = new double[m];
            for (int i = 0; i < m; i++) {
                double sum = 0;
                for (int r = 0; r < n; r++) sum += a[i][r] * v[r][j];
                col[i] = sum / sj;
            }
            // orthogonalize against previously computed columns (twice for stability)
            for (int pass = 0; pass < 2; pass++) {
                for (int p = 0; p < j; p++) {
                    if (!validCol[p]) continue;
                    double dot = 0;
                    for (int i = 0; i < m; i++) dot += col[i] * u[i][p];
                    for (int i = 0; i < m; i++) col[i] -= dot * u[i][p];
                }
            }
            double norm = 0;
            for (int i = 0; i < m; i++) norm += col[i] * col[i];
            norm = Math.sqrt(norm);
            if (norm > 0.5) {
                for (int i = 0; i < m; i++) u[i][j] = col[i] / norm;
                validCol[j] = true;
            }
        }
        // complete missing columns with orthonormal standard basis vectors
        int basis = 0;
        for (int j = 0; j < n; j++) {
            if (validCol[j]) continue;
            while (basis < m) {
                double[] col = new double[m];
                col[basis] = 1.0;
                basis++;
                for (int pass = 0; pass < 2; pass++) {
                    for (int p = 0; p < j; p++) {
                        if (!validCol[p]) continue;
                        double dot = 0;
                        for (int i = 0; i < m; i++) dot += col[i] * u[i][p];
                        for (int i = 0; i < m; i++) col[i] -= dot * u[i][p];
                    }
                }
                double norm = 0;
                for (int i = 0; i < m; i++) norm += col[i] * col[i];
                norm = Math.sqrt(norm);
                if (norm > 1e-8) {
                    for (int i = 0; i < m; i++) u[i][j] = col[i] / norm;
                    validCol[j] = true;
                    break;
                }
            }
        }
        for (int i = 0; i < k; i++) sMat[i][i] = singular[i];
        return new SvdResult(u, sMat, v, singular);
    }

    /**
     * Reduced QR decomposition using Householder reflections.
     * A = Q * R with Q (m x k), R (k x n), k = min(m, n).
     */
    public static NdArray[] qr(NdArray a) {
        double[][] m = toMatrix(a);
        int rows = m.length;
        int cols = rows == 0 ? 0 : m[0].length;
        int k = Math.min(rows, cols);
        double[][] rFull = new double[rows][cols];
        for (int i = 0; i < rows; i++) System.arraycopy(m[i], 0, rFull[i], 0, cols);
        double[][] vs = new double[k][rows];
        double[] betas = new double[k];
        for (int j = 0; j < k; j++) {
            double norm2 = 0;
            for (int i = j; i < rows; i++) norm2 += rFull[i][j] * rFull[i][j];
            double norm = Math.sqrt(norm2);
            if (norm == 0.0) continue;
            double alpha = rFull[j][j] >= 0 ? -norm : norm;
            double[] v = new double[rows];
            for (int i = j; i < rows; i++) v[i] = rFull[i][j];
            v[j] -= alpha;
            double vv = dotVec(v, v);
            if (vv == 0.0) continue;
            double beta = 2.0 / vv;
            vs[j] = v;
            betas[j] = beta;
            for (int col = j; col < cols; col++) {
                double dot = 0;
                for (int i = j; i < rows; i++) dot += v[i] * rFull[i][col];
                double factor = beta * dot;
                for (int i = j; i < rows; i++) rFull[i][col] -= factor * v[i];
            }
            rFull[j][j] = alpha;
            for (int i = j + 1; i < rows; i++) rFull[i][j] = 0.0;
        }
        // Build full Q (rows x rows)
        double[][] qFull = new double[rows][rows];
        for (int i = 0; i < rows; i++) qFull[i][i] = 1.0;
        for (int j = k - 1; j >= 0; j--) {
            if (vs[j] == null) continue;
            double[] v = vs[j];
            double beta = betas[j];
            for (int col = 0; col < rows; col++) {
                double dot = 0;
                for (int i = j; i < rows; i++) dot += v[i] * qFull[i][col];
                double factor = beta * dot;
                for (int i = j; i < rows; i++) qFull[i][col] -= factor * v[i];
            }
        }
        double[][] q = new double[rows][k];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < k; j++) q[i][j] = qFull[i][j];
        }
        double[][] r = new double[k][cols];
        for (int i = 0; i < k; i++) {
            System.arraycopy(rFull[i], 0, r[i], 0, cols);
            // strictly upper triangular
            for (int j = 0; j < i && j < cols; j++) r[i][j] = 0.0;
        }
        return new NdArray[]{fromDoubleArray(q), fromDoubleArray(r)};
    }

    /**
     * Least squares solution using SVD (handles rank deficiency).
     * Returns x (1D) if b is 1D, or x (n x nrhs) if b is 2D.
     */
    public static NdArray lstsq(NdArray a, NdArray b) {
        double[][] mat = toMatrix(a);
        int m = mat.length;
        int n = m == 0 ? 0 : mat[0].length;
        boolean bVector = b.ndim() == 1;
        int rowsB = b.getShape().get(0);
        if (rowsB != m || b.ndim() > 2) {
            throw new IllegalArgumentException("b row count must match matrix A rows");
        }
        int nrhs = bVector ? 1 : b.getShape().get(1);
        double[][] rhs = new double[m][nrhs];
        for (int i = 0; i < m; i++) {
            for (int j = 0; j < nrhs; j++) {
                rhs[i][j] = bVector ? getDouble(b, i) : getDouble(b, i, j);
            }
        }
        SvdResult svd = svdMatrix(mat);
        double s0 = svd.singular.length > 0 ? svd.singular[0] : 0.0;
        double tol = 2.220446049250313E-16 * Math.max(m, n) * s0;
        double[][] x = new double[n][nrhs];
        int k = Math.min(m, n);
        for (int col = 0; col < nrhs; col++) {
            double[] y = new double[n];
            for (int j = 0; j < k; j++) {
                if (svd.singular[j] <= tol || svd.singular[j] == 0.0) continue;
                double dot = 0;
                for (int i = 0; i < m; i++) dot += svd.u[i][j] * rhs[i][col];
                y[j] = dot / svd.singular[j];
            }
            for (int i = 0; i < n; i++) {
                double sum = 0;
                for (int j = 0; j < n; j++) sum += svd.v[i][j] * y[j];
                x[i][col] = sum;
            }
        }
        if (bVector) {
            double[] out = new double[n];
            for (int i = 0; i < n; i++) out[i] = x[i][0];
            return fromDoubleArray1D(out);
        }
        return fromDoubleArray(x);
    }
}
