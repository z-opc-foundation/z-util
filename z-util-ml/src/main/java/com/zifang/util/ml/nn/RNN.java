package com.zifang.util.ml.nn;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

import java.util.ArrayList;
import java.util.List;

/**
 * Simple RNN (Recurrent Neural Network) cell implementation.
 * h_t = tanh(W_ih @ x_t + W_hh @ h_{t-1} + b_h)
 * <p>
 * Input shape: [seqLen, batch, inputSize]
 * Output shape: [seqLen, batch, hiddenSize]
 */
public class RNN extends Module {

    private int inputSize;
    private int hiddenSize;
    private int numLayers;

    private NdArray[] weightIh;  // Input to hidden weights
    private NdArray[] weightHh;  // Hidden to hidden weights
    private NdArray[] biasH;     // Hidden biases

    private static final class ForwardState {
        List<NdArray> savedHiddenStates;
        List<NdArray> savedInputs;
        List<NdArray> savedOutputs;
        List<NdArray> savedLayerInputs;
        List<NdArray> savedLayerOutputs;
    }

    private final ThreadLocal<ForwardState> forwardState = new ThreadLocal<>();

    /**
     * RNN方法。
     * * @param inputSize int类型参数
     *
     * @param hiddenSize int类型参数
     * @param numLayers  int类型参数
     */
    public RNN(int inputSize, int hiddenSize, int numLayers) {
        if (inputSize <= 0 || hiddenSize <= 0 || numLayers <= 0) {
            throw new IllegalArgumentException("RNN dimensions must be positive");
        }
        this.inputSize = inputSize;
        this.hiddenSize = hiddenSize;
        this.numLayers = numLayers;

        weightIh = new NdArray[numLayers];
        weightHh = new NdArray[numLayers];
        biasH = new NdArray[numLayers];

        for (int layer = 0; layer < numLayers; layer++) {
            // Weight for input: [hiddenSize, inputSize] for first layer, [hiddenSize, hiddenSize] for others
            int inFeatures = (layer == 0) ? inputSize : hiddenSize;
            weightIh[layer] = NdArray.zeros(new Shape(hiddenSize, inFeatures), DType.FLOAT32);
            initXavierUniform(weightIh[layer], inFeatures, hiddenSize);
            registerParameter("weight_ih_l" + layer, weightIh[layer]);

            // Weight for hidden: [hiddenSize, hiddenSize]
            weightHh[layer] = NdArray.zeros(new Shape(hiddenSize, hiddenSize), DType.FLOAT32);
            initXavierUniform(weightHh[layer], hiddenSize, hiddenSize);
            registerParameter("weight_hh_l" + layer, weightHh[layer]);

            // Bias: [hiddenSize]
            biasH[layer] = NdArray.zeros(new Shape(hiddenSize), DType.FLOAT32);
            registerParameter("bias_h_l" + layer, biasH[layer]);
        }
    }

    @Override
    /**
     * forward方法。
     *      * @param input NdArray类型参数
     * @return NdArray类型返回值
     */
    public NdArray forward(NdArray input) {
        if (input.ndim() != 3) {
            throw new IllegalArgumentException("Input must be 3D: [seqLen, batch, inputSize]");
        }
        int seqLen = input.getShape().get(0);
        int batchSize = input.getShape().get(1);
        if (input.getShape().get(2) != inputSize) {
            throw new IllegalArgumentException(
                    "Input feature mismatch: expected " + inputSize + ", got " + input.getShape().get(2));
        }

        forwardState.remove();
        ForwardState state = new ForwardState();
        state.savedHiddenStates = new ArrayList<>();
        state.savedInputs = new ArrayList<>();
        state.savedOutputs = new ArrayList<>();
        state.savedLayerInputs = new ArrayList<>();
        state.savedLayerOutputs = new ArrayList<>();

        // Initialize hidden state to zeros
        NdArray[] h_prev = new NdArray[numLayers];
        for (int layer = 0; layer < numLayers; layer++) {
            h_prev[layer] = NdArray.zeros(new Shape(batchSize, hiddenSize), DType.FLOAT32);
        }

        NdArray[] allOutputs = new NdArray[seqLen];

        for (int t = 0; t < seqLen; t++) {
            // Get input at time t: [batch, inputSize]
            NdArray x_t = sliceInput(input, t, batchSize);

            state.savedInputs.add(x_t.copy());

            NdArray[] h_current = new NdArray[numLayers];
            NdArray currentInput = x_t;

            for (int layer = 0; layer < numLayers; layer++) {
                state.savedHiddenStates.add(h_prev[layer].copy());
                state.savedLayerInputs.add(currentInput.copy());

                // Compute: h_t = tanh(W_ih @ x + W_hh @ h_{t-1} + b_h)
                int inFeatures = (layer == 0) ? inputSize : hiddenSize;

                // matmul(x, W_ih.T): [batch, hiddenSize]
                NdArray wx = matmul(currentInput, weightIh[layer].transpose());

                // matmul(h_prev, W_hh.T): [batch, hiddenSize]
                NdArray wh = matmul(h_prev[layer], weightHh[layer].transpose());

                // Add bias
                NdArray preact = add(wx, wh);
                preact = add(preact, biasH[layer]);

                // tanh activation
                h_current[layer] = tanh(preact);
                state.savedLayerOutputs.add(h_current[layer].copy());

                currentInput = h_current[layer];
            }

            // Output is the hidden state of the last layer
            allOutputs[t] = h_current[numLayers - 1].copy();
            state.savedOutputs.add(allOutputs[t].copy());
            h_prev = h_current;
        }

        // Stack outputs: [seqLen, batch, hiddenSize]
        forwardState.set(state);
        NdArray output = stack(allOutputs, 0);
        return output;
    }

