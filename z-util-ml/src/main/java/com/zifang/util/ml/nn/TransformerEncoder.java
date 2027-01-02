package com.zifang.util.ml.nn;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;

import java.util.ArrayList;
import java.util.List;

/**
 * Simplified Transformer Encoder implementation.
 * <p>
 * Architecture:
 * - Multi-head self-attention
 * - Feed-forward network
 * - Add &amp; Norm after each sublayer
 * - Positional encoding
 * <p>
 * Input shape: [seqLen, batch, dModel]
 * Output shape: [seqLen, batch, dModel]
 */
public class TransformerEncoder extends Module {

    private int dModel;
    private int nhead;
    private int dimFeedforward;
    private int numLayers;
    private double dropout;

    private NdArray[] Wq;
    private NdArray[] Wk;
    private NdArray[] Wv;
    private NdArray[] Wo;

    private NdArray[] ffLinear1Weight;
    private NdArray[] ffLinear1Bias;
    private NdArray[] ffLinear2Weight;
    private NdArray[] ffLinear2Bias;

    private NdArray[] gamma1;
    private NdArray[] beta1;
    private NdArray[] gamma2;
    private NdArray[] beta2;

    private int dK;
    private int attDim;

    private static class LayerCache {
        NdArray xIn;
        NdArray q;
        NdArray k;
        NdArray v;
        NdArray attProbs;
        NdArray attConcat;
        NdArray preNorm1;
        NdArray norm1;
        NdArray hiddenPreRelu;
        NdArray hidden;
        NdArray ffnOut;
        NdArray preNorm2;
    }

    private final ThreadLocal<List<LayerCache>> forwardCaches = new ThreadLocal<>();

    public TransformerEncoder(int dModel, int nhead, int dimFeedforward, int numLayers, double dropout) {
        if (dModel <= 0 || nhead <= 0 || dimFeedforward <= 0 || numLayers <= 0) {
            throw new IllegalArgumentException("Transformer dimensions must be positive");
        }
        if (dModel % nhead != 0) {
            throw new IllegalArgumentException("dModel must be divisible by nhead");
        }
        this.dModel = dModel;
        this.nhead = nhead;
        this.dimFeedforward = dimFeedforward;
        this.numLayers = numLayers;
        this.dropout = dropout;
        this.dK = dModel / nhead;
        this.attDim = dK * nhead;

        Wq = new NdArray[numLayers];
        Wk = new NdArray[numLayers];
        Wv = new NdArray[numLayers];
        Wo = new NdArray[numLayers];

        ffLinear1Weight = new NdArray[numLayers];
        ffLinear1Bias = new NdArray[numLayers];
        ffLinear2Weight = new NdArray[numLayers];
        ffLinear2Bias = new NdArray[numLayers];

        gamma1 = new NdArray[numLayers];
        beta1 = new NdArray[numLayers];
        gamma2 = new NdArray[numLayers];
        beta2 = new NdArray[numLayers];

        for (int layer = 0; layer < numLayers; layer++) {
            Wq[layer] = NdArray.zeros(new Shape(dModel, attDim), DType.FLOAT32);
            initXavierUniform(Wq[layer], dModel, attDim);
            registerParameter("Wq_" + layer, Wq[layer]);

            Wk[layer] = NdArray.zeros(new Shape(dModel, attDim), DType.FLOAT32);
            initXavierUniform(Wk[layer], dModel, attDim);
            registerParameter("Wk_" + layer, Wk[layer]);

            Wv[layer] = NdArray.zeros(new Shape(dModel, attDim), DType.FLOAT32);
            initXavierUniform(Wv[layer], dModel, attDim);
            registerParameter("Wv_" + layer, Wv[layer]);

            Wo[layer] = NdArray.zeros(new Shape(attDim, dModel), DType.FLOAT32);
            initXavierUniform(Wo[layer], attDim, dModel);
            registerParameter("Wo_" + layer, Wo[layer]);

            ffLinear1Weight[layer] = NdArray.zeros(new Shape(dModel, dimFeedforward), DType.FLOAT32);
            initXavierUniform(ffLinear1Weight[layer], dModel, dimFeedforward);
            registerParameter("ff1_w_" + layer, ffLinear1Weight[layer]);

            ffLinear1Bias[layer] = NdArray.zeros(new Shape(dimFeedforward), DType.FLOAT32);
            registerParameter("ff1_b_" + layer, ffLinear1Bias[layer]);

            ffLinear2Weight[layer] = NdArray.zeros(new Shape(dimFeedforward, dModel), DType.FLOAT32);
            initXavierUniform(ffLinear2Weight[layer], dimFeedforward, dModel);
            registerParameter("ff2_w_" + layer, ffLinear2Weight[layer]);

            ffLinear2Bias[layer] = NdArray.zeros(new Shape(dModel), DType.FLOAT32);
            registerParameter("ff2_b_" + layer, ffLinear2Bias[layer]);

            gamma1[layer] = NdArray.ones(new Shape(dModel), DType.FLOAT32);
            registerParameter("gamma1_" + layer, gamma1[layer]);

            beta1[layer] = NdArray.zeros(new Shape(dModel), DType.FLOAT32);
            registerParameter("beta1_" + layer, beta1[layer]);

            gamma2[layer] = NdArray.ones(new Shape(dModel), DType.FLOAT32);
            registerParameter("gamma2_" + layer, gamma2[layer]);

            beta2[layer] = NdArray.zeros(new Shape(dModel), DType.FLOAT32);
            registerParameter("beta2_" + layer, beta2[layer]);
        }
    }

