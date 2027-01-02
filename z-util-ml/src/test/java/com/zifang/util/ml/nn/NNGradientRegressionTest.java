package com.zifang.util.ml.nn;

import com.zifang.util.ml.nn.activations.ReLU;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for NN forward/backward gradients and Module.zeroGrad.
 */
class NNGradientRegressionTest {

    private static double get(NdArray a, int i) {
        return ((Number) com.zifang.util.math.array.Array.get(a.getData(), i)).doubleValue();
    }

    private static void set(NdArray a, int i, double v) {
        com.zifang.util.math.array.Array.set(a.getData(), i, (float) v);
    }

    private static NdArray filled(Shape shape, double... vals) {
        NdArray a = NdArray.zeros(shape, DType.FLOAT32);
        for (int i = 0; i < vals.length; i++) set(a, i, vals[i]);
        return a;
    }

    private static double[] snapshot(NdArray a) {
        double[] out = new double[a.size()];
        for (int i = 0; i < a.size(); i++) out[i] = get(a, i);
        return out;
    }

    private static void assertFinite(NdArray a) {
        for (int i = 0; i < a.size(); i++) {
            assertTrue(Double.isFinite(get(a, i)), "Non-finite gradient at " + i);
        }
    }

    @Test
    void testModuleZeroGradDoesNotWipeWeights() {
        Dense dense = new Dense(3, 2);
        double[] before = snapshot(dense.getWeight());
        if (dense.getWeight() == null) {
            // fall back to parameter list
            before = snapshot(dense.parameters().get(0));
        }
        dense.zeroGrad();
        NdArray weight = dense.parameters().get(0);
        double[] after = snapshot(weight);
        assertArrayEquals(before, after, 1e-9);

        NdArray input = filled(new Shape(2, 3), 1, 2, 3, 4, 5, 6);
        dense.forward(input);
        dense.backward(filled(new Shape(2, 2), 1, 1, 1, 1));
        assertNotNull(dense.getGradient("weight"));
        dense.zeroGrad();
        assertNull(dense.getGradient("weight"));
        assertArrayEquals(before, snapshot(weight), 1e-9);
    }

    @Test
    void testSequentialExposesNamedGradientsAndZeroGrad() {
        Dense d1 = new Dense(3, 4);
        ReLU relu = new ReLU();
        Dense d2 = new Dense(4, 2);
        Sequential seq = new Sequential(d1, relu, d2);

        assertEquals(4, seq.parameters().size());
        assertEquals(4, seq.namedParameters().size());
        assertTrue(seq.namedParameters().containsKey("m0.weight"));
        assertTrue(seq.namedParameters().containsKey("m0.bias"));
        assertTrue(seq.namedParameters().containsKey("m2.weight"));
        assertTrue(seq.namedParameters().containsKey("m2.bias"));

        NdArray input = filled(new Shape(2, 3), 1, -1, 2, 0.5, -0.5, 1);
        seq.forward(input);
        seq.backward(filled(new Shape(2, 2), 1, -1, 0.5, 0.25));

        NdArray grad0 = seq.getGradient("m0.weight");
        assertNotNull(grad0);
        assertFinite(grad0);
        boolean nonZero = false;
        for (int i = 0; i < grad0.size(); i++) {
            if (Math.abs(get(grad0, i)) > 1e-9) nonZero = true;
        }
        assertTrue(nonZero, "Sequential should expose non-zero child gradients");

        double[] weightBefore = snapshot(d2.getWeight());
        seq.zeroGrad();
        assertNull(seq.getGradient("m0.weight"));
        assertNull(d1.getGradient("weight"));
        assertArrayEquals(weightBefore, snapshot(d2.getWeight()), 1e-9);
    }

    @Test
    void testTransformerBackwardIsRealNotIdentity() {
        TransformerEncoder tr = new TransformerEncoder(8, 2, 16, 1, 0.0);
        int seqLen = 3, batch = 2, dModel = 8;
        NdArray input = NdArray.zeros(new Shape(seqLen, batch, dModel), DType.FLOAT32);
        for (int i = 0; i < input.size(); i++) set(input, i, 0.1 * (i + 1) - 0.5);
        NdArray out = tr.forward(input);
        NdArray gradOutput = filled(out.getShape(), new double[out.size()]);
        for (int i = 0; i < gradOutput.size(); i++) set(gradOutput, i, 1.0);

        NdArray gradInput = tr.backward(gradOutput);
        assertEquals(input.getShape().get(0), gradInput.getShape().get(0));
        assertEquals(input.getShape().get(1), gradInput.getShape().get(1));
        assertEquals(input.getShape().get(2), gradInput.getShape().get(2));
        boolean differs = false;
        for (int i = 0; i < gradInput.size(); i++) {
            assertTrue(Double.isFinite(get(gradInput, i)));
            if (Math.abs(get(gradInput, i) - 1.0) > 1e-4) differs = true;
        }
        assertTrue(differs, "Transformer backward must not be an identity copy of gradOutput");

        for (Map.Entry<String, NdArray> e : tr.namedParameters().entrySet()) {
            NdArray g = tr.getGradient(e.getKey());
            assertNotNull(g, "Missing gradient for " + e.getKey());
            assertFinite(g);
        }

        // Finite-difference check for one input element
        double eps = 1e-2;
        double orig = get(input, 0);
        set(input, 0, orig + eps);
        NdArray plus = tr.forward(input);
        double lossPlus = 0;
        for (int i = 0; i < plus.size(); i++) lossPlus += get(plus, i);
        set(input, 0, orig - eps);
        NdArray minus = tr.forward(input);
        double lossMinus = 0;
        for (int i = 0; i < minus.size(); i++) lossMinus += get(minus, i);
        set(input, 0, orig);
        double numeric = (lossPlus - lossMinus) / (2 * eps);
        assertEquals(numeric, get(gradInput, 0), 0.05 * Math.max(1.0, Math.abs(numeric)) + 0.02);
    }

