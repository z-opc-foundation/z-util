package com.zifang.util.ml.nn;

import com.zifang.util.math.array.Array;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SoftmaxRegressionTest {

    private static double get(NdArray a, int i) {
        return ((Number) Array.get(a.getData(), i)).doubleValue();
    }

    @Test
    void testForwardAlongDimZeroUsesInnerIndex() {
        // 2x2 input: columns [1,0] and [0,1]; dim=0 should normalize each column.
        NdArray input = NdArray.array(new float[]{1f, 0f, 0f, 1f}, DType.FLOAT32).reshape(2, 2);
        NdArray out = new Softmax(0).forward(input);
        double e = Math.exp(1.0);
        double p = e / (e + 1.0);
        double q = 1.0 / (e + 1.0);
        assertEquals(p, get(out, 0), 1e-5);
        assertEquals(q, get(out, 1), 1e-5);
        assertEquals(q, get(out, 2), 1e-5);
        assertEquals(p, get(out, 3), 1e-5);
    }

    @Test
    void testTrueJacobianBackward() {
        NdArray input = NdArray.array(new float[]{1f, 2f, 3f}, DType.FLOAT32);
        Softmax softmax = new Softmax();
        NdArray y = softmax.forward(input);
        double[] gOut = {0.3, -0.2, 0.5};
        NdArray gradOut = NdArray.array(gOut, DType.FLOAT32);
        NdArray gIn = softmax.backward(gradOut);
        // weighted sum = sum(gOut * y)
        double weighted = 0;
        for (int i = 0; i < 3; i++) weighted += gOut[i] * get(y, i);
        for (int i = 0; i < 3; i++) {
            assertEquals(get(y, i) * (gOut[i] - weighted), get(gIn, i), 1e-5);
        }
        // Sum over softmax outputs is 1.
        assertEquals(1.0, get(y, 0) + get(y, 1) + get(y, 2), 1e-5);
    }

    @Test
    void testBackwardBeforeForwardThrows() {
        Softmax softmax = new Softmax();
        assertThrows(IllegalStateException.class,
                () -> softmax.backward(NdArray.array(new float[]{1f}, DType.FLOAT32)));
    }
}
