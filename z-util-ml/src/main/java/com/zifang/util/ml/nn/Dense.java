package com.zifang.util.ml.nn;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

/**
 * Dense (fully connected) layer: y = x @ W^T + b
 */
public class Dense extends Module {

    private final int inputFeatures;
    private final int outputFeatures;
    private NdArray weight;  // Shape: (outputFeatures, inputFeatures)
    private NdArray bias;    // Shape: (outputFeatures,)
    private final ThreadLocal<NdArray> savedInput = new ThreadLocal<>();
    private NdArray weightGrad;
    private NdArray biasGrad;

    public Dense(int inputFeatures, int outputFeatures) {
        if (inputFeatures <= 0 || outputFeatures <= 0) {
            throw new IllegalArgumentException("Feature sizes must be positive");
        }
        this.inputFeatures = inputFeatures;
        this.outputFeatures = outputFeatures;

        weight = NdArray.zeros(new Shape(outputFeatures, inputFeatures), DType.FLOAT32);
        initXavierUniform(weight, inputFeatures, outputFeatures);
        registerParameter("weight", weight);

        bias = NdArray.zeros(new Shape(outputFeatures), DType.FLOAT32);
        registerParameter("bias", bias);
    }

    private static double read(Object data, int idx) {
        return ((Number) com.zifang.util.math.array.Array.get(data, idx)).doubleValue();
    }

    @Override
    public NdArray forward(NdArray input) {
        if (input.ndim() != 1 && input.ndim() != 2) {
            throw new IllegalArgumentException("Input must be 1D or 2D, got " + input.ndim() + "D");
        }
        int batchSize;
        if (input.ndim() == 1) {
            if (input.getShape().get(0) != inputFeatures) {
                throw new IllegalArgumentException(
                        "Input feature size mismatch: expected " + inputFeatures + ", got " + input.getShape().get(0));
            }
            batchSize = 1;
        } else {
            batchSize = input.getShape().get(0);
            if (input.getShape().get(1) != inputFeatures) {
                throw new IllegalArgumentException(
                        "Input feature size mismatch: expected " + inputFeatures + ", got " + input.getShape().get(1));
            }
        }
        NdArray savedInput = input.copy();
        this.savedInput.set(savedInput);

        NdArray output;
        if (input.ndim() == 1) {
            output = NdArray.zeros(new Shape(outputFeatures), DType.FLOAT32);
        } else {
            output = NdArray.zeros(new Shape(batchSize, outputFeatures), DType.FLOAT32);
        }

        Object wData = weight.getData();
        Object bData = bias.getData();
        Object outData = output.getData();
        Object inData = savedInput.getData();

        for (int b = 0; b < batchSize; b++) {
            for (int outIdx = 0; outIdx < outputFeatures; outIdx++) {
                double sum = 0.0;
                for (int inIdx = 0; inIdx < inputFeatures; inIdx++) {
                    double w = read(wData, outIdx * inputFeatures + inIdx);
                    double x = input.ndim() == 1
                            ? read(inData, inIdx)
                            : read(inData, b * inputFeatures + inIdx);
                    sum += w * x;
                }
                double outVal = sum + read(bData, outIdx);
                if (output.ndim() == 1) {
                    com.zifang.util.math.array.Array.set(outData, outIdx, (float) outVal);
                } else {
                    com.zifang.util.math.array.Array.set(outData, b * outputFeatures + outIdx, (float) outVal);
                }
            }
        }
        return output;
    }

    @Override
    public NdArray backward(NdArray gradOutput) {
        NdArray savedInput = this.savedInput.get();

        if (savedInput == null) {
            throw new IllegalStateException("forward must be called before backward");
        }
        int batchSize = savedInput.ndim() == 1 ? 1 : savedInput.getShape().get(0);
        if (gradOutput.ndim() == 1) {
            if (gradOutput.getShape().get(0) != outputFeatures) {
                throw new IllegalArgumentException("gradOutput feature size mismatch");
            }
        } else if (gradOutput.ndim() == 2) {
            if (gradOutput.getShape().get(0) != batchSize || gradOutput.getShape().get(1) != outputFeatures) {
                throw new IllegalArgumentException("gradOutput shape does not match output");
            }
        } else {
            throw new IllegalArgumentException("gradOutput must be 1D or 2D");
        }

        Object gOutData = gradOutput.getData();
        NdArray localWGrad = NdArray.zeros(weight.getShape(), DType.FLOAT32);
        NdArray localBGrad = NdArray.zeros(bias.getShape(), DType.FLOAT32);
        Object wGradData = localWGrad.getData();
        Object bGradData = localBGrad.getData();
        Object inData = savedInput.getData();

        for (int outIdx = 0; outIdx < outputFeatures; outIdx++) {
            double bGradSum = 0.0;
            for (int b = 0; b < batchSize; b++) {
                double gOut = gradOutput.ndim() == 1
                        ? read(gOutData, outIdx)
                        : read(gOutData, b * outputFeatures + outIdx);
                bGradSum += gOut;
            }
            com.zifang.util.math.array.Array.set(bGradData, outIdx, (float) bGradSum);
        }

        for (int outIdx = 0; outIdx < outputFeatures; outIdx++) {
            for (int inIdx = 0; inIdx < inputFeatures; inIdx++) {
                double wGradVal = 0.0;
                for (int b = 0; b < batchSize; b++) {
                    double gOut = gradOutput.ndim() == 1
                            ? read(gOutData, outIdx)
                            : read(gOutData, b * outputFeatures + outIdx);
                    double x = savedInput.ndim() == 1
                            ? read(inData, inIdx)
                            : read(inData, b * inputFeatures + inIdx);
                    wGradVal += gOut * x;
                }
                com.zifang.util.math.array.Array.set(wGradData, outIdx * inputFeatures + inIdx, (float) wGradVal);
            }
        }
        weightGrad = localWGrad;
        biasGrad = localBGrad;
        storeGradient("weight", weightGrad);
        storeGradient("bias", biasGrad);

        NdArray gradInput;
        if (savedInput.ndim() == 1) {
            gradInput = NdArray.zeros(new Shape(inputFeatures), DType.FLOAT32);
        } else {
            gradInput = NdArray.zeros(new Shape(batchSize, inputFeatures), DType.FLOAT32);
        }
        Object gInData = gradInput.getData();
        Object wData = weight.getData();

        for (int b = 0; b < batchSize; b++) {
            for (int inIdx = 0; inIdx < inputFeatures; inIdx++) {
                double sum = 0.0;
                for (int outIdx = 0; outIdx < outputFeatures; outIdx++) {
                    double gOut = gradOutput.ndim() == 1
                            ? read(gOutData, outIdx)
                            : read(gOutData, b * outputFeatures + outIdx);
                    double w = read(wData, outIdx * inputFeatures + inIdx);
                    sum += gOut * w;
                }
                if (gradInput.ndim() == 1) {
                    com.zifang.util.math.array.Array.set(gInData, inIdx, (float) sum);
                } else {
                    com.zifang.util.math.array.Array.set(gInData, b * inputFeatures + inIdx, (float) sum);
                }
            }
        }
        this.savedInput.remove();
        return gradInput;
    }

    public NdArray getWeight() {
        return weight;
    }

    public NdArray getBias() {
        return bias;
    }

    /** Last computed weight gradient (dL/dW), or null before backward. */
    public NdArray getWeightGrad() {
        return weightGrad;
    }

    /** Last computed bias gradient (dL/db), or null before backward. */
    public NdArray getBiasGrad() {
        return biasGrad;
    }
}
