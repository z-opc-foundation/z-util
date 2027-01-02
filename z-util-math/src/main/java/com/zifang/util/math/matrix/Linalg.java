package com.zifang.util.math.matrix;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;
import com.zifang.util.math.num.Num;

import java.lang.reflect.Array;

/**
 * 线性代数工具（对标 numpy.linalg），基于 Num 实现。
 */
public class Linalg {

    // ==================== 转换辅助 ====================

    private static double[] toVector(Num x) {
        if (x.nDim() != 1) {
            throw new IllegalArgumentException("Expected 1D array");
        }
        Object data = x.data();
        int n = Array.getLength(data);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = ((Number) Array.get(data, i)).doubleValue();
        }
        return out;
    }

    private static double[][] toMatrix(Num x) {
        if (x.nDim() != 2) {
            throw new IllegalArgumentException("Expected 2D array");
        }
        Object data = x.data();
        int rows = Array.getLength(data);
        int cols = rows == 0 ? 0 : Array.getLength(Array.get(data, 0));
        double[][] out = new double[rows][cols];
        for (int i = 0; i < rows; i++) {
            Object row = Array.get(data, i);
            for (int j = 0; j < cols; j++) {
                out[i][j] = ((Number) Array.get(row, j)).doubleValue();
            }
        }
        return out;
    }

    private static double[][] toMatrixAllowVector(Num x) {
        if (x.nDim() == 1) {
            double[] v = toVector(x);
            double[][] out = new double[v.length][1];
            for (int i = 0; i < v.length; i++) out[i][0] = v[i];
            return out;
        }
        return toMatrix(x);
    }

    private static Num fromMatrix(double[][] m) {
        return new Num(m);
    }

    private static Num fromVector(double[] v) {
        return new Num(v);
    }

    private static NdArray toNdMatrix(double[][] m) {
        int rows = m.length;
        int cols = rows == 0 ? 0 : m[0].length;
        double[] flat = new double[rows * cols];
        int idx = 0;
        for (double[] row : m) for (double v : row) flat[idx++] = v;
        return NdArray.create(flat, DType.FLOAT64, new Shape(rows, cols));
    }

    private static double[][] fromNdMatrix(NdArray a) {
        int rows = a.getShape().get(0);
        int cols = a.getShape().get(1);
        double[][] out = new double[rows][cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                out[i][j] = ((Number) a.get(i, j)).doubleValue();
            }
        }
        return out;
    }

    private static double[][] transpose(double[][] a) {
        int rows = a.length;
        int cols = rows == 0 ? 0 : a[0].length;
        double[][] t = new double[cols][rows];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) t[j][i] = a[i][j];
        }
        return t;
    }

    private static double[][] multiply(double[][] a, double[][] b) {
        int m = a.length;
        int k = m == 0 ? 0 : a[0].length;
        int n = b.length == 0 ? 0 : b[0].length;
        if (k != b.length) {
            throw new IllegalArgumentException("Incompatible matrix dimensions: " + k + " != " + b.length);
        }
        double[][] c = new double[m][n];
        for (int i = 0; i < m; i++) {
            for (int p = 0; p < k; p++) {
                double aip = a[i][p];
                if (aip == 0.0) continue;
                for (int j = 0; j < n; j++) {
                    c[i][j] += aip * b[p][j];
                }
            }
        }
        return c;
    }

    private static boolean isSquare(double[][] a) {
        return a.length == 0 || a[0].length == a.length;
    }

    private static void requireSquare(double[][] a, String op) {
        if (!isSquare(a)) {
            throw new IllegalArgumentException(op + " requires a square matrix");
        }
    }

    // ==================== 矩阵乘法 ====================

    public static Num dot(Num a, Num b) {
        if (a.nDim() == 1 && b.nDim() == 1) {
            double[] av = toVector(a);
            double[] bv = toVector(b);
            if (av.length != bv.length) {
                throw new UnsupportedOperationException("Vectors must have same length for dot product");
            }
            double sum = 0;
            for (int i = 0; i < av.length; i++) sum += av[i] * bv[i];
            return new Num(new double[]{sum});
        }
        if (a.nDim() == 1 && b.nDim() == 2) {
            double[] av = toVector(a);
            double[][] bm = toMatrix(b);
            if (bm.length != av.length) {
                throw new UnsupportedOperationException("Incompatible dimensions for dot product");
            }
            int cols = bm[0].length;
            double[] out = new double[cols];
            for (int j = 0; j < cols; j++) {
                double sum = 0;
                for (int i = 0; i < av.length; i++) sum += av[i] * bm[i][j];
                out[j] = sum;
            }
            return fromVector(out);
        }
        if (a.nDim() == 2 && b.nDim() == 1) {
            double[][] am = toMatrix(a);
            double[] bv = toVector(b);
            if (am.length == 0 || am[0].length != bv.length) {
                throw new UnsupportedOperationException("Incompatible dimensions for dot product");
            }
            double[] out = new double[am.length];
            for (int i = 0; i < am.length; i++) {
                double sum = 0;
                for (int j = 0; j < bv.length; j++) sum += am[i][j] * bv[j];
                out[i] = sum;
            }
            return fromVector(out);
        }
        if (a.nDim() == 2 && b.nDim() == 2) {
            return fromMatrix(multiply(toMatrix(a), toMatrix(b)));
        }
        throw new UnsupportedOperationException("Dot product supports only 1D and 2D arrays");
    }

    public static Num matmul(Num a, Num b) {
        return dot(a, b);
    }

    public static double inner(Num a, Num b) {
        if (a.nDim() != 1 || b.nDim() != 1) {
            throw new IllegalArgumentException("Inner product requires 1D arrays");
        }
        double[] av = toVector(a);
        double[] bv = toVector(b);
        if (av.length != bv.length) {
            throw new IllegalArgumentException("Vectors must have same length for inner product");
        }
        double sum = 0;
        for (int i = 0; i < av.length; i++) sum += av[i] * bv[i];
        return sum;
    }

    public static Num outer(Num a, Num b) {
        if (a.nDim() != 1 || b.nDim() != 1) {
            throw new IllegalArgumentException("Outer product requires 1D arrays");
        }
        double[] av = toVector(a);
        double[] bv = toVector(b);
        double[][] result = new double[av.length][bv.length];
        for (int i = 0; i < av.length; i++) {
            for (int j = 0; j < bv.length; j++) result[i][j] = av[i] * bv[j];
        }
        return new Num(result);
    }

    public static Num tensordot(Num a, Num b, int[] axes) {
        if (axes == null || axes.length != 2) {
            throw new IllegalArgumentException("axes must contain two axis indices");
        }
        int ax = axes[0];
        int bx = axes[1];
        if (a.nDim() == 2 && b.nDim() == 2) {
            double[][] am = toMatrix(a);
            double[][] bm = toMatrix(b);
            int ar = am.length, ac = am[0].length;
            int br = bm.length, bc = bm[0].length;
            if (ax < 0) ax += 2;
            if (bx < 0) bx += 2;
            if (ax == 1 && bx == 0) return fromMatrix(multiply(am, bm));
            if (ax == 0 && bx == 1) {
                double[][] out = new double[ac][br];
                for (int i = 0; i < ac; i++) {
                    for (int j = 0; j < br; j++) {
                        double s = 0;
                        for (int k = 0; k < ar; k++) s += am[k][i] * bm[j][k];
                        out[i][j] = s;
                    }
                }
                return fromMatrix(out);
            }
            if (ax == 0 && bx == 0) {
                if (ar != br) throw new IllegalArgumentException("Contracted dimensions mismatch");
                double[][] out = new double[ac][bc];
                for (int i = 0; i < ac; i++) {
                    for (int j = 0; j < bc; j++) {
                        double s = 0;
                        for (int k = 0; k < ar; k++) s += am[k][i] * bm[k][j];
                        out[i][j] = s;
                    }
                }
                return fromMatrix(out);
            }
            if (ax == 1 && bx == 1) {
                if (ac != bc) throw new IllegalArgumentException("Contracted dimensions mismatch");
                double[][] out = new double[ar][br];
                for (int i = 0; i < ar; i++) {
                    for (int j = 0; j < br; j++) {
                        double s = 0;
                        for (int k = 0; k < ac; k++) s += am[i][k] * bm[j][k];
                        out[i][j] = s;
                    }
                }
                return fromMatrix(out);
            }
            throw new IllegalArgumentException("Unsupported axes for tensordot");
        }
        if (a.nDim() == 1 && b.nDim() == 1 && ax == 0 && bx == 0) {
            return new Num(new double[]{inner(a, b)});
        }
        if (a.nDim() == 2 && b.nDim() == 1 && ax == 1 && bx == 0) {
            return dot(a, b);
        }
        if (a.nDim() == 1 && b.nDim() == 2 && ax == 0 && bx == 0) {
            return dot(a, b);
        }
        throw new UnsupportedOperationException("tensordot for these dimensions/axes not implemented");
    }

    public static Num kron(Num a, Num b) {
        if (a.nDim() == 2 && b.nDim() == 2) {
            double[][] am = toMatrix(a);
            double[][] bm = toMatrix(b);
            int m = am.length * bm.length;
            int n = am[0].length * bm[0].length;
            double[][] result = new double[m][n];
            for (int i = 0; i < am.length; i++) {
                for (int j = 0; j < am[0].length; j++) {
                    for (int k = 0; k < bm.length; k++) {
                        for (int l = 0; l < bm[0].length; l++) {
                            result[i * bm.length + k][j * bm[0].length + l] = am[i][j] * bm[k][l];
                        }
                    }
                }
            }
            return new Num(result);
        }
        if (a.nDim() == 1 && b.nDim() == 1) {
            double[] av = toVector(a);
            double[] bv = toVector(b);
            double[] result = new double[av.length * bv.length];
            for (int i = 0; i < av.length; i++) {
                for (int j = 0; j < bv.length; j++) result[i * bv.length + j] = av[i] * bv[j];
            }
            return new Num(result);
        }
        throw new UnsupportedOperationException("Kronecker product for these dimensions not implemented");
    }

    // ==================== 分解 ====================

    public static SVDResult svd(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("SVD requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        int m = matrix.length;
        int n = m == 0 ? 0 : matrix[0].length;
        NdArray[] res = com.zifang.util.math.linalg.Linalg.svd(toNdMatrix(matrix));
        double[][] uReduced = fromNdMatrix(res[0]); // m x n
        double[][] sMat = fromNdMatrix(res[1]);
        double[][] vt = fromNdMatrix(res[2]); // n x n
        int k = Math.min(m, n);
        double[] singular = new double[k];
        for (int i = 0; i < k; i++) singular[i] = sMat[i][i];
        // Complete U to m x m orthonormal columns
        double[][] uFull = new double[m][m];
        int copyCols = Math.min(m, n);
        for (int i = 0; i < m; i++) {
            System.arraycopy(uReduced[i], 0, uFull[i], 0, copyCols);
        }
        if (m > n) {
            int basis = 0;
            for (int j = n; j < m; j++) {
                while (basis < m) {
                    double[] col = new double[m];
                    col[basis] = 1.0;
                    basis++;
                    for (int pass = 0; pass < 2; pass++) {
                        for (int p = 0; p < j; p++) {
                            double dot = 0;
                            for (int i = 0; i < m; i++) dot += col[i] * uFull[i][p];
                            for (int i = 0; i < m; i++) col[i] -= dot * uFull[i][p];
                        }
                    }
                    double norm = 0;
                    for (int i = 0; i < m; i++) norm += col[i] * col[i];
                    norm = Math.sqrt(norm);
                    if (norm > 1e-8) {
                        for (int i = 0; i < m; i++) uFull[i][j] = col[i] / norm;
                        break;
                    }
                }
            }
        }
        return new SVDResult(new Num(uFull), new Num(singular), new Num(vt));
    }

    public static QRResult qr(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("QR requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        NdArray[] res = com.zifang.util.math.linalg.Linalg.qr(toNdMatrix(matrix));
        return new QRResult(new Num(fromNdMatrix(res[0])), new Num(fromNdMatrix(res[1])));
    }

    public static Num cholesky(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("Cholesky requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        requireSquare(matrix, "Cholesky");
        int n = matrix.length;
        double maxAbs = 0;
        for (double[] row : matrix) for (double v : row) maxAbs = Math.max(maxAbs, Math.abs(v));
        double tol = 1e-10 * Math.max(1.0, maxAbs);
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (Math.abs(matrix[i][j] - matrix[j][i]) > tol) {
                    throw new IllegalArgumentException("Cholesky requires a symmetric matrix");
                }
            }
        }
        double[][] l = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j <= i; j++) {
                double sum = matrix[i][j];
                for (int k = 0; k < j; k++) sum -= l[i][k] * l[j][k];
                if (i == j) {
                    if (sum <= 0.0) {
                        throw new IllegalArgumentException("Matrix is not positive definite");
                    }
                    l[i][j] = Math.sqrt(sum);
                } else {
                    l[i][j] = sum / l[j][j];
                }
            }
        }
        return new Num(l);
    }

    public static double det(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("Determinant requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        requireSquare(matrix, "Determinant");
        return com.zifang.util.math.linalg.Linalg.det(toNdMatrix(matrix));
    }

    public static int matrix_rank(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("Matrix rank requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        int m = matrix.length;
        int n = m == 0 ? 0 : matrix[0].length;
        int k = Math.min(m, n);
        if (k == 0) return 0;
        NdArray[] res = com.zifang.util.math.linalg.Linalg.svd(toNdMatrix(matrix));
        double[][] sMat = fromNdMatrix(res[1]);
        double s0 = Math.abs(sMat[0][0]);
        double tol = Math.max(m, n) * 2.220446049250313E-16 * s0;
        int rank = 0;
        for (int i = 0; i < k; i++) {
            if (Math.abs(sMat[i][i]) > tol) rank++;
        }
        return rank;
    }

    // ==================== 矩阵属性 ====================

    public static double trace(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("Trace requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        double sum = 0;
        int n = Math.min(matrix.length, matrix.length == 0 ? 0 : matrix[0].length);
        for (int i = 0; i < n; i++) sum += matrix[i][i];
        return sum;
    }

    public static Num inv(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("Inverse requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        requireSquare(matrix, "Inverse");
        if (matrix.length == 0) return new Num(new double[0][0]);
        return new Num(fromNdMatrix(com.zifang.util.math.linalg.Linalg.inv(toNdMatrix(matrix))));
    }

    public static Num pinv(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("Pseudo-inverse requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        int m = matrix.length;
        int n = m == 0 ? 0 : matrix[0].length;
        NdArray[] res = com.zifang.util.math.linalg.Linalg.svd(toNdMatrix(matrix));
        double[][] u = fromNdMatrix(res[0]); // m x n
        double[][] sMat = fromNdMatrix(res[1]);
        double[][] vt = fromNdMatrix(res[2]); // n x n
        int k = Math.min(m, n);
        double s0 = k > 0 ? Math.abs(sMat[0][0]) : 0.0;
        double tol = Math.max(m, n) * 2.220446049250313E-16 * s0;
        double[][] pinv = new double[n][m];
        for (int j = 0; j < k; j++) {
            double s = sMat[j][j];
            if (s <= tol || s == 0.0) continue;
            double invS = 1.0 / s;
            for (int i = 0; i < n; i++) {
                double v = vt[j][i]; // V[i][j]
                if (v == 0.0) continue;
                for (int r = 0; r < m; r++) {
                    pinv[i][r] += v * u[r][j] * invS;
                }
            }
        }
        return new Num(pinv);
    }

    // ==================== 矩阵求逆和解方程 ====================

    public static Num solve(Num a, Num b) {
        if (a.nDim() != 2) throw new IllegalArgumentException("A must be 2D");
        double[][] mat = toMatrix(a);
        requireSquare(mat, "solve");
        if (b.nDim() != 1 && b.nDim() != 2) {
            throw new IllegalArgumentException("b must be 1D or 2D");
        }
        int n = mat.length;
        NdArray aNd = toNdMatrix(mat);
        NdArray bNd;
        if (b.nDim() == 1) {
            double[] bv = toVector(b);
            if (bv.length != n) throw new IllegalArgumentException("Incompatible dimensions for solve");
            bNd = NdArray.create(bv, DType.FLOAT64, new Shape(bv.length));
            NdArray x = com.zifang.util.math.linalg.Linalg.solve(aNd, bNd);
            double[] out = new double[n];
            for (int i = 0; i < n; i++) out[i] = ((Number) x.get(i)).doubleValue();
            return new Num(out);
        }
        double[][] bm = toMatrix(b);
        if (bm.length != n) throw new IllegalArgumentException("Incompatible dimensions for solve");
        bNd = toNdMatrix(bm);
        NdArray x = com.zifang.util.math.linalg.Linalg.solve(aNd, bNd);
        return new Num(fromNdMatrix(x));
    }

    public static Num lstsq(Num a, Num b) {
        if (a.nDim() != 2) throw new IllegalArgumentException("A must be 2D");
        double[][] mat = toMatrix(a);
        int m = mat.length;
        int n = m == 0 ? 0 : mat[0].length;
        if (b.nDim() != 1 && b.nDim() != 2) {
            throw new IllegalArgumentException("b must be 1D or 2D");
        }
        NdArray aNd = toNdMatrix(mat);
        if (b.nDim() == 1) {
            double[] bv = toVector(b);
            if (bv.length != m) throw new IllegalArgumentException("Incompatible dimensions for lstsq");
            NdArray bNd = NdArray.create(bv, DType.FLOAT64, new Shape(bv.length));
            NdArray x = com.zifang.util.math.linalg.Linalg.lstsq(aNd, bNd);
            double[] out = new double[n];
            for (int i = 0; i < n; i++) out[i] = ((Number) x.get(i)).doubleValue();
            return new Num(out);
        }
        double[][] bm = toMatrix(b);
        if (bm.length != m) throw new IllegalArgumentException("Incompatible dimensions for lstsq");
        NdArray bNd = toNdMatrix(bm);
        NdArray x = com.zifang.util.math.linalg.Linalg.lstsq(aNd, bNd);
        return new Num(fromNdMatrix(x));
    }

    // ==================== 范数 ====================

    public static double norm(Num x) {
        if (x.nDim() == 1) return norm(x, 2);
        if (x.nDim() == 2) {
            double[][] m = toMatrix(x);
            double sum = 0;
            for (double[] row : m) for (double v : row) sum += v * v;
            return Math.sqrt(sum);
        }
        throw new IllegalArgumentException("norm requires 1D or 2D array");
    }

    public static double norm(Num x, int ord) {
        if (x.nDim() == 1) {
            double[] v = toVector(x);
            if (ord == 1) {
                double sum = 0;
                for (double val : v) sum += Math.abs(val);
                return sum;
            }
            if (ord == 2) {
                double sum = 0;
                for (double val : v) sum += val * val;
                return Math.sqrt(sum);
            }
            if (ord == Integer.MAX_VALUE || ord == Integer.MIN_VALUE) {
                double max = 0;
                for (double val : v) max = Math.max(max, Math.abs(val));
                return max;
            }
            if (ord == 0) {
                int c = 0;
                for (double val : v) if (val != 0.0) c++;
                return c;
            }
            double sum = 0;
            for (double val : v) sum += Math.pow(Math.abs(val), ord);
            return Math.pow(sum, 1.0 / ord);
        }
        if (x.nDim() == 2) {
            double[][] m = toMatrix(x);
            int rows = m.length;
            int cols = rows == 0 ? 0 : m[0].length;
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
                return cols == 0 ? 0.0 : min;
            }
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
                return rows == 0 ? 0.0 : min;
            }
            if (ord == 2 || ord == -2) {
                return com.zifang.util.math.linalg.Linalg.norm(toNdMatrix(m), ord);
            }
            throw new IllegalArgumentException("Unsupported matrix norm order: " + ord);
        }
        throw new IllegalArgumentException("norm requires 1D or 2D array");
    }

    public static double norm(Num x, String ord) {
        if (ord == null) throw new IllegalArgumentException("ord must not be null");
        if ("fro".equals(ord)) {
            if (x.nDim() == 1) return norm(x, 2);
            if (x.nDim() == 2) {
                double[][] m = toMatrix(x);
                double sum = 0;
                for (double[] row : m) for (double v : row) sum += v * v;
                return Math.sqrt(sum);
            }
            throw new IllegalArgumentException("norm requires 1D or 2D array");
        }
        if ("nuc".equals(ord)) {
            if (x.nDim() == 2) {
                SVDResult res = svd(x);
                double[] s = toVector(res.S);
                double sum = 0;
                for (double v : s) sum += Math.abs(v);
                return sum;
            }
            if (x.nDim() == 1) return norm(x, 1);
            throw new IllegalArgumentException("norm requires 1D or 2D array");
        }
        if ("inf".equals(ord)) return norm(x, Integer.MAX_VALUE);
        if ("-inf".equals(ord)) return norm(x, Integer.MIN_VALUE);
        try {
            return norm(x, Integer.parseInt(ord));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Unsupported norm order: " + ord);
        }
    }

    // ==================== 特征值 ====================

    public static EigenResult eig(Num a) {
        if (a.nDim() != 2) {
            throw new IllegalArgumentException("Eigen decomposition requires 2D array");
        }
        double[][] matrix = toMatrix(a);
        requireSquare(matrix, "Eigen decomposition");
        int n = matrix.length;
        NdArray[] res = com.zifang.util.math.linalg.Linalg.eig(toNdMatrix(matrix));
        double[] eigenvalues = new double[n];
        for (int i = 0; i < n; i++) {
            eigenvalues[i] = ((Number) res[0].get(i)).doubleValue();
        }
        double[][] vectorsRows = fromNdMatrix(res[1]); // rows are eigenvectors
        double[][] vectorsCols = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                vectorsCols[i][j] = vectorsRows[j][i];
            }
        }
        return new EigenResult(new Num(eigenvalues), new Num(vectorsCols));
    }

    public static Num eigvals(Num a) {
        return eig(a).w;
    }

    public static class SVDResult {
        public final Num U;
        public final Num S;
        public final Num Vh;

        public SVDResult(Num u, Num s, Num vh) {
            this.U = u;
            this.S = s;
            this.Vh = vh;
        }
    }

    public static class QRResult {
        public final Num Q;
        public final Num R;

        public QRResult(Num q, Num r) {
            this.Q = q;
            this.R = r;
        }
    }

    public static class EigenResult {
        public final Num w;
        public final Num v;

        public EigenResult(Num w, Num v) {
            this.w = w;
            this.v = v;
        }
    }
}