    @Override
    public NdArray backward(NdArray gradOutput) {
        ForwardState state = forwardState.get();
        if (state == null) {
            throw new IllegalStateException("forward must be called before backward");
        }
        if (gradOutput.ndim() != 3
                || gradOutput.getShape().get(0) != state.savedOutputs.size()
                || gradOutput.getShape().get(1) != state.savedHiddenStates.get(0).getShape().get(0)
                || gradOutput.getShape().get(2) != hiddenSize) {
            throw new IllegalArgumentException("gradOutput shape must match RNN output");
        }
        int seqLen = gradOutput.getShape().get(0);
        int batchSize = gradOutput.getShape().get(1);

        NdArray gradInput = NdArray.zeros(new Shape(seqLen, batchSize, inputSize), DType.FLOAT32);

        NdArray[] totalWeightIhGrad = new NdArray[numLayers];
        NdArray[] totalWeightHhGrad = new NdArray[numLayers];
        NdArray[] totalBiasGrad = new NdArray[numLayers];
        for (int layer = 0; layer < numLayers; layer++) {
            totalWeightIhGrad[layer] = NdArray.zeros(weightIh[layer].getShape(), DType.FLOAT32);
            totalWeightHhGrad[layer] = NdArray.zeros(weightHh[layer].getShape(), DType.FLOAT32);
            totalBiasGrad[layer] = NdArray.zeros(biasH[layer].getShape(), DType.FLOAT32);
        }

        NdArray[] dhNext = new NdArray[numLayers];
        for (int layer = 0; layer < numLayers; layer++) {
            dhNext[layer] = NdArray.zeros(new Shape(batchSize, hiddenSize), DType.FLOAT32);
        }

        for (int t = seqLen - 1; t >= 0; t--) {
            NdArray gradOut_t = sliceTimeStep(gradOutput, t, batchSize);
            NdArray dhUpper = gradOut_t; // for the top layer, gradient comes from output
            for (int layer = numLayers - 1; layer >= 0; layer--) {
                int stateIdx = t * numLayers + layer;
                NdArray dh = add(dhUpper, dhNext[layer]);
                NdArray hOut = state.savedLayerOutputs.get(stateIdx);
                NdArray dpreact = elementwiseMul(dh, tanhDerivative(hOut));
                NdArray xLayer = state.savedLayerInputs.get(stateIdx);
                NdArray hPrev = state.savedHiddenStates.get(stateIdx);

                NdArray gwIh = matmul(dpreact.transpose(), xLayer);
                NdArray gwHh = matmul(dpreact.transpose(), hPrev);
                NdArray gb = sum(dpreact, 0);
                addInto(totalWeightIhGrad[layer], gwIh);
                addInto(totalWeightHhGrad[layer], gwHh);
                addInto(totalBiasGrad[layer], gb);

                dhNext[layer] = matmul(dpreact, weightHh[layer]);
                if (layer > 0) {
                    dhUpper = matmul(dpreact, weightIh[layer]);
                } else {
                    NdArray din = matmul(dpreact, weightIh[0]);
                    gradInput = setSliceTimeStep(gradInput, din, t);
                }
            }
        }

        for (int layer = 0; layer < numLayers; layer++) {
            storeGradient("weight_ih_l" + layer, totalWeightIhGrad[layer]);
            storeGradient("weight_hh_l" + layer, totalWeightHhGrad[layer]);
            storeGradient("bias_h_l" + layer, totalBiasGrad[layer]);
        }
        forwardState.remove();
        return gradInput;
    }

    private void addInto(NdArray dst, NdArray src) {
        Object dd = dst.getData();
        Object sd = src.getData();
        int n = dst.size();
        for (int i = 0; i < n; i++) {
            double a = ((Number) com.zifang.util.math.array.Array.get(dd, i)).doubleValue();
            double b = ((Number) com.zifang.util.math.array.Array.get(sd, i)).doubleValue();
            com.zifang.util.math.array.Array.set(dd, i, (float) (a + b));
        }
    }