    @Override
    public NdArray forward(NdArray src) {
        if (src.ndim() != 3 || src.getShape().get(2) != dModel) {
            throw new IllegalArgumentException("Expected input shape [seqLen, batch, " + dModel + "], got " + src.getShape());
        }
        int seqLen = src.getShape().get(0);
        int batchSize = src.getShape().get(1);
        if (seqLen <= 0 || batchSize <= 0) {
            throw new IllegalArgumentException("seqLen and batch must be positive");
        }

        List<LayerCache> caches = new ArrayList<>();
        forwardCaches.remove();
        NdArray x = addPositionalEncoding(src);

        for (int layer = 0; layer < numLayers; layer++) {
            LayerCache cache = new LayerCache();
            cache.xIn = x.copy();

            NdArray qRaw = matmul(x, Wq[layer]);
            NdArray kRaw = matmul(x, Wk[layer]);
            NdArray vRaw = matmul(x, Wv[layer]);

            NdArray q = reshapeToMultiHead(qRaw, seqLen, batchSize);
            NdArray k = reshapeToMultiHead(kRaw, seqLen, batchSize);
            NdArray v = reshapeToMultiHead(vRaw, seqLen, batchSize);

            NdArray probs = attentionWeights(q, k);
            NdArray attConcat = attentionApply(probs, v);

            NdArray concatOutput = matmul(attConcat, Wo[layer]);
            NdArray preNorm1 = add(concatOutput, x);
            NdArray attentionNorm = layerNorm(preNorm1, gamma1[layer], beta1[layer]);

            NdArray hiddenPreRelu = add(matmul(attentionNorm, ffLinear1Weight[layer]), ffLinear1Bias[layer]);
            NdArray hidden = relu(hiddenPreRelu);
            NdArray ffnOutput = add(matmul(hidden, ffLinear2Weight[layer]), ffLinear2Bias[layer]);

            NdArray preNorm2 = add(ffnOutput, attentionNorm);
            x = layerNorm(preNorm2, gamma2[layer], beta2[layer]);

            cache.q = q;
            cache.k = k;
            cache.v = v;
            cache.attProbs = probs;
            cache.attConcat = attConcat;
            cache.preNorm1 = preNorm1;
            cache.norm1 = attentionNorm;
            cache.hiddenPreRelu = hiddenPreRelu;
            cache.hidden = hidden;
            cache.ffnOut = ffnOutput;
            cache.preNorm2 = preNorm2;
            caches.add(cache);
        }

        forwardCaches.set(caches);
        return x;
    }

