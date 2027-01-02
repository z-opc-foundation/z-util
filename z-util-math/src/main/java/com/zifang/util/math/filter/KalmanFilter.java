package com.zifang.util.math.filter;

/**
 * 线性卡尔曼滤波器：x(k) = F x(k-1) + B u(k) + w, z(k) = H x(k) + v。
 */
public class KalmanFilter {

    private final double[][] transition;
    private final double[][] control;
    private final double[][] measurement;
    private final double[][] processNoise;
    private final double[][] measurementNoise;
    private double[] state;
    private double[][] covariance;

    public KalmanFilter(double[][] transition, double[][] measurement,
                        double[][] processNoise, double[][] measurementNoise,
                        double[] initialState, double[][] initialCovariance) {
        this(transition, null, measurement, processNoise, measurementNoise, initialState, initialCovariance);
    }

    public KalmanFilter(double[][] transition, double[][] control, double[][] measurement,
                        double[][] processNoise, double[][] measurementNoise,
                        double[] initialState, double[][] initialCovariance) {
        if (transition == null || transition.length == 0 || transition.length != transition[0].length) {
            throw new IllegalArgumentException("transition matrix must be square");
        }
        int n = transition.length;
        if (measurement == null || measurement.length == 0) {
            throw new IllegalArgumentException("measurement matrix must not be empty");
        }
        int m = measurement.length;
        if (measurement[0].length != n) {
            throw new IllegalArgumentException("measurement matrix must have state dimension columns");
        }
        if (control != null && (control.length != n || control[0].length == 0)) {
            throw new IllegalArgumentException("control matrix must have state dimension rows");
        }
        this.transition = deepCopy(transition);
        this.control = control == null ? null : deepCopy(control);
        this.measurement = deepCopy(measurement);
        this.processNoise = requireSquare(processNoise, n, "process noise");
        this.measurementNoise = requireSquare(measurementNoise, m, "measurement noise");
        if (initialState == null || initialState.length != n) {
            throw new IllegalArgumentException("initial state length mismatch");
        }
        this.state = initialState.clone();
        this.covariance = requireSquare(initialCovariance, n, "initial covariance");
    }

    public void predict() {
        predict(null);
    }

    public void predict(double[] controlInput) {
        int n = state.length;
        double[] nextState = new double[n];
        if (control != null && controlInput != null) {
            if (controlInput.length != control[0].length) {
                throw new IllegalArgumentException("control input length mismatch");
            }
            for (int i = 0; i < n; i++) {
                double sum = 0.0;
                for (int j = 0; j < transition[i].length; j++) {
                    sum += transition[i][j] * state[j];
                }
                for (int j = 0; j < control[i].length; j++) {
                    sum += control[i][j] * controlInput[j];
                }
                nextState[i] = sum;
            }
        } else {
            for (int i = 0; i < n; i++) {
                double sum = 0.0;
                for (int j = 0; j < transition[i].length; j++) {
                    sum += transition[i][j] * state[j];
                }
                nextState[i] = sum;
            }
        }
        state = nextState;
        covariance = add(multiply(multiply(transition, covariance), transpose(transition)), processNoise);
    }

    public void update(double[] innovation) {
        int m = measurement.length;
        if (innovation == null || innovation.length != m) {
            throw new IllegalArgumentException("measurement length mismatch");
        }
        double[][] h = measurement;
        double[][] predicted = multiply(h, column(state));
        double[] residual = new double[m];
        for (int i = 0; i < m; i++) {
            residual[i] = innovation[i] - predicted[i][0];
        }
        double[][] ht = transpose(h);
        double[][] s = add(multiply(multiply(h, covariance), ht), measurementNoise);
        double[][] sInv = invert(s);
        double[][] k = multiply(multiply(covariance, ht), sInv);
        double[] correction = new double[state.length];
        for (int i = 0; i < state.length; i++) {
            for (int j = 0; j < m; j++) {
                correction[i] += k[i][j] * residual[j];
            }
            state[i] += correction[i];
        }
        double[][] identity = identity(state.length);
        covariance = multiply(subtract(identity, multiply(k, h)), covariance);
    }

    public double[] getState() {
        return state.clone();
    }

    public double[][] getCovariance() {
        return deepCopy(covariance);
    }

    private static double[][] requireSquare(double[][] matrix, int size, String name) {
        if (matrix == null || matrix.length != size) {
            throw new IllegalArgumentException(name + " dimension mismatch");
        }
        for (double[] row : matrix) {
            if (row == null || row.length != size) {
                throw new IllegalArgumentException(name + " must be square");
            }
        }
        return deepCopy(matrix);
    }

    private static double[][] deepCopy(double[][] matrix) {
        double[][] out = new double[matrix.length][];
        for (int i = 0; i < matrix.length; i++) {
            out[i] = matrix[i].clone();
        }
        return out;
    }

    private static double[][] multiply(double[][] a, double[][] b) {
        int rows = a.length;
        int cols = b[0].length;
        int inner = b.length;
        double[][] out = new double[rows][cols];
        for (int i = 0; i < rows; i++) {
            for (int k = 0; k < inner; k++) {
                double aik = a[i][k];
                for (int j = 0; j < cols; j++) {
                    out[i][j] += aik * b[k][j];
                }
            }
        }
        return out;
    }

    private static double[][] add(double[][] a, double[][] b) {
        double[][] out = new double[a.length][a[0].length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[i].length; j++) {
                out[i][j] = a[i][j] + b[i][j];
            }
        }
        return out;
    }

    private static double[][] subtract(double[][] a, double[][] b) {
        double[][] out = new double[a.length][a[0].length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[i].length; j++) {
                out[i][j] = a[i][j] - b[i][j];
            }
        }
        return out;
    }

    private static double[][] transpose(double[][] a) {
        double[][] out = new double[a[0].length][a.length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[i].length; j++) {
                out[j][i] = a[i][j];
            }
        }
        return out;
    }

    private static double[][] column(double[] v) {
        double[][] out = new double[v.length][1];
        for (int i = 0; i < v.length; i++) {
            out[i][0] = v[i];
        }
        return out;
    }

    private static double[][] identity(int n) {
        double[][] out = new double[n][n];
        for (int i = 0; i < n; i++) {
            out[i][i] = 1.0;
        }
        return out;
    }

    private static double[][] invert(double[][] matrix) {
        int n = matrix.length;
        double[][] aug = new double[n][2 * n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(matrix[i], 0, aug[i], 0, n);
            aug[i][n + i] = 1.0;
        }
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(aug[row][col]) > Math.abs(aug[pivot][col])) {
                    pivot = row;
                }
            }
            if (Math.abs(aug[pivot][col]) < 1.0e-14) {
                throw new IllegalArgumentException("singular matrix");
            }
            double[] tmp = aug[col];
            aug[col] = aug[pivot];
            aug[pivot] = tmp;
            double div = aug[col][col];
            for (int c = 0; c < 2 * n; c++) {
                aug[col][c] /= div;
            }
            for (int row = 0; row < n; row++) {
                if (row == col) {
                    continue;
                }
                double factor = aug[row][col];
                for (int c = 0; c < 2 * n; c++) {
                    aug[row][c] -= factor * aug[col][c];
                }
            }
        }
        double[][] inv = new double[n][n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(aug[i], n, inv[i], 0, n);
        }
        return inv;
    }
}
