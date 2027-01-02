package com.zifang.util.ml.optim;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

/**
 * RMSprop optimizer.
 * <p>
 * RMSprop uses a moving average of squared gradients to normalize the gradient,
 * similar to Adagrad but with a decaying average that prevents the learning rate
 * from shrinking too quickly.
 * <p>
 * The update rule:
 * v = rho * v + (1 - rho) * grad^2
 * param = param - lr * grad / (sqrt(v) + eps)
 * <p>
 * Optionally supports momentum:
 * if momentum > 0:
 * m = momentum * m + lr * grad / (sqrt(v) + eps)
 * param = param - m
 */
public class RMSprop extends Optimizer {

    private double rho;
    private double eps;
    private double momentum;
    private boolean centered;

    /**
     * RMSprop方法。
     * * @param learningRate double类型参数
     */
    public RMSprop(double learningRate) {
        this(learningRate, 0.9, 1e-10, 0.0, false);
    }

    /**
     * RMSprop方法。
     * * @param learningRate double类型参数
     *
     * @param rho      double类型参数
     * @param eps      double类型参数
     * @param momentum double类型参数
     * @param centered boolean类型参数
     */
    public RMSprop(double learningRate, double rho, double eps, double momentum, boolean centered) {
        super(learningRate, 0.0);
        this.rho = rho;
        this.eps = eps;
        this.momentum = momentum;
        this.centered = centered;
    }

    @Override
    public void step() {
        for (String name : parameters.keySet()) {
            NdArray param = parameters.get(name);
            NdArray grad = gradients.get(name);
            if (grad == null) {
                continue;
            }
            requireSameShape(param, grad, "RMSprop");
            Object pd = param.getData();
            Object gd = grad.getData();
            int n = param.size();

            String squareAvgKey = "square_avg_" + name;
            String momentumKey = "momentum_buffer_" + name;
            String gradAvgKey = "grad_avg_" + name;

            NdArray squareAvg = state.get(squareAvgKey);
            if (squareAvg == null) {
                squareAvg = NdArray.zeros(param.getShape(), param.getDtype());
                state.put(squareAvgKey, squareAvg);
            }
            Object sqData = squareAvg.getData();

            NdArray gradAvg = null;
            Object gaData = null;
            if (centered) {
                gradAvg = state.get(gradAvgKey);
                if (gradAvg == null) {
                    gradAvg = NdArray.zeros(param.getShape(), param.getDtype());
                    state.put(gradAvgKey, gradAvg);
                }
                gaData = gradAvg.getData();
            }

            NdArray momentumBuf = null;
            Object mbData = null;
            if (momentum > 0) {
                momentumBuf = state.get(momentumKey);
                if (momentumBuf == null) {
                    momentumBuf = NdArray.zeros(param.getShape(), param.getDtype());
                    state.put(momentumKey, momentumBuf);
                }
                mbData = momentumBuf.getData();
            }

            for (int i = 0; i < n; i++) {
                double p = elem(pd, i);
                double eg = elem(gd, i) + weightDecay * p;
                double sq = rho * elem(sqData, i) + (1.0 - rho) * eg * eg;
                setElem(sqData, i, sq);
                double avg = sq;
                if (centered) {
                    double ga = rho * elem(gaData, i) + (1.0 - rho) * eg;
                    setElem(gaData, i, ga);
                    avg = sq - ga * ga;
                }
                double denom = Math.sqrt(Math.max(avg, 0.0)) + eps;
                double update = eg / denom;
                if (momentum > 0) {
                    double m = momentum * elem(mbData, i) + learningRate * update;
                    setElem(mbData, i, m);
                    setElem(pd, i, p - m);
                } else {
                    setElem(pd, i, p - learningRate * update);
                }
            }
        }
    }

    /**
     * Get rho coefficient.
     */
    public double getRho() {
        return rho;
    }

    /**
     * Set rho (decay rate) coefficient.
     */
    public void setRho(double rho) {
        this.rho = rho;
    }

    /**
     * Get epsilon.
     */
    public double getEps() {
        return eps;
    }

    /**
     * Set epsilon for numerical stability.
     */
    public void setEps(double eps) {
        this.eps = eps;
    }

    /**
     * Get momentum coefficient.
     */
    public double getMomentum() {
        return momentum;
    }

    /**
     * Set momentum coefficient.
     */
    public void setMomentum(double momentum) {
        this.momentum = momentum;
    }

    /**
     * Check if centered version is enabled.
     */
    public boolean isCentered() {
        return centered;
    }

    /**
     * Enable or disable centered version.
     */
    public void setCentered(boolean centered) {
        this.centered = centered;
    }

    // Helper methods for element-wise operations on NdArray
    private NdArray multiply(NdArray a, NdArray b) {
        return elementWiseOp2(a, b, (x, y) -> ((Number) x).doubleValue() * ((Number) y).doubleValue());
    }

    private NdArray add(NdArray a, NdArray b) {
        return elementWiseOp2(a, b, (x, y) -> ((Number) x).doubleValue() + ((Number) y).doubleValue());
    }

    private NdArray subtract(NdArray a, NdArray b) {
        return elementWiseOp2(a, b, (x, y) -> ((Number) x).doubleValue() - ((Number) y).doubleValue());
    }

    private NdArray divide(NdArray a, NdArray b) {
        return elementWiseOp2(a, b, (x, y) -> ((Number) x).doubleValue() / ((Number) y).doubleValue());
    }

    private NdArray sqrt(NdArray a) {
        return elementWiseOp(a, 0, (x, s) -> Math.sqrt(((Number) x).doubleValue()));
    }

    private NdArray max(NdArray a, double threshold) {
        return elementWiseOp(a, threshold, (x, t) -> Math.max(((Number) x).doubleValue(), t));
    }

    private NdArray scalarOp(NdArray input, double scalar) {
        return elementWiseOp(input, scalar, (x, s) -> ((Number) x).doubleValue() * s);
    }

    private NdArray addScalar(NdArray a, double scalar) {
        return elementWiseOp(a, scalar, (x, s) -> ((Number) x).doubleValue() + s);
    }

    private NdArray elementWiseOp(NdArray input, double scalar, Op op) {
        Object data = input.getData();
        DType dtype = input.getDtype();
        int size = input.size();

        if (data instanceof double[]) {
            double[] arr = (double[]) data;
            double[] result = new double[size];
            for (int i = 0; i < size; i++) {
                result[i] = op.apply(arr[i], scalar);
            }
            return NdArray.create(result, dtype, input.getShape());
        }

        throw new IllegalArgumentException("Unsupported dtype: " + dtype);
    }

    private NdArray elementWiseOp2(NdArray a, NdArray b, Op2 op) {
        Object dataA = a.getData();
        Object dataB = b.getData();
        DType dtype = a.getDtype();
        int size = a.size();

        if (dataA instanceof double[] && dataB instanceof double[]) {
            double[] arrA = (double[]) dataA;
            double[] arrB = (double[]) dataB;
            double[] result = new double[size];
            for (int i = 0; i < size; i++) {
                result[i] = op.apply(arrA[i], arrB[i]);
            }
            return NdArray.create(result, dtype, a.getShape());
        }

        throw new IllegalArgumentException("Unsupported dtype combination");
    }

    @FunctionalInterface
    private interface Op {
        double apply(double x, double s);
    }

    @FunctionalInterface
    private interface Op2 {
        double apply(double x, double y);
    }
}