    @Override
    public NdArray backward(NdArray gradOutput) {
        List<LayerCache> caches = forwardCaches.get();
        if (caches == null || caches.size() != numLayers) {
            throw new IllegalStateException("backward called before forward");
        }
        if (gradOutput.ndim() != 3 || gradOutput.getShape().get(2) != dModel) {
            throw new IllegalArgumentException("Expected gradOutput shape [seqLen, batch, " + dModel + "], got " + gradOutput.getShape());
        }
        int seqLen = gradOutput.getShape().get(0);
        int batchSize = gradOutput.getShape().get(1);
        int m = seqLen * batchSize;

        NdArray dX = gradOutput.copy();
        for (int layer = numLayers - 1; layer >= 0; layer--) {
            LayerCache c = caches.get(layer);

            // Add & Norm (FFN)
            NdArray dGamma2 = zeros1D(dModel);
            NdArray dBeta2 = zeros1D(dModel);
            NdArray dPreNorm2 = layerNormBackward(c.preNorm2, dX, gamma2[layer], dGamma2, dBeta2);
            NdArray dFfnOut = dPreNorm2;
            NdArray dNorm1 = dPreNorm2.copy();

            // FFN: ffnOut = hidden @ W2 + b2, hidden = relu(norm1 @ W1 + b1)
            NdArray dW2 = zerosShape(dimFeedforward, dModel);
            NdArray db2 = zeros1D(dModel);
            NdArray dHiddenPre = zerosShape(seqLen, batchSize, dimFeedforward);
            NdArray dW1 = zerosShape(dModel, dimFeedforward);
            NdArray db1 = zeros1D(dimFeedforward);
            NdArray dNorm1FromFfn = zerosShape(seqLen, batchSize, dModel);

            for (int row = 0; row < m; row++) {
                for (int i = 0; i < dimFeedforward; i++) {
                    double h = getD(c.hidden.getData(), row * dimFeedforward + i);
                    if (h != 0.0) {
                        for (int j = 0; j < dModel; j++) {
                            addTo(dW2, i * dModel + j, h * getD(dFfnOut.getData(), row * dModel + j));
                        }
                    }
                }
            }
            for (int row = 0; row < m; row++) {
                for (int j = 0; j < dModel; j++) {
                    addTo(db2, j, getD(dFfnOut.getData(), row * dModel + j));
                }
                for (int i = 0; i < dimFeedforward; i++) {
                    double sum = 0.0;
                    for (int j = 0; j < dModel; j++) {
                        sum += getD(dFfnOut.getData(), row * dModel + j)
                                * getD(ffLinear2Weight[layer].getData(), i * dModel + j);
                    }
                    if (getD(c.hiddenPreRelu.getData(), row * dimFeedforward + i) > 0.0) {
                        setD(dHiddenPre.getData(), row * dimFeedforward + i, sum);
                    }
                }
            }
            for (int row = 0; row < m; row++) {
                for (int i = 0; i < dimFeedforward; i++) {
                    double v = getD(dHiddenPre.getData(), row * dimFeedforward + i);
                    if (v != 0.0) {
                        addTo(db1, i, v);
                        for (int k = 0; k < dModel; k++) {
                            addTo(dW1, k * dimFeedforward + i,
                                    getD(c.norm1.getData(), row * dModel + k) * v);
                        }
                    }
                }
            }
            for (int row = 0; row < m; row++) {
                for (int k = 0; k < dModel; k++) {
                    double sum = 0.0;
                    for (int i = 0; i < dimFeedforward; i++) {
                        sum += getD(dHiddenPre.getData(), row * dimFeedforward + i)
                                * getD(ffLinear1Weight[layer].getData(), k * dimFeedforward + i);
                    }
                    setD(dNorm1FromFfn.getData(), row * dModel + k, sum);
                }
            }
            addInPlace(dNorm1, dNorm1FromFfn);

            // Add & Norm (attention)
            NdArray dGamma1 = zeros1D(dModel);
            NdArray dBeta1 = zeros1D(dModel);
            NdArray dPreNorm1 = layerNormBackward(c.preNorm1, dNorm1, gamma1[layer], dGamma1, dBeta1);
            NdArray dConcatOut = dPreNorm1;
            NdArray dXResidual = dPreNorm1.copy();

            // Output projection Wo
            NdArray dWo = zerosShape(attDim, dModel);
            NdArray dAttConcat = zerosShape(seqLen, batchSize, attDim);
            for (int row = 0; row < m; row++) {
                for (int i = 0; i < attDim; i++) {
                    double a = getD(c.attConcat.getData(), row * attDim + i);
                    if (a != 0.0) {
                        for (int j = 0; j < dModel; j++) {
                            addTo(dWo, i * dModel + j, a * getD(dConcatOut.getData(), row * dModel + j));
                        }
                    }
                }
                for (int i = 0; i < attDim; i++) {
                    double sum = 0.0;
                    for (int j = 0; j < dModel; j++) {
                        sum += getD(dConcatOut.getData(), row * dModel + j)
                                * getD(Wo[layer].getData(), i * dModel + j);
                    }
                    setD(dAttConcat.getData(), row * attDim + i, sum);
                }
            }

            // Multi-head attention backward
            NdArray[] dQKV = attentionBackward(c.q, c.k, c.v, c.attProbs, dAttConcat, seqLen, batchSize);
            NdArray dQProj = dQKV[0];
            NdArray dKProj = dQKV[1];
            NdArray dVProj = dQKV[2];

            // Q/K/V projections
            NdArray dWq = zerosShape(dModel, attDim);
            NdArray dWk = zerosShape(dModel, attDim);
            NdArray dWv = zerosShape(dModel, attDim);
            NdArray dXProj = zerosShape(seqLen, batchSize, dModel);
            projectionBackward(c.xIn, dQProj, Wq[layer], dWq, dXProj);
            projectionBackward(c.xIn, dKProj, Wk[layer], dWk, dXProj);
            projectionBackward(c.xIn, dVProj, Wv[layer], dWv, dXProj);

            NdArray dXLayer = dXResidual;
            addInPlace(dXLayer, dXProj);
            dX = dXLayer;

            // Store gradients
            storeGradient("Wq_" + layer, dWq);
            storeGradient("Wk_" + layer, dWk);
            storeGradient("Wv_" + layer, dWv);
            storeGradient("Wo_" + layer, dWo);
            storeGradient("ff1_w_" + layer, dW1);
            storeGradient("ff1_b_" + layer, db1);
            storeGradient("ff2_w_" + layer, dW2);
            storeGradient("ff2_b_" + layer, db2);
            storeGradient("gamma1_" + layer, dGamma1);
            storeGradient("beta1_" + layer, dBeta1);
            storeGradient("gamma2_" + layer, dGamma2);
            storeGradient("beta2_" + layer, dBeta2);
        }
        // Positional encoding is an additive constant, so its derivative is identity.
        forwardCaches.remove();
        return dX;
    }

