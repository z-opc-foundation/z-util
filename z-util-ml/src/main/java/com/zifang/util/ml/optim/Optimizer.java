package com.zifang.util.ml.optim;

import com.zifang.util.math.array.NdArray;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Base abstract class for all optimizers.
 * Provides parameter management, gradient zeroing, and common functionality.
 */
public abstract class Optimizer {

    protected double learningRate;
    protected double weightDecay;
    protected Map<String, NdArray> parameters;
    protected Map<String, NdArray> gradients;
    protected Map<String, NdArray> state;

    /**
     * Optimizer方法。
     * * @param learningRate double类型参数
     *
     * @param weightDecay double类型参数
     */
    public Optimizer(double learningRate, double weightDecay) {
        this.learningRate = learningRate;
        this.weightDecay = weightDecay;
        this.parameters = new HashMap<>();
        this.gradients = new HashMap<>();
        this.state = new HashMap<>();
    }

    /**
     * Register a parameter for optimization.
     *
     * @param name  Parameter name (e.g., "layer1.weight")
     * @param param The parameter NdArray
     */
    public void addParameter(String name, NdArray param) {
        parameters.put(name, param);
        gradients.put(name, null);
    }

    /**
     * Set the gradient for a parameter.
     *
     * @param name     Parameter name
     * @param gradient The gradient NdArray
     */
    public void setGradient(String name, NdArray gradient) {
        gradients.put(name, gradient);
    }

    /**
     * Get the gradient for a parameter, or null if not set.
     */
    public NdArray getGradient(String name) {
        return gradients.get(name);
    }

    /**
     * Zero the gradients for all parameters.
     */
    public void zeroGrad() {
        for (String key : gradients.keySet()) {
            gradients.put(key, null);
        }
    }


    // ==================== Shared element-wise helpers ====================

    /** Reads element i from either float[] or double[] backing data. */
    protected static double elem(Object data, int i) {
        if (data instanceof double[]) return ((double[]) data)[i];
        if (data instanceof float[]) return ((float[]) data)[i];
        if (data instanceof int[]) return ((int[]) data)[i];
        if (data instanceof long[]) return ((long[]) data)[i];
        throw new IllegalArgumentException("Unsupported numeric array type");
    }

    /** Writes value (cast to backing dtype) at element i. */
    protected static void setElem(Object data, int i, double value) {
        if (data instanceof double[]) {
            ((double[]) data)[i] = value;
        } else if (data instanceof float[]) {
            ((float[]) data)[i] = (float) value;
        } else if (data instanceof int[]) {
            ((int[]) data)[i] = (int) value;
        } else if (data instanceof long[]) {
            ((long[]) data)[i] = (long) value;
        } else {
            throw new IllegalArgumentException("Unsupported numeric array type");
        }
    }

    protected static void requireSameShape(NdArray a, NdArray b, String context) {
        if (a.size() != b.size()) {
            throw new IllegalArgumentException(context + ": shape mismatch " + a.getShape() + " vs " + b.getShape());
        }
    }

    /** Copies src values into dst (element-wise), preserving dst dtype. */
    protected static void copyInto(NdArray dst, NdArray src) {
        requireSameShape(dst, src, "copyInto");
        Object dd = dst.getData();
        Object sd = src.getData();
        int n = dst.size();
        for (int i = 0; i < n; i++) setElem(dd, i, elem(sd, i));
    }

    /** dst = scale * dst + alpha * src */
    protected static void scaleAndAddInPlace(NdArray dst, double scale, NdArray src, double alpha) {
        requireSameShape(dst, src, "scaleAndAddInPlace");
        Object dd = dst.getData();
        Object sd = src.getData();
        int n = dst.size();
        for (int i = 0; i < n; i++) {
            setElem(dd, i, scale * elem(dd, i) + alpha * elem(sd, i));
        }
    }

    /** dst = scale * dst */
    protected static void scaleInPlace(NdArray dst, double scale) {
        Object dd = dst.getData();
        int n = dst.size();
        for (int i = 0; i < n; i++) setElem(dd, i, scale * elem(dd, i));
    }

    /**
     * Perform a single optimization step.
     * Subclasses must implement this method.
     */
    public abstract void step();

    /**
     * Perform a step with optional closure for algorithms that need multiple evaluations.
     * Default implementation just calls step().
     *
     * @param closure Optional closure to compute loss
     */
    public void step(Runnable closure) {
        step();
    }

    /**
     * Get the learning rate.
     */
    public double getLearningRate() {
        return learningRate;
    }

    /**
     * Set the learning rate.
     */
    public void setLearningRate(double learningRate) {
        this.learningRate = learningRate;
    }

    /**
     * Get the weight decay coefficient.
     */
    public double getWeightDecay() {
        return weightDecay;
    }

    /**
     * Set the weight decay coefficient.
     */
    public void setWeightDecay(double weightDecay) {
        this.weightDecay = weightDecay;
    }

    /**
     * Get a parameter by name.
     */
    public NdArray getParameter(String name) {
        return parameters.get(name);
    }

    /**
     * Get all parameter names.
     */
    public Set<String> getParameterNames() {
        return parameters.keySet();
    }

    /**
     * Get optimizer state (for momentum, Adam buffers, etc.).
     */
    protected Map<String, NdArray> getState() {
        return state;
    }

    /**
     * Clear the optimizer state.
     */
    public void clearState() {
        state.clear();
    }

    /**
     * Get the number of parameters.
     */
    public int numParameters() {
        return parameters.size();
    }
}
