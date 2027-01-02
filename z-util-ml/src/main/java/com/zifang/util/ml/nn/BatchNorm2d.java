package com.zifang.util.ml.nn;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

/**
 * 2D Batch Normalization layer
 * Normalizes inputs across batch dimension
 * Input: (batchSize, channels, height, width)
 * Output: (batchSize, channels, height, width)
 */
public class BatchNorm2d extends Module {

    private final int numFeatures;
    private final float eps;
    private final float momentum;

    private NdArray gamma;  // Scale parameter
    private NdArray beta;   // Shift parameter
    private NdArray runningMean;
    private NdArray runningVar;

    private final ThreadLocal<NdArray> savedMean = new ThreadLocal<>();
    private final ThreadLocal<NdArray> savedVar = new ThreadLocal<>();
    private final ThreadLocal<NdArray> savedInput = new ThreadLocal<>();
    private NdArray gammaGrad;
    private NdArray betaGrad;

    /**
     * BatchNorm2d方法。
     * * @param numFeatures int类型参数
     */
    public BatchNorm2d(int numFeatures) {
        this(numFeatures, 1e-5f, 0.1f);
    }

    /**
     * BatchNorm2d方法。
     * * @param numFeatures int类型参数
     *
     * @param eps      float类型参数
     * @param momentum float类型参数
     */
    public BatchNorm2d(int numFeatures, float eps, float momentum) {
        if (numFeatures <= 0) {
            throw new IllegalArgumentException("numFeatures must be positive");
        }
        this.numFeatures = numFeatures;
        this.eps = eps;
        this.momentum = momentum;

        gamma = NdArray.ones(new Shape(numFeatures), DType.FLOAT32);
        beta = NdArray.zeros(new Shape(numFeatures), DType.FLOAT32);
        runningMean = NdArray.zeros(new Shape(numFeatures), DType.FLOAT32);
        runningVar = NdArray.ones(new Shape(numFeatures), DType.FLOAT32);

        registerParameter("gamma", gamma);
        registerParameter("beta", beta);
    }

    @Override
    /**
     * forward方法。
     *      * @param input NdArray类型参数
     * @return NdArray类型返回值
     */
    public NdArray forward(NdArray input) {
        if (input.ndim() != 4) {
            throw new IllegalArgumentException("Input must be 4D: (batchSize, channels, height, width)");
        }

        int batchSize = input.getShape().get(0);
        int channels = input.getShape().get(1);
        if (channels != numFeatures) {
            throw new IllegalArgumentException(
                    "Channel mismatch: expected " + numFeatures + ", got " + channels);
        }
        int height = input.getShape().get(2);
        int width = input.getShape().get(3);
        if (batchSize <= 0 || height <= 0 || width <= 0) {
            throw new IllegalArgumentException("Input dimensions must be positive");
        }

        savedInput.set(input.copy());

        NdArray output = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        Object gData = gamma.getData();
        Object bData = beta.getData();
        Object rmData = runningMean.getData();
        Object rvData = runningVar.getData();

        if (training) {
            // Compute batch mean: E[x] = mean over batch
            float[] batchMean = new float[channels];
            for (int c = 0; c < channels; c++) {
                float sum = 0.0f;
                for (int b = 0; b < batchSize; b++) {
                    for (int h = 0; h < height; h++) {
                        for (int w = 0; w < width; w++) {
                            int idx = ((b * channels + c) * height + h) * width + w;
                            float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                            sum += val;
                        }
                    }
                }
                batchMean[c] = sum / (batchSize * height * width);
            }

            // Compute batch variance: Var[x] = mean((x - E[x])^2)
            float[] batchVar = new float[channels];
            for (int c = 0; c < channels; c++) {
                float sum = 0.0f;
                for (int b = 0; b < batchSize; b++) {
                    for (int h = 0; h < height; h++) {
                        for (int w = 0; w < width; w++) {
                            int idx = ((b * channels + c) * height + h) * width + w;
                            float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                            float diff = val - batchMean[c];
                            sum += diff * diff;
                        }
                    }
                }
                batchVar[c] = sum / (batchSize * height * width);
            }

            // Save for backward
            savedMean.set(NdArray.array(batchMean, DType.FLOAT32));
            savedVar.set(NdArray.array(batchVar, DType.FLOAT32));

            // Update running statistics
            for (int c = 0; c < channels; c++) {
                float rm = ((Number) com.zifang.util.math.array.Array.get(rmData, c)).floatValue();
                float rv = ((Number) com.zifang.util.math.array.Array.get(rvData, c)).floatValue();
                com.zifang.util.math.array.Array.set(rmData, c, momentum * rm + (1 - momentum) * batchMean[c]);
                com.zifang.util.math.array.Array.set(rvData, c, momentum * rv + (1 - momentum) * batchVar[c]);
            }

            // Normalize and scale
            for (int c = 0; c < channels; c++) {
                float g = ((Number) com.zifang.util.math.array.Array.get(gData, c)).floatValue();
                float b = ((Number) com.zifang.util.math.array.Array.get(bData, c)).floatValue();
                float std = (float) Math.sqrt(batchVar[c] + eps);

                for (int bb = 0; bb < batchSize; bb++) {
                    for (int h = 0; h < height; h++) {
                        for (int w = 0; w < width; w++) {
                            int idx = ((bb * channels + c) * height + h) * width + w;
                            float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                            float normalized = (val - batchMean[c]) / std;
                            float outVal = g * normalized + b;
                            com.zifang.util.math.array.Array.set(outData, idx, outVal);
                        }
                    }
                }
            }
        } else {
            // Inference mode: use running statistics
            savedMean.set(runningMean.copy());
            savedVar.set(runningVar.copy());
            for (int c = 0; c < channels; c++) {
                float g = ((Number) com.zifang.util.math.array.Array.get(gData, c)).floatValue();
                float b = ((Number) com.zifang.util.math.array.Array.get(bData, c)).floatValue();
                float rm = ((Number) com.zifang.util.math.array.Array.get(rmData, c)).floatValue();
                float rv = ((Number) com.zifang.util.math.array.Array.get(rvData, c)).floatValue();
                float std = (float) Math.sqrt(rv + eps);

                for (int bb = 0; bb < batchSize; bb++) {
                    for (int h = 0; h < height; h++) {
                        for (int w = 0; w < width; w++) {
                            int idx = ((bb * channels + c) * height + h) * width + w;
                            float val = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).floatValue();
                            float normalized = (val - rm) / std;
                            float outVal = g * normalized + b;
                            com.zifang.util.math.array.Array.set(outData, idx, outVal);
                        }
                    }
                }
            }
        }

