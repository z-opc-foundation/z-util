package com.zifang.util.ml.nn;

import com.zifang.util.ml.nn.activations.ReLU;
import com.zifang.util.ml.nn.activations.Swish;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 同一模块实例多线程并发 forward/backward 时，每次前向缓存按线程隔离，互不覆盖。
 */
class NNThreadSafetyTest {

    private static final double EPS = 1e-5;

    private static NdArray values(Shape shape, double... vals) {
        NdArray a = NdArray.zeros(shape, DType.FLOAT32);
        for (int i = 0; i < vals.length; i++) {
            com.zifang.util.math.array.Array.set(a.getData(), i, (float) vals[i]);
        }
        return a;
    }

    private static NdArray ones(Shape shape) {
        NdArray a = NdArray.zeros(shape, DType.FLOAT32);
        for (int i = 0; i < a.size(); i++) {
            com.zifang.util.math.array.Array.set(a.getData(), i, 1.0f);
        }
        return a;
    }

    private static double get(NdArray a, int i) {
        return ((Number) com.zifang.util.math.array.Array.get(a.getData(), i)).doubleValue();
    }

    private static void assertClose(NdArray expected, NdArray actual, String label) {
        assertEquals(expected.size(), actual.size(), label + " size");
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(get(expected, i), get(actual, i), EPS, label + " idx=" + i);
        }
    }

    private interface Layer {
        NdArray forward(NdArray x);
        NdArray backward(NdArray g);
    }

    private static NdArray[] runSequential(Module module, NdArray[] inputs, NdArray[] grads) {
        Layer layer = new Layer() {
            public NdArray forward(NdArray x) { return module.forward(x); }
            public NdArray backward(NdArray g) { return module.backward(g); }
        };
        NdArray[] out = new NdArray[inputs.length];
        for (int i = 0; i < inputs.length; i++) {
            out[i] = layer.forward(inputs[i]);
            out[i] = layer.backward(grads[i]);
        }
        return out;
    }

    private static NdArray[] runConcurrent(Module module, NdArray[] inputs, NdArray[] grads) throws Exception {
        int n = inputs.length;
        CyclicBarrier barrier = new CyclicBarrier(n);
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<NdArray>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int idx = i;
                futures.add(pool.submit((Callable<NdArray>) () -> {
                    NdArray out = module.forward(inputs[idx]);
                    if (out == null) {
                        throw new AssertionError("forward returned null");
                    }
                    barrier.await();
                    NdArray grad = module.backward(grads[idx]);
                    barrier.await();
                    return grad;
                }));
            }
            NdArray[] results = new NdArray[n];
            for (int i = 0; i < n; i++) {
                results[i] = futures.get(i).get();
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static void assertConcurrentIsolated(Module baseline, Module concurrent,
                                                 NdArray[] inputs, NdArray[] grads, String label) throws Exception {
        NdArray[] expected = runSequential(baseline, inputs, grads);
        NdArray[] actual = runConcurrent(concurrent, inputs, grads);
        for (int i = 0; i < inputs.length; i++) {
            assertClose(expected[i], actual[i], label + " #" + i);
        }
    }

    @Test
    void denseForwardBackwardIsThreadIsolated() throws Exception {
        Shape s = new Shape(2, 2);
        NdArray[] inputs = {values(s, 1, 2, 3, 4), values(s, -1, 0.5, 2, -3)};
        NdArray[] grads = {ones(s), ones(s)};
        assertConcurrentIsolated(new Dense(2, 2), new Dense(2, 2), inputs, grads, "Dense");
    }

    @Test
    void activationsForwardBackwardAreThreadIsolated() throws Exception {
        Shape s = new Shape(4);
        NdArray[] inputs = {values(s, 1, -2, 3, -4), values(s, -1, 2, -3, 4)};
        NdArray[] grads = {values(s, 1, 2, 3, 4), values(s, 4, 3, 2, 1)};
        assertConcurrentIsolated(new ReLU(), new ReLU(), inputs, grads, "ReLU");
        assertConcurrentIsolated(new Swish(), new Swish(), inputs, grads, "Swish");
    }

    @Test
    void layerNormForwardBackwardIsThreadIsolated() throws Exception {
        Shape s = new Shape(1, 3);
        NdArray[] inputs = {values(s, 1, 2, 3), values(s, -1, 0.5, 2)};
        NdArray[] grads = {ones(s), ones(s)};
        assertConcurrentIsolated(new LayerNorm(3), new LayerNorm(3), inputs, grads, "LayerNorm");
    }

    @Test
    void batchNormEvalForwardBackwardIsThreadIsolated() throws Exception {
        Shape s = new Shape(1, 2, 2, 2);
        NdArray[] inputs = {
                values(s, 1, 2, 3, 4, 5, 6, 7, 8),
                values(s, -1, 0.5, 2, -3, 1, 0, 4, -2)
        };
        NdArray[] grads = {ones(s), ones(s)};
        BatchNorm2d baseline = new BatchNorm2d(2);
        BatchNorm2d concurrent = new BatchNorm2d(2);
        baseline.eval();
        concurrent.eval();
        assertConcurrentIsolated(baseline, concurrent, inputs, grads, "BatchNorm2d");
    }

    @Test
    void poolingLayersForwardBackwardAreThreadIsolated() throws Exception {
        Shape s = new Shape(1, 1, 3, 3);
        NdArray[] inputs = {
                values(s, 1, 2, 3, 4, 5, 6, 7, 8, 9),
                values(s, -1, 0.5, 2, -3, 1, 0, 4, -2, 6)
        };
        Shape outShape = new Shape(1, 1, 2, 2);
        NdArray[] grads = {ones(outShape), ones(outShape)};
        assertConcurrentIsolated(new MaxPool2d(2, 1), new MaxPool2d(2, 1), inputs, grads, "MaxPool2d");
        assertConcurrentIsolated(new AvgPool2d(2, 1), new AvgPool2d(2, 1), inputs, grads, "AvgPool2d");
    }

    @Test
    void rnnAndLstmForwardBackwardAreThreadIsolated() throws Exception {
        Shape s = new Shape(2, 1, 1);
        Shape gradShape = new Shape(2, 1, 2);
        NdArray[] inputs = {
                values(s, 1, -2),
                values(s, -1, 3)
        };
        NdArray[] grads = {ones(gradShape), ones(gradShape)};
        assertConcurrentIsolated(new RNN(1, 2, 1), new RNN(1, 2, 1), inputs, grads, "RNN");
        assertConcurrentIsolated(new LSTM(1, 2, 1), new LSTM(1, 2, 1), inputs, grads, "LSTM");
    }

    @Test
    void transformerForwardBackwardIsThreadIsolated() throws Exception {
        Shape s = new Shape(2, 1, 4);
        NdArray[] inputs = {
                values(s, 0.1, -0.2, 0.3, 0.4, 0.5, -0.6, 0.7, -0.8),
                values(s, -0.3, 0.2, -0.1, 0.5, -0.4, 0.6, -0.2, 0.1)
        };
        NdArray[] grads = {ones(s), ones(s)};
        assertConcurrentIsolated(
                new TransformerEncoder(4, 2, 8, 1, 0.0),
                new TransformerEncoder(4, 2, 8, 1, 0.0),
                inputs, grads, "TransformerEncoder");
    }
}