    private NdArray[] attentionBackward(NdArray q, NdArray k, NdArray v, NdArray probs,
                                       NdArray dAttConcat, int seqLen, int batchSize) {
        NdArray dProbs = NdArray.zeros(probs.getShape(), DType.FLOAT32);
        NdArray dV = NdArray.zeros(v.getShape(), DType.FLOAT32);
        Object qData = q.getData();
        Object kData = k.getData();
        Object vData = v.getData();
        Object pData = probs.getData();
        Object dpData = dProbs.getData();
        Object dvData = dV.getData();
        Object dOutData = dAttConcat.getData();

        for (int i = 0; i < seqLen; i++) {
            for (int b = 0; b < batchSize; b++) {
                for (int h = 0; h < nhead; h++) {
                    for (int kk = 0; kk < dK; kk++) {
                        int outIdx = (i * batchSize + b) * attDim + h * dK + kk;
                        double dOut = getD(dOutData, outIdx);
                        if (dOut == 0.0) {
                            continue;
                        }
                        for (int j = 0; j < seqLen; j++) {
                            int pIdx = ((i * seqLen + j) * batchSize + b) * nhead + h;
                            int vIdx = ((j * batchSize + b) * nhead + h) * dK + kk;
                            addTo(dProbs, pIdx, dOut * getD(vData, vIdx));
                            addTo(dV, vIdx, getD(pData, pIdx) * dOut);
                        }
                    }
                }
            }
        }

        // Softmax backward over key dimension j
        NdArray dScores = NdArray.zeros(probs.getShape(), DType.FLOAT32);
        Object dsData = dScores.getData();
        double invSqrtDk = 1.0 / Math.sqrt(dK);
        for (int i = 0; i < seqLen; i++) {
            for (int b = 0; b < batchSize; b++) {
                for (int h = 0; h < nhead; h++) {
                    double dot = 0.0;
                    for (int j = 0; j < seqLen; j++) {
                        int pIdx = ((i * seqLen + j) * batchSize + b) * nhead + h;
                        dot += getD(pData, pIdx) * getD(dpData, pIdx);
                    }
                    for (int j = 0; j < seqLen; j++) {
                        int pIdx = ((i * seqLen + j) * batchSize + b) * nhead + h;
                        double p = getD(pData, pIdx);
                        double ds = p * (getD(dpData, pIdx) - dot) * invSqrtDk;
                        setD(dsData, pIdx, ds);
                    }
                }
            }
        }

        NdArray dQraw = NdArray.zeros(q.getShape(), DType.FLOAT32);
        NdArray dKraw = NdArray.zeros(k.getShape(), DType.FLOAT32);
        Object dqData = dQraw.getData();
        Object dkData = dKraw.getData();
        for (int i = 0; i < seqLen; i++) {
            for (int j = 0; j < seqLen; j++) {
                for (int b = 0; b < batchSize; b++) {
                    for (int h = 0; h < nhead; h++) {
                        int sIdx = ((i * seqLen + j) * batchSize + b) * nhead + h;
                        double ds = getD(dsData, sIdx);
                        if (ds == 0.0) {
                            continue;
                        }
                        for (int kk = 0; kk < dK; kk++) {
                            int qIdx = ((i * batchSize + b) * nhead + h) * dK + kk;
                            int kIdx = ((j * batchSize + b) * nhead + h) * dK + kk;
                            addTo(dQraw, qIdx, ds * getD(kData, kIdx));
                            addTo(dKraw, kIdx, ds * getD(qData, qIdx));
                        }
                    }
                }
            }
        }

        return new NdArray[]{flattenHeads(dQraw, seqLen, batchSize), flattenHeads(dKraw, seqLen, batchSize),
                flattenHeads(dV, seqLen, batchSize)};
    }

