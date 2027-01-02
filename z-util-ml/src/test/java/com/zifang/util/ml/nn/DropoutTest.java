package com.zifang.util.ml.nn;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import com.zifang.util.math.array.Shape;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for Dropout layer.
 */
class DropoutTest {

    @Test
    void testDropoutTrainEval() {
        int batchSize = 4;
        int features = 16;

        Dropout dropout = new Dropout(0.5f);

        // Create input
        NdArray input = NdArray.zeros(new Shape(batchSize, features), DType.FLOAT32);
        Random rand = new Random(42);
        Object data = input.getData();
        for (int i = 0; i < input.size(); i++) {
            com.zifang.util.math.array.Array.set(data, i, (float) rand.nextDouble());
        }

        // Train mode - should apply dropout
        dropout.train();
        assertTrue(dropout.isTraining());

        NdArray trainOutput = dropout.forward(input);

        // In train mode, some values should be zeroed or scaled
        // We can't test exact values due to randomness, but we can verify
        // that not all values are the same as input (dropout was applied)
        Object trainData = trainOutput.getData();
        boolean dropoutApplied = false;
        for (int i = 0; i < input.size(); i++) {
            double inVal = ((Number) com.zifang.util.math.array.Array.get(data, i)).doubleValue();
            double outVal = ((Number) com.zifang.util.math.array.Array.get(trainData, i)).doubleValue();
            // In train mode with p=0.5, values should either be 0 or scaled by 2
            if (inVal != outVal) {
                dropoutApplied = true;
                break;
            }
        }
        // With high probability, dropout should be applied
        assertTrue(dropoutApplied);

        // Eval mode - inverted dropout is the identity
        dropout.eval();
        assertFalse(dropout.isTraining());

        NdArray evalOutput = dropout.forward(input);

        Object evalData = evalOutput.getData();
        for (int i = 0; i < input.size(); i++) {
            double inVal = ((Number) com.zifang.util.math.array.Array.get(data, i)).doubleValue();
            double outVal = ((Number) com.zifang.util.math.array.Array.get(evalData, i)).doubleValue();
            assertEquals(inVal, outVal, 0.0001);
        }
        NdArray evalGrad = dropout.backward(NdArray.array(new float[]{1f, 2f}, DType.FLOAT32).reshape(1, 2));
        assertArrayEquals(new double[]{1.0, 2.0}, new double[]{
                ((Number) com.zifang.util.math.array.Array.get(evalGrad.getData(), 0)).doubleValue(),
                ((Number) com.zifang.util.math.array.Array.get(evalGrad.getData(), 1)).doubleValue()}, 1e-6);
    }

    @Test
    void testDropoutForwardShape() {
        int batchSize = 4;
        int features = 16;

        Dropout dropout = new Dropout(0.5f);

        // Create input
        NdArray input = NdArray.zeros(new Shape(batchSize, features), DType.FLOAT32);
        Random rand = new Random(42);
        Object data = input.getData();
        for (int i = 0; i < input.size(); i++) {
            com.zifang.util.math.array.Array.set(data, i, (float) rand.nextDouble());
        }

        // Forward pass
        NdArray output = dropout.forward(input);

        // Output shape should match input shape
        assertEquals(input.getShape().get(0), output.getShape().get(0));
        assertEquals(input.getShape().get(1), output.getShape().get(1));
    }

    @Test
    void testDropoutBackward() {
        int batchSize = 4;
        int features = 16;

        Dropout dropout = new Dropout(0.5f);

        // Create input
        NdArray input = NdArray.zeros(new Shape(batchSize, features), DType.FLOAT32);
        Random rand = new Random(42);
        Object data = input.getData();
        for (int i = 0; i < input.size(); i++) {
            com.zifang.util.math.array.Array.set(data, i, (float) rand.nextDouble());
        }

        // Train mode
        dropout.train();

        // Forward pass
        NdArray output = dropout.forward(input);

        // Create upstream gradient
        NdArray gradOutput = NdArray.zeros(new Shape(batchSize, features), DType.FLOAT32);
        Object gradData = gradOutput.getData();
        for (int i = 0; i < gradOutput.size(); i++) {
            com.zifang.util.math.array.Array.set(gradData, i, 1.0);
        }

        // Backward pass
        NdArray gradInput = dropout.backward(gradOutput);

        // Gradient shape should match input shape
        assertEquals(input.getShape().get(0), gradInput.getShape().get(0));
        assertEquals(input.getShape().get(1), gradInput.getShape().get(1));
    }

    @Test
    void testDropoutZeroProbability() {
        int batchSize = 4;
        int features = 16;

        // p = 0 means no dropout
        Dropout dropout = new Dropout(0.0f);
        dropout.train();

        // Create input
        NdArray input = NdArray.zeros(new Shape(batchSize, features), DType.FLOAT32);
        Random rand = new Random(42);
        Object data = input.getData();
        for (int i = 0; i < input.size(); i++) {
            com.zifang.util.math.array.Array.set(data, i, (float) rand.nextDouble());
        }

        // Forward pass
        NdArray output = dropout.forward(input);

        // With p=0, output should equal input scaled by 1 (no change)
        Object outData = output.getData();
        for (int i = 0; i < input.size(); i++) {
            double inVal = ((Number) com.zifang.util.math.array.Array.get(data, i)).doubleValue();
            double outVal = ((Number) com.zifang.util.math.array.Array.get(outData, i)).doubleValue();
            assertEquals(inVal, outVal, 0.001);
        }
    }


    @Test
    void testKeptZeroInputStillPropagatesGradient() {
        // p = 0 keeps every element; a zero-valued input must still propagate its gradient.
        Dropout dropout = new Dropout(0.0f, new Random(1));
        dropout.train();
        NdArray input = NdArray.zeros(new Shape(1, 3), DType.FLOAT32);
        com.zifang.util.math.array.Array.set(input.getData(), 1, 5.0f);
        NdArray out = dropout.forward(input);
        assertEquals(0.0, ((Number) com.zifang.util.math.array.Array.get(out.getData(), 0)).doubleValue(), 1e-6);
        NdArray gradOut = NdArray.zeros(new Shape(1, 3), DType.FLOAT32);
        for (int i = 0; i < 3; i++) {
            com.zifang.util.math.array.Array.set(gradOut.getData(), i, 1.0f);
        }
        NdArray gradIn = dropout.backward(gradOut);
        for (int i = 0; i < 3; i++) {
            assertEquals(1.0, ((Number) com.zifang.util.math.array.Array.get(gradIn.getData(), i)).doubleValue(), 1e-6);
        }
    }

    @Test
    void testDropoutPOneDropsEverythingAndScaleIsCorrect() {
        Dropout dropout = new Dropout(1.0f, new Random(2));
        dropout.train();
        NdArray input = NdArray.array(new float[]{1f, 2f, 3f}, DType.FLOAT32);
        NdArray out = dropout.forward(input);
        for (int i = 0; i < 3; i++) {
            assertEquals(0.0, ((Number) com.zifang.util.math.array.Array.get(out.getData(), i)).doubleValue(), 1e-6);
        }
        NdArray gradIn = dropout.backward(NdArray.array(new float[]{1f, 1f, 1f}, DType.FLOAT32));
        for (int i = 0; i < 3; i++) {
            assertEquals(0.0, ((Number) com.zifang.util.math.array.Array.get(gradIn.getData(), i)).doubleValue(), 1e-6);
        }
    }
}
