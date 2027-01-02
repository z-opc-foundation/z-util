package com.zifang.util.ml.nn;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

/**
 * Layer Normalization layer
 * Normalizes inputs across the last N dimensions
 * Input: (*, normalized_shape)
 * Output: same shape as input
 */
public class LayerNorm extends Module {

    private final int normalizedShape;
    private final float eps;
    private NdArray weight;  // Scale parameter
    private NdArray bias;    // Shift parameter
    private final ThreadLocal<NdArray> savedInput = new ThreadLocal<>();
    private NdArray weightGrad;
    private NdArray biasGrad;

    /**
     * LayerNorm方法。
     * * @param normalizedShape int类型参数
     */
    public LayerNorm(int normalizedShape) {
        this(normalizedShape, 1e-5f);
    }

    /**
     * LayerNorm方法。
     * * @param normalizedShape int类型参数
     *
     * @param eps float类型参数
     */
    public LayerNorm(int normalizedShape, float eps) {
        if (normalizedShape <= 0) {
            throw new IllegalArgumentException("normalizedShape must be positive");
        }
        this.normalizedShape = normalizedShape;
        this.eps = eps;

        weight = NdArray.ones(new Shape(normalizedShape), DType.FLOAT32);
        bias = NdArray.zeros(new Shape(normalizedShape), DType.FLOAT32);

        registerParameter("weight", weight);
        registerParameter("bias", bias);
    }