    private NdArray flattenHeads(NdArray multiHead, int seqLen, int batchSize) {
        // [seqLen, batch, nhead, dK] flat layout is identical to [seqLen, batch, attDim]
        NdArray result = NdArray.zeros(new Shape(seqLen, batchSize, attDim), DType.FLOAT32);
        Object src = multiHead.getData();
        Object dst = result.getData();
        int size = result.size();
        for (int i = 0; i < size; i++) {
            setD(dst, i, getD(src, i));
        }
        return result;
    }

    private NdArray layerNormBackward(NdArray input, NdArray gradOut, NdArray gamma,
                                     NdArray gammaGrad, NdArray betaGrad) {
        Shape shape = input.getShape();
        int seqLen = shape.get(0);
        int batchSize = shape.get(1);
        int dim = shape.get(2);
        NdArray dx = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object inData = input.getData();
        Object gData = gradOut.getData();
        Object gammaData = gamma.getData();
        Object dxData = dx.getData();

        for (int b = 0; b < batchSize; b++) {
            for (int i = 0; i < seqLen; i++) {
                int base = (i * batchSize + b) * dim;
                double mean = 0.0;
                for (int j = 0; j < dim; j++) {
                    mean += getD(inData, base + j);
                }
                mean /= dim;
                double variance = 0.0;
                for (int j = 0; j < dim; j++) {
                    double d = getD(inData, base + j) - mean;
                    variance += d * d;
                }
                variance /= dim;
                double std = Math.sqrt(variance + 1e-8);

                double meanDy = 0.0;
                double meanDyX = 0.0;
                for (int j = 0; j < dim; j++) {
                    double xNorm = (getD(inData, base + j) - mean) / std;
                    double dy = getD(gData, base + j) * getD(gammaData, j);
                    meanDy += dy;
                    meanDyX += dy * xNorm;
                }
                meanDy /= dim;
                meanDyX /= dim;

                for (int j = 0; j < dim; j++) {
                    double xNorm = (getD(inData, base + j) - mean) / std;
                    double go = getD(gData, base + j);
                    double dy = go * getD(gammaData, j);
                    double val = (dy - meanDy - xNorm * meanDyX) / std;
                    setD(dxData, base + j, val);
                    addTo(gammaGrad, j, go * xNorm);
                    addTo(betaGrad, j, go);
                }
            }
        }
        return dx;
    }