        return output;
    }

    @Override
    public NdArray backward(NdArray gradOutput) {
        NdArray savedInput = this.savedInput.get();
        NdArray savedMean = this.savedMean.get();
        NdArray savedVar = this.savedVar.get();
        if (savedInput == null || savedMean == null || savedVar == null) {
            throw new IllegalStateException("forward must be called before backward");
        }
        if (gradOutput.ndim() != 4 || gradOutput.size() != savedInput.size()
                || gradOutput.getShape().get(1) != numFeatures) {
            throw new IllegalArgumentException("gradOutput shape does not match BatchNorm2d input");
        }
        int batchSize = gradOutput.getShape().get(0);
        int channels = gradOutput.getShape().get(1);
        int height = gradOutput.getShape().get(2);
        int width = gradOutput.getShape().get(3);

        Object gOutData = gradOutput.getData();
        Object inData = savedInput.getData();
        Object mData = savedMean.getData();
        Object vData = savedVar.getData();
        Object gammaData = gamma.getData();

        NdArray gradInput = NdArray.zeros(savedInput.getShape(), DType.FLOAT32);
        Object gInData = gradInput.getData();
        NdArray localGammaGrad = NdArray.zeros(gamma.getShape(), DType.FLOAT32);
        NdArray localBetaGrad = NdArray.zeros(beta.getShape(), DType.FLOAT32);
        Object ggData = localGammaGrad.getData();
        Object bgData = localBetaGrad.getData();

        int spatial = batchSize * height * width;
        for (int c = 0; c < channels; c++) {
            double mean = ((Number) com.zifang.util.math.array.Array.get(mData, c)).doubleValue();
            double var = ((Number) com.zifang.util.math.array.Array.get(vData, c)).doubleValue();
            double std = Math.sqrt(var + eps);
            double gammaVal = ((Number) com.zifang.util.math.array.Array.get(gammaData, c)).doubleValue();

            double sumDy = 0.0;
            double sumDyXNorm = 0.0;
            double gammaG = 0.0;
            double betaG = 0.0;
            for (int b = 0; b < batchSize; b++) {
                for (int h = 0; h < height; h++) {
                    for (int w = 0; w < width; w++) {
                        int idx = ((b * channels + c) * height + h) * width + w;
                        double x = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).doubleValue();
                        double xNorm = (x - mean) / std;
                        double dOut = ((Number) com.zifang.util.math.array.Array.get(gOutData, idx)).doubleValue();
                        double dy = dOut * gammaVal;
                        sumDy += dy;
                        sumDyXNorm += dy * xNorm;
                        gammaG += dOut * xNorm;
                        betaG += dOut;
                    }
                }
            }
            double meanDy = sumDy / spatial;
            double meanDyXNorm = sumDyXNorm / spatial;
            com.zifang.util.math.array.Array.set(ggData, c, (float) gammaG);
            com.zifang.util.math.array.Array.set(bgData, c, (float) betaG);

            for (int b = 0; b < batchSize; b++) {
                for (int h = 0; h < height; h++) {
                    for (int w = 0; w < width; w++) {
                        int idx = ((b * channels + c) * height + h) * width + w;
                        double x = ((Number) com.zifang.util.math.array.Array.get(inData, idx)).doubleValue();
                        double xNorm = (x - mean) / std;
                        double dOut = ((Number) com.zifang.util.math.array.Array.get(gOutData, idx)).doubleValue();
                        double dy = dOut * gammaVal;
                        double dx = (dy - meanDy - xNorm * meanDyXNorm) / std;
                        com.zifang.util.math.array.Array.set(gInData, idx, (float) dx);
                    }
                }
            }
        }
        gammaGrad = localGammaGrad;
        betaGrad = localBetaGrad;
        storeGradient("gamma", gammaGrad);
        storeGradient("beta", betaGrad);
        this.savedInput.remove();
        this.savedMean.remove();
        this.savedVar.remove();
        return gradInput;
    }

    public NdArray getGammaGrad() {
        return gammaGrad;
    }

    public NdArray getBetaGrad() {
        return betaGrad;
    }

    /**
     * getRunningMean方法。
     *
     * @return NdArray类型返回值
     */
    public NdArray getRunningMean() {
        return runningMean;
    }

    /**
     * getRunningVar方法。
     *
     * @return NdArray类型返回值
     */
    public NdArray getRunningVar() {
        return runningVar;
    }

    /**
     * getGamma方法。
     *
     * @return NdArray类型返回值
     */
    public NdArray getGamma() {
        return gamma;
    }

    /**
     * getBeta方法。
     *
     * @return NdArray类型返回值
     */
    public NdArray getBeta() {
        return beta;
    }
}
