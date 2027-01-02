package com.zifang.util.ml.nn;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

/**
 * 2D Average Pooling layer
 * Input: (batchSize, channels, height, width)
 * Output: (batchSize, channels, outHeight, outWidth)
 */
public class AvgPool2d extends Module {

    private final int kernelSize;
    private final int stride;
    private final ThreadLocal<int[]> inputShape = new ThreadLocal<>();

    /**
     * AvgPool2d方法。
     * * @param kernelSize int类型参数
     */
    public AvgPool2d(int kernelSize) {
        this(kernelSize, kernelSize);
    }

    /**
     * AvgPool2d方法。
     * * @param kernelSize int类型参数
     *
     * @param stride int类型参数
     */
    public AvgPool2d(int kernelSize, int stride) {
        this.kernelSize = kernelSize;
        this.stride = stride;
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
        int inH = input.getShape().get(2);
        int inW = input.getShape().get(3);

        int outH = (inH - kernelSize) / stride + 1;
        int outW = (inW - kernelSize) / stride + 1;

        inputShape.set(new int[]{batchSize, channels, inH, inW});
        NdArray output = NdArray.zeros(new Shape(batchSize, channels, outH, outW), DType.FLOAT32);

        Object inData = input.getData();
        Object outData = output.getData();

        float kernelArea = kernelSize * kernelSize;

        for (int b = 0; b < batchSize; b++) {
            for (int c = 0; c < channels; c++) {
                for (int outY = 0; outY < outH; outY++) {
                    for (int outX = 0; outX < outW; outX++) {
                        float sum = 0.0f;

                        for (int kY = 0; kY < kernelSize; kY++) {
                            for (int kX = 0; kX < kernelSize; kX++) {
                                int inY = outY * stride + kY;
                                int inX = outX * stride + kX;

                                int inIdx = ((b * channels + c) * inH + inY) * inW + inX;
                                float val = ((Number) com.zifang.util.math.array.Array.get(inData, inIdx)).floatValue();
                                sum += val;
                            }
                        }

                        int outIdx = ((b * channels + c) * outH + outY) * outW + outX;
                        com.zifang.util.math.array.Array.set(outData, outIdx, sum / kernelArea);
                    }
                }
            }
        }

        return output;
    }

    @Override
    /**
     * backward方法。
     *      * @param gradOutput NdArray类型参数
     * @return NdArray类型返回值
     */
    public NdArray backward(NdArray gradOutput) {
        int[] inputShape = this.inputShape.get();
        if (inputShape == null) {
            throw new IllegalStateException("forward must be called before backward");
        }
        int batchSize = gradOutput.getShape().get(0);
        int channels = gradOutput.getShape().get(1);
        int outH = gradOutput.getShape().get(2);
        int outW = gradOutput.getShape().get(3);

        // Use saved input shape
        int inH = inputShape[2];
        int inW = inputShape[3];

        NdArray gradInput = NdArray.zeros(new Shape(batchSize, channels, inH, inW), DType.FLOAT32);
        Object gOutData = gradOutput.getData();
        Object gInData = gradInput.getData();

        float kernelArea = kernelSize * kernelSize;

        for (int b = 0; b < batchSize; b++) {
            for (int c = 0; c < channels; c++) {
                for (int outY = 0; outY < outH; outY++) {
                    for (int outX = 0; outX < outW; outX++) {
                        int outIdx = ((b * channels + c) * outH + outY) * outW + outX;
                        float gOut = ((Number) com.zifang.util.math.array.Array.get(gOutData, outIdx)).floatValue();
                        float gVal = gOut / kernelArea;

                        for (int kY = 0; kY < kernelSize; kY++) {
                            for (int kX = 0; kX < kernelSize; kX++) {
                                int inY = outY * stride + kY;
                                int inX = outX * stride + kX;

                                int inIdx = ((b * channels + c) * inH + inY) * inW + inX;
                                float existing = ((Number) com.zifang.util.math.array.Array.get(gInData, inIdx)).floatValue();
                                com.zifang.util.math.array.Array.set(gInData, inIdx, existing + gVal);
                            }
                        }
                    }
                }
            }
        }

        this.inputShape.remove();
        return gradInput;
    }

    /**
     * getKernelSize方法。
     *
     * @return int类型返回值
     */
    public int getKernelSize() {
        return kernelSize;
    }

    /**
     * getStride方法。
     *
     * @return int类型返回值
     */
    public int getStride() {
        return stride;
    }
}