    // Slice input at time t: returns [batch, inputSize]
    private NdArray sliceInput(NdArray input, int t, int batchSize) {
        NdArray result = NdArray.zeros(new Shape(batchSize, inputSize), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = result.getData();

        int seqLen = input.getShape().get(0);
        int totalCols = input.getShape().get(2);

        for (int b = 0; b < batchSize; b++) {
            for (int i = 0; i < inputSize; i++) {
                int inIdx = (t * batchSize + b) * totalCols + i;
                int outIdx = b * inputSize + i;
                Object val = com.zifang.util.math.array.Array.get(inData, inIdx);
                com.zifang.util.math.array.Array.set(outData, outIdx, val);
            }
        }
        return result;
    }

    // Slice gradOutput at time t: returns [batch, hiddenSize]
    private NdArray sliceTimeStep(NdArray gradOutput, int t, int batchSize) {
        NdArray result = NdArray.zeros(new Shape(batchSize, hiddenSize), DType.FLOAT32);
        Object inData = gradOutput.getData();
        Object outData = result.getData();

        int seqLen = gradOutput.getShape().get(0);
        int totalCols = gradOutput.getShape().get(2);

        for (int b = 0; b < batchSize; b++) {
            for (int i = 0; i < hiddenSize; i++) {
                int inIdx = (t * batchSize + b) * totalCols + i;
                int outIdx = b * hiddenSize + i;
                Object val = com.zifang.util.math.array.Array.get(inData, inIdx);
                com.zifang.util.math.array.Array.set(outData, outIdx, val);
            }
        }
        return result;
    }

    // Set gradient at time t
    private NdArray setSliceTimeStep(NdArray array, NdArray value, int t) {
        int batchSize = array.getShape().get(1);
        int features = array.getShape().get(2);

        NdArray result = array.copy();
        Object outData = result.getData();
        Object inData = value.getData();

        for (int b = 0; b < batchSize; b++) {
            for (int i = 0; i < features; i++) {
                int outIdx = (t * batchSize + b) * features + i;
                int inIdx = b * features + i;
                Object val = com.zifang.util.math.array.Array.get(inData, inIdx);
                com.zifang.util.math.array.Array.set(outData, outIdx, val);
            }
        }
        return result;
    }

    // Tanh derivative given tanh output h: 1 - h^2
    private NdArray tanhDerivative(NdArray tanhOutput) {
        NdArray output = NdArray.zeros(tanhOutput.getShape(), DType.FLOAT32);
        Object inData = tanhOutput.getData();
        Object outData = output.getData();
        int size = tanhOutput.size();
        for (int i = 0; i < size; i++) {
            double h = ((Number) com.zifang.util.math.array.Array.get(inData, i)).doubleValue();
            com.zifang.util.math.array.Array.set(outData, i, (float) (1.0 - h * h));
        }
        return output;
    }

    // Helper: matrix multiplication (batch, m, k) @ (k, n) -> (batch, m, n)
    private NdArray matmul(NdArray a, NdArray b) {
        if (a.ndim() == 2 && b.ndim() == 2) {
            int m = a.getShape().get(0);
            int k = a.getShape().get(1);
            int n = b.getShape().get(1);

            NdArray result = NdArray.zeros(new Shape(m, n), DType.FLOAT32);
            Object aData = a.getData();
            Object bData = b.getData();
            Object cData = result.getData();

            for (int i = 0; i < m; i++) {
                for (int j = 0; j < n; j++) {
                    float sum = 0.0f;
                    for (int l = 0; l < k; l++) {
                        float aVal = ((Number) com.zifang.util.math.array.Array.get(aData, i * k + l)).floatValue();
                        float bVal = ((Number) com.zifang.util.math.array.Array.get(bData, l * n + j)).floatValue();
                        sum += aVal * bVal;
                    }
                    com.zifang.util.math.array.Array.set(cData, i * n + j, sum);
                }
            }
            return result;
        }
        throw new IllegalArgumentException("matmul only supports 2D matrices");
    }

    // Helper: element-wise tanh
    private NdArray tanh(NdArray input) {
        NdArray output = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        int size = input.size();

        for (int i = 0; i < size; i++) {
            float val = ((Number) com.zifang.util.math.array.Array.get(inData, i)).floatValue();
            com.zifang.util.math.array.Array.set(outData, i, (float) Math.tanh(val));
        }
        return output;
    }

    // Helper: element-wise multiplication
    private NdArray elementwiseMul(NdArray a, NdArray b) {
        if (!a.getShape().equals(b.getShape())) {
            throw new IllegalArgumentException("Shape mismatch: " + a.getShape() + " vs " + b.getShape());
        }

        NdArray result = NdArray.zeros(a.getShape(), DType.FLOAT32);
        Object aData = a.getData();
        Object bData = b.getData();
        Object cData = result.getData();
        int size = a.size();

        for (int i = 0; i < size; i++) {
            float aVal = ((Number) com.zifang.util.math.array.Array.get(aData, i)).floatValue();
            float bVal = ((Number) com.zifang.util.math.array.Array.get(bData, i)).floatValue();
            com.zifang.util.math.array.Array.set(cData, i, aVal * bVal);
        }
        return result;
    }

    // Helper: element-wise addition with broadcasting
    private NdArray add(NdArray a, NdArray b) {
        Shape shapeA = a.getShape();
        Shape shapeB = b.getShape();

        if (shapeA.equals(shapeB)) {
            NdArray result = NdArray.zeros(shapeA, DType.FLOAT32);
            Object aData = a.getData();
            Object bData = b.getData();
            Object cData = result.getData();
            int size = a.size();

            for (int i = 0; i < size; i++) {
                float aVal = ((Number) com.zifang.util.math.array.Array.get(aData, i)).floatValue();
                float bVal = ((Number) com.zifang.util.math.array.Array.get(bData, i)).floatValue();
                com.zifang.util.math.array.Array.set(cData, i, aVal + bVal);
            }
            return result;
        }

        // Bias broadcasting: [batch, hiddenSize] + [hiddenSize] -> [batch, hiddenSize]
        if (a.ndim() == 2 && b.ndim() == 1 && shapeA.get(1) == shapeB.get(0)) {
            int batchSize = shapeA.get(0);
            int hiddenSize = shapeA.get(1);

            NdArray result = NdArray.zeros(shapeA, DType.FLOAT32);
            Object aData = a.getData();
            Object bData = b.getData();
            Object cData = result.getData();

            for (int i = 0; i < batchSize; i++) {
                for (int j = 0; j < hiddenSize; j++) {
                    float aVal = ((Number) com.zifang.util.math.array.Array.get(aData, i * hiddenSize + j)).floatValue();
                    float bVal = ((Number) com.zifang.util.math.array.Array.get(bData, j)).floatValue();
                    com.zifang.util.math.array.Array.set(cData, i * hiddenSize + j, aVal + bVal);
                }
            }
            return result;
        }

        throw new IllegalArgumentException("Cannot add arrays with shapes " + shapeA + " and " + shapeB);
    }

    // Helper: sum over axis
    private NdArray sum(NdArray input, int axis) {
        if (axis == 0) {
            int rows = input.getShape().get(0);
            int cols = input.getShape().get(1);
            NdArray result = NdArray.zeros(new Shape(cols), DType.FLOAT32);
            Object inData = input.getData();
            Object outData = result.getData();

            for (int j = 0; j < cols; j++) {
                float sum = 0.0f;
                for (int i = 0; i < rows; i++) {
                    float val = ((Number) com.zifang.util.math.array.Array.get(inData, i * cols + j)).floatValue();
                    sum += val;
                }
                com.zifang.util.math.array.Array.set(outData, j, sum);
            }
            return result;
        }
        if (axis == 1) {
            int rows = input.getShape().get(0);
            int cols = input.getShape().get(1);
            NdArray result = NdArray.zeros(new Shape(rows), DType.FLOAT32);
            Object inData = input.getData();
            Object outData = result.getData();
            for (int i = 0; i < rows; i++) {
                float sum = 0.0f;
                for (int j = 0; j < cols; j++) {
                    sum += ((Number) com.zifang.util.math.array.Array.get(inData, i * cols + j)).floatValue();
                }
                com.zifang.util.math.array.Array.set(outData, i, sum);
            }
            return result;
        }
        throw new IllegalArgumentException("Sum axis " + axis + " not supported, expected 0 or 1");
    }

    // Helper: stack arrays along axis
    private NdArray stack(NdArray[] arrays, int axis) {
        if (arrays.length == 0) throw new IllegalArgumentException("Empty array");

        int seqLen = arrays.length;
        int batchSize = arrays[0].getShape().get(0);
        int hiddenSize = arrays[0].getShape().get(1);

        NdArray result = NdArray.zeros(new Shape(seqLen, batchSize, hiddenSize), DType.FLOAT32);
        Object outData = result.getData();

        for (int t = 0; t < seqLen; t++) {
            Object inData = arrays[t].getData();
            for (int i = 0; i < batchSize * hiddenSize; i++) {
                com.zifang.util.math.array.Array.set(outData, t * batchSize * hiddenSize + i,
                        com.zifang.util.math.array.Array.get(inData, i));
            }
        }
        return result;
    }
}
