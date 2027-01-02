package com.zifang.util.ml.nn;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Base class for all neural network modules.
 * Provides forward/backward propagation and parameter management.
 */
public abstract class Module {

    protected volatile boolean training = true;
    /**
     * ArrayList<>方法。
     *
     * @return List<NdArray> parameters = new类型返回值
     */
    protected List<NdArray> parameters = new ArrayList<>();
    /** Named parameters (unique names) for gradient/optimizer integration. */
    protected Map<String, NdArray> namedParameters = new LinkedHashMap<>();
    /** Gradients keyed by parameter name; null means zeroed/no gradient. */
    protected Map<String, NdArray> gradients = new LinkedHashMap<>();
    /** Per-module RNG with a fixed default seed for reproducible initialization. */
    protected Random random = new Random(DEFAULT_SEED);

    public static final long DEFAULT_SEED = 42L;

    /** Sets the seed for this module's parameter initialization RNG. */
    public void setSeed(long seed) {
        this.random.setSeed(seed);
    }

    /**
     * Forward pass - computes output from input
     */
    public abstract NdArray forward(NdArray input);

    /**
     * Backward pass - computes gradient with respect to input
     *
     * @param gradOutput Gradient from upstream (dL/doutput)
     * @return Gradient with respect to input (dL/dinput)
     */
    public abstract NdArray backward(NdArray gradOutput);

    /**
     * Sets the module to training mode
     */
    public void train() {
        this.training = true;
    }

    /**
     * Sets the module to evaluation mode
     */
    public void eval() {
        this.training = false;
    }

    /**
     * Returns whether the module is in training mode
     */
    public boolean isTraining() {
        return training;
    }

    /**
     * Returns all parameters of this module
     */
    public List<NdArray> parameters() {
        return parameters;
    }

    /**
     * Registers a parameter tensor
     */
    protected void registerParameter(String name, NdArray param) {
        String unique = name;
        int suffix = 1;
        while (namedParameters.containsKey(unique)) {
            unique = name + "_" + suffix++;
        }
        namedParameters.put(unique, param);
        gradients.put(unique, null);
        parameters.add(param);
    }

    /** Returns named parameters of this module. */
    public Map<String, NdArray> namedParameters() {
        return namedParameters;
    }

    /** Returns the gradient for a named parameter (null if unset). */
    public NdArray getGradient(String name) {
        return gradients.get(name);
    }

    /** Sets or clears the gradient for a named parameter. */
    public void setGradient(String name, NdArray gradient) {
        if (!namedParameters.containsKey(name)) {
            throw new IllegalArgumentException("Unknown parameter: " + name);
        }
        gradients.put(name, gradient);
    }

    /** Stores a computed gradient for a named parameter (used by layers during backward). */
    protected void storeGradient(String name, NdArray gradient) {
        if (!namedParameters.containsKey(name)) {
            // fall back to unique naming if called before registerParameter
            int idx = 0;
            for (String key : namedParameters.keySet()) {
                if (key.startsWith(name)) idx++;
            }
            if (idx == 0 && namedParameters.size() > 0) {
                // keep silent: store by first matching prefix if unambiguous
                for (String key : namedParameters.keySet()) {
                    if (key.startsWith(name)) {
                        gradients.put(key, gradient);
                        return;
                    }
                }
            }
        }
        gradients.put(name, gradient);
    }

    /**
     * Creates a zero-initialized parameter tensor with given shape
     */
    protected NdArray createParameter(int... shape) {
        return createParameter(DType.FLOAT32, shape);
    }

    protected NdArray createParameter(DType dtype, int... shape) {
        NdArray param = NdArray.zeros(new Shape(shape), dtype);
        registerParameter("param_" + parameters.size(), param);
        return param;
    }

    /**
     * Applies Xavier/Glorot uniform initialization
     */
    protected NdArray initXavierUniform(NdArray tensor, int fanIn, int fanOut) {
        double limit = Math.sqrt(6.0 / (fanIn + fanOut));
        Object data = tensor.getData();
        int size = tensor.size();
        for (int i = 0; i < size; i++) {
            double value = (random.nextDouble() * 2 - 1) * limit;
            com.zifang.util.math.array.Array.set(data, i, value);
        }
        return tensor;
    }

    /**
     * Applies Xavier/Glorot normal initialization
     */
    protected NdArray initXavierNormal(NdArray tensor, int fanIn, int fanOut) {
        double std = Math.sqrt(2.0 / (fanIn + fanOut));
        Object data = tensor.getData();
        int size = tensor.size();
        for (int i = 0; i < size; i++) {
            // Box-Muller transform for Gaussian
            double u1 = Math.max(random.nextDouble(), Double.MIN_VALUE);
            double u2 = random.nextDouble();
            double value = std * Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2.0 * Math.PI * u2);
            com.zifang.util.math.array.Array.set(data, i, value);
        }
        return tensor;
    }

    /**
     * Applies Kaiming/He normal initialization
     */
    protected NdArray initKaimingNormal(NdArray tensor, int fanIn) {
        double std = Math.sqrt(2.0 / fanIn);
        Object data = tensor.getData();
        int size = tensor.size();
        for (int i = 0; i < size; i++) {
            double u1 = Math.max(random.nextDouble(), Double.MIN_VALUE);
            double u2 = random.nextDouble();
            double value = std * Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2.0 * Math.PI * u2);
            com.zifang.util.math.array.Array.set(data, i, value);
        }
        return tensor;
    }

    /**
     * Resets all parameters to zero
     */
    /**
     * Clears accumulated gradients (consistent with Optimizer.zeroGrad),
     * without modifying parameter values.
     */
    public void zeroGrad() {
        for (String key : gradients.keySet()) {
            gradients.put(key, null);
        }
    }
}