    @Test
    void testLayerNormAndBatchNormParameterGradients() {
        LayerNorm ln = new LayerNorm(3);
        NdArray lnInput = filled(new Shape(1, 3), 1, 2, 4);
        NdArray lnGradOut = filled(new Shape(1, 3), 0.5, -1, 2);
        ln.forward(lnInput);
        NdArray lnGradIn = ln.backward(lnGradOut);
        assertNotNull(ln.getWeightGrad());
        assertNotNull(ln.getBiasGrad());
        assertFinite(lnGradIn);
        // weight gradient = gradOutput * xNorm; verify at index 2 (x=4, mean=7/3, std=sqrt(14/9+eps))
        double mean = 7.0 / 3.0;
        double var = (Math.pow(1 - mean, 2) + Math.pow(2 - mean, 2) + Math.pow(4 - mean, 2)) / 3.0;
        double std = Math.sqrt(var + 1e-5);
        assertEquals(2.0 * (4 - mean) / std, get(ln.getWeightGrad(), 2), 2e-3);
        assertEquals(-1.0, get(ln.getBiasGrad(), 1), 1e-6);

        BatchNorm2d bn = new BatchNorm2d(1);
        NdArray bnInput = filled(new Shape(2, 1, 2, 2), 1, 2, 3, 4, 5, 6, 7, 8);
        NdArray bnGradOut = filled(new Shape(2, 1, 2, 2), 1, -1, 0.5, 2, 1, -1, 0.5, 2);
        bn.forward(bnInput);
        NdArray bnGradIn = bn.backward(bnGradOut);
        assertNotNull(bn.getGammaGrad());
        assertNotNull(bn.getBetaGrad());
        assertFinite(bnGradIn);
        assertNotNull(bn.getGradient("gamma"));
        assertNotNull(bn.getGradient("beta"));
    }

    @Test
    void testConv2dEvenKernelSamePaddingAndValidation() {
        Conv2d conv = new Conv2d(1, 2, 2);
        NdArray input = filled(new Shape(1, 1, 4, 4), 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16);
        NdArray output = conv.forward(input);
        assertEquals(4, output.getShape().get(2), "even kernel default should preserve height");
        assertEquals(4, output.getShape().get(3), "even kernel default should preserve width");
        NdArray gradOut = NdArray.zeros(output.getShape(), DType.FLOAT32);
        for (int i = 0; i < gradOut.size(); i++) set(gradOut, i, 1.0);
        NdArray gradIn = conv.backward(gradOut);
        assertEquals(4, gradIn.getShape().get(2));
        assertEquals(4, gradIn.getShape().get(3));

        NdArray wrongChannels = NdArray.zeros(new Shape(1, 2, 4, 4), DType.FLOAT32);
        assertThrows(IllegalArgumentException.class, () -> conv.forward(wrongChannels));

        Conv2d tooBig = new Conv2d(1, 1, 5, 1, 0);
        assertThrows(IllegalArgumentException.class, () -> tooBig.forward(
                NdArray.zeros(new Shape(1, 1, 3, 3), DType.FLOAT32)));
    }

    @Test
    void testRnnAndLstmStoreGradientsAndBackpropagate() {
        RNN rnn = new RNN(3, 4, 1);
        NdArray rnnInput = NdArray.zeros(new Shape(2, 1, 3), DType.FLOAT32);
        for (int i = 0; i < rnnInput.size(); i++) set(rnnInput, i, 0.2 * (i + 1));
        rnn.forward(rnnInput);
        NdArray gradOut = filled(new Shape(2, 1, 4), 1, 1, 1, 1, 1, 1, 1, 1);
        NdArray rnnGradIn = rnn.backward(gradOut);
        assertFinite(rnnGradIn);
        assertNotNull(rnn.getGradient("weight_ih_l0"));
        assertNotNull(rnn.getGradient("weight_hh_l0"));
        assertFinite(rnn.getGradient("weight_ih_l0"));
        boolean nonZero = false;
        for (int i = 0; i < rnnGradIn.size(); i++) {
            if (Math.abs(get(rnnGradIn, i)) > 1e-9) nonZero = true;
        }
        assertTrue(nonZero, "RNN gradInput must be non-zero");

        LSTM lstm = new LSTM(3, 4, 1);
        lstm.forward(rnnInput);
        NdArray lstmGradIn = lstm.backward(gradOut);
        assertFinite(lstmGradIn);
        assertNotNull(lstm.getGradient("weight_ii_l0"));
        assertFinite(lstm.getGradient("weight_ii_l0"));
    }
}
