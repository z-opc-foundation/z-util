package com.zifang.util.ml.nn;

import com.zifang.util.math.array.Array;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** RNN sum(axis=1) 与 VAE concatenate(axis=0) 补齐测试。 */
class AxisOpsTest {

    @Test
    void rnnSumAlongAxisOneProducesRowSums() throws Exception {
        NdArray input = NdArray.zeros(new Shape(2, 3), DType.FLOAT32);
        Object data = input.getData();
        Array.set(data, 0, 1f); Array.set(data, 1, 2f); Array.set(data, 2, 3f);
        Array.set(data, 3, 4f); Array.set(data, 4, 5f); Array.set(data, 5, 6f);

        Method sum = RNN.class.getDeclaredMethod("sum", NdArray.class, int.class);
        sum.setAccessible(true);
        NdArray result = (NdArray) sum.invoke(new RNN(2, 3, 1), input, 1);

        assertEquals(2, result.size());
        assertEquals(6f, ((Number) Array.get(result.getData(), 0)).floatValue(), 0.0001f);
        assertEquals(15f, ((Number) Array.get(result.getData(), 1)).floatValue(), 0.0001f);
    }

    @Test
    void rnnSumRejectsUnsupportedAxis() throws Exception {
        Method sum = RNN.class.getDeclaredMethod("sum", NdArray.class, int.class);
        sum.setAccessible(true);
        NdArray input = NdArray.zeros(new Shape(2, 2), DType.FLOAT32);
        java.lang.reflect.InvocationTargetException ex = org.junit.jupiter.api.Assertions.assertThrows(
                java.lang.reflect.InvocationTargetException.class,
                () -> sum.invoke(new RNN(2, 2, 1), input, 2));
        assertThrows(IllegalArgumentException.class, () -> { throw ex.getCause(); });
    }

    @Test
    void vaeConcatAlongAxisZeroStacksRows() throws Exception {
        NdArray a = NdArray.zeros(new Shape(1, 2), DType.FLOAT32);
        Array.set(a.getData(), 0, 1f); Array.set(a.getData(), 1, 2f);
        NdArray b = NdArray.zeros(new Shape(2, 2), DType.FLOAT32);
        Array.set(b.getData(), 0, 3f); Array.set(b.getData(), 1, 4f);
        Array.set(b.getData(), 2, 5f); Array.set(b.getData(), 3, 6f);

        Method concat = VAE.class.getDeclaredMethod("concatenate", NdArray[].class, int.class);
        concat.setAccessible(true);
        NdArray result = (NdArray) concat.invoke(new VAE(4, 2, new int[]{8}),
                new NdArray[]{a, b}, 0);

        assertEquals(3, result.getShape().get(0));
        assertEquals(2, result.getShape().get(1));
        for (int i = 0; i < 6; i++) {
            assertEquals((float) (i + 1), ((Number) Array.get(result.getData(), i)).floatValue(), 0.0001f);
        }
    }
}
