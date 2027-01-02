package com.zifang.util.ml.nn;

import com.zifang.util.math.array.Array;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

/**
 * Softmax layer - applies softmax activation along a dimension.
 */
public class Softmax extends Module {

    private final int dim;
    private final ThreadLocal<NdArray> forwardOutput = new ThreadLocal<>();

    public Softmax() {
        this(-1);
    }

    public Softmax(int dim) {
        this.dim = dim;
    }

    @Override
    public NdArray forward(NdArray input) {
        int ndim = input.ndim();
        int applyDim = dim < 0 ? ndim + dim : dim;
        if (applyDim < 0 || applyDim >= ndim) {
            throw new IllegalArgumentException("Invalid dimension: " + dim);
        }

        Shape shape = input.getShape();
        int dimSize = shape.get(applyDim);
        if (dimSize <= 0) {
            throw new IllegalArgumentException("Softmax dimension must be positive");
        }
        int outerSize = 1;
        for (int i = 0; i < applyDim; i++) {
            outerSize *= shape.get(i);
        }
        int innerSize = 1;
        for (int i = applyDim + 1; i < ndim; i++) {
            innerSize *= shape.get(i);
        }

        NdArray output = NdArray.zeros(shape, DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        float[] expVals = new float[dimSize];

        for (int outer = 0; outer < outerSize; outer++) {
            for (int inner = 0; inner < innerSize; inner++) {
                float maxVal = Float.NEGATIVE_INFINITY;
                for (int d = 0; d < dimSize; d++) {
                    int idx = (outer * dimSize + d) * innerSize + inner;
                    float val = ((Number) Array.get(inData, idx)).floatValue();
                    if (val > maxVal) {
                        maxVal = val;
                    }
                }
                float sum = 0.0f;
                for (int d = 0; d < dimSize; d++) {
                    int idx = (outer * dimSize + d) * innerSize + inner;
                    float val = ((Number) Array.get(inData, idx)).floatValue();
                    float expVal = (float) Math.exp(val - maxVal);
                    expVals[d] = expVal;
                    sum += expVal;
                }
                for (int d = 0; d < dimSize; d++) {
                    int idx = (outer * dimSize + d) * innerSize + inner;
                    Array.set(outData, idx, expVals[d] / sum);
                }
            }
        }

        forwardOutput.set(output.copy());
        return output;
    }

    @Override
    public NdArray backward(NdArray gradOutput) {
        NdArray output = forwardOutput.get();
        if (output == null) {
            throw new IllegalStateException("Softmax backward called before forward");
        }
        if (!output.getShape().equals(gradOutput.getShape())) {
            throw new IllegalArgumentException(
                    "Softmax gradOutput shape mismatch: " + gradOutput.getShape() + " vs " + output.getShape());
        }
        try {
            int ndim = output.ndim();
            Shape shape = output.getShape();
            int applyDim = dim < 0 ? ndim + dim : dim;
            if (applyDim < 0 || applyDim >= ndim) {
                throw new IllegalArgumentException("Invalid dimension: " + dim);
            }
            int dimSize = shape.get(applyDim);
            int outerSize = 1;
            for (int i = 0; i < applyDim; i++) {
                outerSize *= shape.get(i);
            }
            int innerSize = 1;
            for (int i = applyDim + 1; i < ndim; i++) {
                innerSize *= shape.get(i);
            }

            NdArray gradInput = NdArray.zeros(shape, DType.FLOAT32);
            Object yData = output.getData();
            Object gOutData = gradOutput.getData();
            Object gInData = gradInput.getData();

            for (int outer = 0; outer < outerSize; outer++) {
                for (int inner = 0; inner < innerSize; inner++) {
                    float weightedSum = 0.0f;
                    for (int d = 0; d < dimSize; d++) {
                        int idx = (outer * dimSize + d) * innerSize + inner;
                        float gOut = ((Number) Array.get(gOutData, idx)).floatValue();
                        float y = ((Number) Array.get(yData, idx)).floatValue();
                        weightedSum += gOut * y;
                    }
                    for (int d = 0; d < dimSize; d++) {
                        int idx = (outer * dimSize + d) * innerSize + inner;
                        float gOut = ((Number) Array.get(gOutData, idx)).floatValue();
                        float y = ((Number) Array.get(yData, idx)).floatValue();
                        Array.set(gInData, idx, y * (gOut - weightedSum));
                    }
                }
            }
            return gradInput;
        } finally {
            forwardOutput.remove();
        }
    }

    public int getDim() {
        return dim;
    }
}
