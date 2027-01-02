package com.zifang.util.ml.nn.activations;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

/**
 * Tanh (Hyperbolic Tangent) activation function
 * f(x) = tanh(x) = (exp(x) - exp(-x)) / (exp(x) + exp(-x))
 * f'(x) = 1 - tanh^2(x)
 */
public class Tanh extends com.zifang.util.ml.nn.Module {

    private final ThreadLocal<NdArray> savedOutput = new ThreadLocal<>();  // Store tanh(x) for backward pass

    @Override
    /**
     * forward方法。
     *      * @param input NdArray类型参数
     * @return NdArray类型返回值
     */
    public NdArray forward(NdArray input) {
        NdArray output = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        int size = input.size();

        for (int i = 0; i < size; i++) {
            float x = ((Number) com.zifang.util.math.array.Array.get(inData, i)).floatValue();
            float result = (float) Math.tanh(x);
            com.zifang.util.math.array.Array.set(outData, i, result);
        }

        savedOutput.set(output.copy());
        return output;
    }

    @Override
    /**
     * backward方法。
     *      * @param gradOutput NdArray类型参数
     * @return NdArray类型返回值
     */
    public NdArray backward(NdArray gradOutput) {
        NdArray savedOutput = this.savedOutput.get();
        if (savedOutput == null) {
            throw new IllegalStateException("forward must be called before backward");
        }

        NdArray gradInput = NdArray.zeros(gradOutput.getShape(), DType.FLOAT32);
        Object gInData = gradInput.getData();
        Object gOutData = gradOutput.getData();
        Object tanhData = savedOutput.getData();
        int size = gradOutput.size();

        for (int i = 0; i < size; i++) {
            float tanhVal = ((Number) com.zifang.util.math.array.Array.get(tanhData, i)).floatValue();
            float gOut = ((Number) com.zifang.util.math.array.Array.get(gOutData, i)).floatValue();

            // d/dx tanh(x) = 1 - tanh^2(x)
            float dx = 1.0f - tanhVal * tanhVal;

            com.zifang.util.math.array.Array.set(gInData, i, gOut * dx);
        }

        this.savedOutput.remove();
        return gradInput;
    }
}