    private void projectionBackward(NdArray x, NdArray dProj, NdArray weight, NdArray dWeight, NdArray dX) {
        int seqLen = x.getShape().get(0);
        int batchSize = x.getShape().get(1);
        int m = seqLen * batchSize;
        Object xData = x.getData();
        Object dpData = dProj.getData();
        Object wData = weight.getData();

        for (int row = 0; row < m; row++) {
            for (int i = 0; i < dModel; i++) {
                double xv = getD(xData, row * dModel + i);
                if (xv == 0.0) {
                    continue;
                }
                for (int j = 0; j < attDim; j++) {
                    addTo(dWeight, i * attDim + j, xv * getD(dpData, row * attDim + j));
                }
            }
        }
        for (int row = 0; row < m; row++) {
            for (int i = 0; i < dModel; i++) {
                double sum = 0.0;
                for (int j = 0; j < attDim; j++) {
                    sum += getD(dpData, row * attDim + j) * getD(wData, i * attDim + j);
                }
                addTo(dX, row * dModel + i, sum);
            }
        }
    }

    private static double getD(Object data, int idx) {
        return ((Number) com.zifang.util.math.array.Array.get(data, idx)).doubleValue();
    }

    private static void setD(Object data, int idx, double value) {
        com.zifang.util.math.array.Array.set(data, idx, (float) value);
    }

    private static void addTo(NdArray arr, int idx, double delta) {
        Object data = arr.getData();
        setD(data, idx, getD(data, idx) + delta);
    }

    private void addInPlace(NdArray target, NdArray other) {
        Object td = target.getData();
        Object od = other.getData();
        int size = target.size();
        for (int i = 0; i < size; i++) {
            setD(td, i, getD(td, i) + getD(od, i));
        }
    }

    private NdArray zerosShape(int... dims) {
        int[] shape = new int[dims.length];
        System.arraycopy(dims, 0, shape, 0, dims.length);
        return NdArray.zeros(new Shape(shape), DType.FLOAT32);
    }

    private NdArray zeros1D(int n) {
        return NdArray.zeros(new Shape(n), DType.FLOAT32);
    }