    @Override
    /**
     * forward方法。
     *      * @param input NdArray类型参数
     * @return NdArray类型返回值
     */
    public NdArray forward(NdArray input) {
        if (input.ndim() < 1 || input.getShape().get(input.ndim() - 1) != normalizedShape) {
            throw new IllegalArgumentException(
                    "Last dimension must equal normalizedShape " + normalizedShape);
        }
        savedInput.set(input.copy());

        int featureSize = normalizedShape;

        // Calculate the size of the normalized part
        int normalizedElements = featureSize;
        int totalSize = input.size();
        int batchSize = totalSize / normalizedElements;

        NdArray output = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        Object wData = weight.getData();
        Object bData = bias.getData();

        Object meanData, varData;

        if (training) {
            float[] meanArr = new float[batchSize];
            float[] varArr = new float[batchSize];

            // Compute mean and variance for each batch
            for (int b = 0; b < batchSize; b++) {
                float sum = 0.0f;
                for (int i = 0; i < featureSize; i++) {
                    int idx = b * featureSize + i;
                    float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                    sum += val;
                }
                meanArr[b] = sum / featureSize;

                sum = 0.0f;
                for (int i = 0; i < featureSize; i++) {
                    int idx = b * featureSize + i;
                    float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                    float diff = val - meanArr[b];
                    sum += diff * diff;
                }
                varArr[b] = sum / featureSize;
            }


            // Normalize, scale, and shift
            for (int b = 0; b < batchSize; b++) {
                float mean = meanArr[b];
                float std = (float) Math.sqrt(varArr[b] + eps);

                for (int i = 0; i < featureSize; i++) {
                    int idx = b * featureSize + i;
                    float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                    float normalized = (val - mean) / std;
                    float w = ((Number) com.zifang.util.math.array.Array.get(wData, i)).floatValue();
                    float bVal = ((Number) com.zifang.util.math.array.Array.get(bData, i)).floatValue();
                    com.zifang.util.math.array.Array.set(outData, idx, w * normalized + bVal);
                }
            }
        } else {
            // Inference mode
            for (int b = 0; b < batchSize; b++) {
                float sum = 0.0f;
                for (int i = 0; i < featureSize; i++) {
                    int idx = b * featureSize + i;
                    float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                    sum += val;
                }
                float mean = sum / featureSize;

                sum = 0.0f;
                for (int i = 0; i < featureSize; i++) {
                    int idx = b * featureSize + i;
                    float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                    float diff = val - mean;
                    sum += diff * diff;
                }
                float std = (float) Math.sqrt(sum / featureSize + eps);

                for (int i = 0; i < featureSize; i++) {
                    int idx = b * featureSize + i;
                    float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                    float normalized = (val - mean) / std;
                    float w = ((Number) com.zifang.util.math.array.Array.get(wData, i)).floatValue();
                    float bVal = ((Number) com.zifang.util.math.array.Array.get(bData, i)).floatValue();
                    com.zifang.util.math.array.Array.set(outData, idx, w * normalized + bVal);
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
        if (gradOutput.size() != savedInput.size()) {
            throw new IllegalArgumentException("gradOutput shape must match input shape");
        }
        int featureSize = normalizedShape;
        int totalSize = savedInput.size();
        int batchSize = totalSize / featureSize;

        Object gOutData = gradOutput.getData();
        Object inData = savedInput.getData();
        Object wData = weight.getData();
        NdArray gradInput = NdArray.zeros(savedInput.getShape(), DType.FLOAT32);
        Object giData = gradInput.getData();
        NdArray localWGrad = NdArray.zeros(weight.getShape(), DType.FLOAT32);
        NdArray localBGrad = NdArray.zeros(bias.getShape(), DType.FLOAT32);
        Object wgData = localWGrad.getData();
        Object bgData = localBGrad.getData();

        double[] dy = new double[featureSize];
        double[] xNorm = new double[featureSize];

        for (int b = 0; b < batchSize; b++) {
            double mean = 0.0;
            for (int i = 0; i < featureSize; i++) {
                mean += ((Number) com.zifang.util.math.array.Array.get(inData, b * featureSize + i)).doubleValue();
            }
            mean /= featureSize;
            double var = 0.0;
            for (int i = 0; i < featureSize; i++) {
                double x = ((Number) com.zifang.util.math.array.Array.get(inData, b * featureSize + i)).doubleValue();
                double d = x - mean;
                var += d * d;
            }
            var /= featureSize;
            double std = Math.sqrt(var + eps);

            double meanDy = 0.0;
            double meanDyXNorm = 0.0;
            for (int i = 0; i < featureSize; i++) {
                int idx = b * featureSize + i;
                double x = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).doubleValue();
                double xn = (x - mean) / std;
                double gOut = ((Number) com.zifang.util.math.array.Array.get(gOutData, idx)).doubleValue();
                double g = ((Number) com.zifang.util.math.array.Array.get(wData, i)).doubleValue();
                double d = gOut * g;
                xNorm[i] = xn;
                dy[i] = d;
                meanDy += d;
                meanDyXNorm += d * xn;
                double wg = ((Number) com.zifang.util.math.array.Array.get(wgData, i)).doubleValue();
                double bg = ((Number) com.zifang.util.math.array.Array.get(bgData, i)).doubleValue();
                com.zifang.util.math.array.Array.set(wgData, i, (float) (wg + gOut * xn));
                com.zifang.util.math.array.Array.set(bgData, i, (float) (bg + gOut));
            }
            meanDy /= featureSize;
            meanDyXNorm /= featureSize;
            for (int i = 0; i < featureSize; i++) {
                int idx = b * featureSize + i;
                double dx = (dy[i] - meanDy - xNorm[i] * meanDyXNorm) / std;
                com.zifang.util.math.array.Array.set(giData, idx, (float) dx);
            }
        }
        weightGrad = localWGrad;
        biasGrad = localBGrad;
        storeGradient("weight", weightGrad);
        storeGradient("bias", biasGrad);
        this.savedInput.remove();
        return gradInput;
    }

    public NdArray getWeightGrad() {
        return weightGrad;
    }

    public NdArray getBiasGrad() {
        return biasGrad;
    }

    /**
     * getWeight方法。
     *
     * @return NdArray类型返回值
     */
    public NdArray getWeight() {
        return weight;
    }

    /**
     * getBias方法。
     *
     * @return NdArray类型返回值
     */
    public NdArray getBias() {
        return bias;
    }
}