    private NdArray reshapeToMultiHead(NdArray input, int seqLen, int batchSize) {
        NdArray output = NdArray.zeros(new Shape(seqLen, batchSize, nhead, dK), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        for (int i = 0; i < seqLen; i++) {
            for (int b = 0; b < batchSize; b++) {
                for (int h = 0; h < nhead; h++) {
                    for (int k = 0; k < dK; k++) {
                        int inIdx = (i * batchSize + b) * attDim + h * dK + k;
                        int outIdx = ((i * batchSize + b) * nhead + h) * dK + k;
                        setD(outData, outIdx, getD(inData, inIdx));
                    }
                }
            }
        }
        return output;
    }

    private NdArray attentionWeights(NdArray q, NdArray k) {
        int seqLen = q.getShape().get(0);
        int batchSize = q.getShape().get(1);
        NdArray scores = NdArray.zeros(new Shape(seqLen, seqLen, batchSize, nhead), DType.FLOAT32);
        Object qData = q.getData();
        Object kData = k.getData();
        Object sData = scores.getData();
        double scale = 1.0 / Math.sqrt(dK);
        for (int i = 0; i < seqLen; i++) {
            for (int j = 0; j < seqLen; j++) {
                for (int b = 0; b < batchSize; b++) {
                    for (int h = 0; h < nhead; h++) {
                        double sum = 0.0;
                        for (int kk = 0; kk < dK; kk++) {
                            int qIdx = ((i * batchSize + b) * nhead + h) * dK + kk;
                            int kIdx = ((j * batchSize + b) * nhead + h) * dK + kk;
                            sum += getD(qData, qIdx) * getD(kData, kIdx);
                        }
                        int sIdx = ((i * seqLen + j) * batchSize + b) * nhead + h;
                        setD(sData, sIdx, sum * scale);
                    }
                }
            }
        }
        return softmax(scores);
    }

    private NdArray attentionApply(NdArray probs, NdArray v) {
        int seqLen = v.getShape().get(0);
        int batchSize = v.getShape().get(1);
        NdArray output = NdArray.zeros(new Shape(seqLen, batchSize, nhead, dK), DType.FLOAT32);
        Object pData = probs.getData();
        Object vData = v.getData();
        Object outData = output.getData();
        for (int i = 0; i < seqLen; i++) {
            for (int b = 0; b < batchSize; b++) {
                for (int h = 0; h < nhead; h++) {
                    for (int kk = 0; kk < dK; kk++) {
                        double sum = 0.0;
                        for (int j = 0; j < seqLen; j++) {
                            int aIdx = ((i * seqLen + j) * batchSize + b) * nhead + h;
                            int vIdx = ((j * batchSize + b) * nhead + h) * dK + kk;
                            sum += getD(pData, aIdx) * getD(vData, vIdx);
                        }
                        int outIdx = ((i * batchSize + b) * nhead + h) * dK + kk;
                        setD(outData, outIdx, sum);
                    }
                }
            }
        }
        return flattenHeads(output, seqLen, batchSize);
    }

    private NdArray softmax(NdArray input) {
        int seqLen = input.getShape().get(0);
        int keyDim = input.getShape().get(1);
        int batchSize = input.getShape().get(2);
        int heads = input.getShape().get(3);
        NdArray output = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        for (int i = 0; i < seqLen; i++) {
            for (int b = 0; b < batchSize; b++) {
                for (int h = 0; h < heads; h++) {
                    double maxVal = Double.NEGATIVE_INFINITY;
                    for (int j = 0; j < keyDim; j++) {
                        int idx = ((i * keyDim + j) * batchSize + b) * heads + h;
                        maxVal = Math.max(maxVal, getD(inData, idx));
                    }
                    double sum = 0.0;
                    double[] expVals = new double[keyDim];
                    for (int j = 0; j < keyDim; j++) {
                        int idx = ((i * keyDim + j) * batchSize + b) * heads + h;
                        expVals[j] = Math.exp(getD(inData, idx) - maxVal);
                        sum += expVals[j];
                    }
                    for (int j = 0; j < keyDim; j++) {
                        int idx = ((i * keyDim + j) * batchSize + b) * heads + h;
                        setD(outData, idx, expVals[j] / sum);
                    }
                }
            }
        }
        return output;
    }

    private NdArray relu(NdArray input) {
        NdArray output = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        int size = input.size();
        for (int i = 0; i < size; i++) {
            double val = getD(inData, i);
            setD(outData, i, Math.max(0.0, val));
        }
        return output;
    }

    private NdArray layerNorm(NdArray input, NdArray gamma, NdArray beta) {
        Shape shape = input.getShape();
        int seqLen = shape.get(0);
        int batchSize = shape.get(1);
        int dim = shape.get(2);
        NdArray output = NdArray.zeros(shape, DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        Object gammaData = gamma.getData();
        Object betaData = beta.getData();
        for (int b = 0; b < batchSize; b++) {
            for (int i = 0; i < seqLen; i++) {
                int base = (i * batchSize + b) * dim;
                double mean = 0.0;
                for (int j = 0; j < dim; j++) {
                    mean += getD(inData, base + j);
                }
                mean /= dim;
                double variance = 0.0;
                for (int j = 0; j < dim; j++) {
                    double d = getD(inData, base + j) - mean;
                    variance += d * d;
                }
                variance /= dim;
                double std = Math.sqrt(variance + 1e-8);
                for (int j = 0; j < dim; j++) {
                    double normalized = (getD(inData, base + j) - mean) / std;
                    double val = getD(gammaData, j) * normalized + getD(betaData, j);
                    setD(outData, base + j, val);
                }
            }
        }
        return output;
    }

    private NdArray addPositionalEncoding(NdArray input) {
        int seqLen = input.getShape().get(0);
        int batchSize = input.getShape().get(1);
        NdArray output = input.copy();
        Object inData = input.getData();
        Object outData = output.getData();
        for (int pos = 0; pos < seqLen; pos++) {
            for (int i = 0; i < dModel; i++) {
                double angle = pos / Math.pow(10000, (2.0 * (i / 2)) / dModel);
                double pe = (i % 2 == 0) ? Math.sin(angle) : Math.cos(angle);
                for (int b = 0; b < batchSize; b++) {
                    int idx = (pos * batchSize + b) * dModel + i;
                    setD(outData, idx, getD(inData, idx) + pe);
                }
            }
        }
        return output;
    }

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
                    double sum = 0.0;
                    for (int l = 0; l < k; l++) {
                        sum += getD(aData, i * k + l) * getD(bData, l * n + j);
                    }
                    setD(cData, i * n + j, sum);
                }
            }
            return result;
        } else if (a.ndim() == 3 && b.ndim() == 2) {
            int seqLen = a.getShape().get(0);
            int batch = a.getShape().get(1);
            int k = a.getShape().get(2);
            int n = b.getShape().get(1);
            int m = seqLen * batch;
            NdArray result = NdArray.zeros(new Shape(seqLen, batch, n), DType.FLOAT32);
            Object aData = a.getData();
            Object bData = b.getData();
            Object cData = result.getData();
            for (int row = 0; row < m; row++) {
                for (int j = 0; j < n; j++) {
                    double sum = 0.0;
                    for (int l = 0; l < k; l++) {
                        sum += getD(aData, row * k + l) * getD(bData, l * n + j);
                    }
                    setD(cData, row * n + j, sum);
                }
            }
            return result;
        }
        throw new IllegalArgumentException("matmul only supports 2D or 3D@2D matrices, got a.ndim=" + a.ndim() + ", b.ndim=" + b.ndim());
    }

    private NdArray add(NdArray a, NdArray b) {
        Shape shapeA = a.getShape();
        Shape shapeB = b.getShape();
        if (shapeA.equals(shapeB)) {
            return addNoBroadcast(a, b);
        }
        int da = shapeA.ndim();
        int db = shapeB.ndim();
        int nd = Math.max(da, db);
        int[] outDims = new int[nd];
        int[] stridesA = new int[nd];
        int[] stridesB = new int[nd];
        int sA = 1;
        int sB = 1;
        for (int d = nd - 1; d >= 0; d--) {
            int ia = d - (nd - da);
            int ib = d - (nd - db);
            int va = ia >= 0 ? shapeA.get(ia) : 1;
            int vb = ib >= 0 ? shapeB.get(ib) : 1;
            if (va != vb && va != 1 && vb != 1) {
                throw new IllegalArgumentException("Cannot broadcast shapes " + shapeA + " and " + shapeB);
            }
            outDims[d] = Math.max(va, vb);
            stridesA[d] = va == 1 ? 0 : sA;
            stridesB[d] = vb == 1 ? 0 : sB;
            sA *= va;
            sB *= vb;
        }
        NdArray result = NdArray.zeros(new Shape(outDims), DType.FLOAT32);
        Object aData = a.getData();
        Object bData = b.getData();
        Object cData = result.getData();
        int total = result.size();
        for (int idx = 0; idx < total; idx++) {
            int rem = idx;
            int idxA = 0;
            int idxB = 0;
            for (int d = nd - 1; d >= 0; d--) {
                int coord = rem % outDims[d];
                rem /= outDims[d];
                idxA += coord * stridesA[d];
                idxB += coord * stridesB[d];
            }
            setD(cData, idx, getD(aData, idxA) + getD(bData, idxB));
        }
        return result;
    }

    private NdArray addNoBroadcast(NdArray a, NdArray b) {
        NdArray result = NdArray.zeros(a.getShape(), DType.FLOAT32);
        Object aData = a.getData();
        Object bData = b.getData();
        Object cData = result.getData();
        int size = a.size();
        for (int i = 0; i < size; i++) {
            setD(cData, i, getD(aData, i) + getD(bData, i));
        }
        return result;
    }
}
