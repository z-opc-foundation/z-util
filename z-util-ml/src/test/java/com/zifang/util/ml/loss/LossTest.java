package com.zifang.util.ml.loss;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for loss functions: MSELoss and CrossEntropyLoss.
 */
class LossTest {

    @Test
    void testMSELoss() {
        MSELoss mseLoss = new MSELoss();

        int size = 4;

        // Predictions: [1, 2, 3, 4]
        double[] predValues = {1.0, 2.0, 3.0, 4.0};
        NdArray predictions = NdArray.array(predValues, DType.FLOAT64).reshape(1, size);

        // Targets: [1, 2, 3, 4] (same as predictions -> MSE should be 0)
        double[] targetValues = {1.0, 2.0, 3.0, 4.0};
        NdArray targets = NdArray.array(targetValues, DType.FLOAT64).reshape(1, size);

        // Compute loss
        NdArray loss = mseLoss.compute(predictions, targets);

        // Loss should be approximately 0
        Object lossData = loss.getData();
        double lossValue = (double) com.zifang.util.math.array.Array.get(lossData, 0);
        assertEquals(0.0, lossValue, 0.001);
    }

    @Test
    void testMSELossNonZero() {
        MSELoss mseLoss = new MSELoss();

        int size = 4;

        // Predictions: [1, 2, 3, 4]
        double[] predValues = {1.0, 2.0, 3.0, 4.0};
        NdArray predictions = NdArray.array(predValues, DType.FLOAT64).reshape(1, size);

        // Targets: [2, 3, 4, 5] (each off by 1)
        double[] targetValues = {2.0, 3.0, 4.0, 5.0};
        NdArray targets = NdArray.array(targetValues, DType.FLOAT64).reshape(1, size);

        // Compute loss
        NdArray loss = mseLoss.compute(predictions, targets);

        // MSE = (1 + 1 + 1 + 1) / 4 = 1
        Object lossData = loss.getData();
        double lossValue = (double) com.zifang.util.math.array.Array.get(lossData, 0);
        assertEquals(1.0, lossValue, 0.001);
    }

    @Test
    void testMSELossGradient() {
        MSELoss mseLoss = new MSELoss();

        int size = 4;

        // Predictions
        double[] predValues = {1.0, 2.0, 3.0, 4.0};
        NdArray predictions = NdArray.array(predValues, DType.FLOAT64).reshape(1, size);

        // Targets
        double[] targetValues = {2.0, 3.0, 4.0, 5.0};
        NdArray targets = NdArray.array(targetValues, DType.FLOAT64).reshape(1, size);

        // Compute gradient
        NdArray gradient = mseLoss.gradient(predictions, targets);

        // Gradient = 2 * (pred - target) / n = 2 * (-1, -1, -1, -1) / 4 = (-0.5, -0.5, -0.5, -0.5)
        Object gradData = gradient.getData();
        for (int i = 0; i < size; i++) {
            double gradValue = (double) com.zifang.util.math.array.Array.get(gradData, i);
            assertEquals(-0.5, gradValue, 0.001);
        }
    }

    @Test
    void testCrossEntropyLoss() {
        CrossEntropyLoss celLoss = new CrossEntropyLoss();

        int batchSize = 2;
        int numClasses = 3;

        // Predictions (logits before softmax)
        // For class 0: [2.0, 1.0, 0.5]
        // For class 1: [0.5, 2.0, 1.0]
        double[] predValues = {2.0, 1.0, 0.5, 0.5, 2.0, 1.0};
        NdArray predictions = NdArray.array(predValues, DType.FLOAT64).reshape(batchSize, numClasses);

        // Targets (one-hot encoded)
        // Class 0 for sample 0, Class 1 for sample 1
        double[] targetValues = {1.0, 0.0, 0.0, 0.0, 1.0, 0.0};
        NdArray targets = NdArray.array(targetValues, DType.FLOAT64).reshape(batchSize, numClasses);

        // Compute loss
        NdArray loss = celLoss.compute(predictions, targets);

        // Loss should be positive
        Object lossData = loss.getData();
        double lossValue = (double) com.zifang.util.math.array.Array.get(lossData, 0);
        assertTrue(lossValue > 0, "CrossEntropyLoss should be positive");
    }

    @Test
    void testCrossEntropyLossGradient() {
        CrossEntropyLoss celLoss = new CrossEntropyLoss();

        int batchSize = 2;
        int numClasses = 3;

        // Predictions (logits)
        double[] predValues = {2.0, 1.0, 0.5, 0.5, 2.0, 1.0};
        NdArray predictions = NdArray.array(predValues, DType.FLOAT64).reshape(batchSize, numClasses);

        // Targets (one-hot)
        double[] targetValues = {1.0, 0.0, 0.0, 0.0, 1.0, 0.0};
        NdArray targets = NdArray.array(targetValues, DType.FLOAT64).reshape(batchSize, numClasses);

        // Compute gradient
        NdArray gradient = celLoss.gradient(predictions, targets);

        // Gradient shape should match predictions
        assertEquals(batchSize, gradient.getShape().get(0));
        assertEquals(numClasses, gradient.getShape().get(1));
    }

    @Test
    void testLossShape() {
        MSELoss mseLoss = new MSELoss();
        CrossEntropyLoss celLoss = new CrossEntropyLoss();

        int batchSize = 4;
        int numClasses = 3;
        int features = 8;

        // MSE predictions and targets
        double[] msePred = new double[batchSize * features];
        double[] mseTarget = new double[batchSize * features];
        Random rand = new Random(42);
        for (int i = 0; i < msePred.length; i++) {
            msePred[i] = rand.nextDouble();
            mseTarget[i] = rand.nextDouble();
        }

        NdArray msePredictions = NdArray.array(msePred, DType.FLOAT64).reshape(batchSize, features);
        NdArray mseTargets = NdArray.array(mseTarget, DType.FLOAT64).reshape(batchSize, features);

        NdArray mseLossOutput = mseLoss.compute(msePredictions, mseTargets);
        NdArray mseGradient = mseLoss.gradient(msePredictions, mseTargets);

        // Loss is scalar
        assertEquals(1, mseLossOutput.getShape().get(0));

        // Gradient has same shape as predictions
        assertEquals(batchSize, mseGradient.getShape().get(0));
        assertEquals(features, mseGradient.getShape().get(1));

        // CE predictions and targets
        double[] cePred = new double[batchSize * numClasses];
        double[] ceTarget = new double[batchSize * numClasses];
        for (int i = 0; i < cePred.length; i++) {
            cePred[i] = rand.nextDouble();
            ceTarget[i] = (i % numClasses == 0) ? 1.0 : 0.0;
        }

        NdArray cePredictions = NdArray.array(cePred, DType.FLOAT64).reshape(batchSize, numClasses);
        NdArray ceTargets = NdArray.array(ceTarget, DType.FLOAT64).reshape(batchSize, numClasses);

        NdArray ceLossOutput = celLoss.compute(cePredictions, ceTargets);
        NdArray ceGradient = celLoss.gradient(cePredictions, ceTargets);

        // Loss is scalar
        assertEquals(1, ceLossOutput.getShape().get(0));

        // Gradient has same shape as predictions
        assertEquals(batchSize, ceGradient.getShape().get(0));
        assertEquals(numClasses, ceGradient.getShape().get(1));
    }


    @Test
    void testCrossEntropyBatchedNumericalValues() {
        CrossEntropyLoss loss = new CrossEntropyLoss();
        NdArray pred = NdArray.array(new double[]{2.0, 1.0, 0.5, 0.5, 2.0, 1.0}, DType.FLOAT64)
                .reshape(2, 3);
        NdArray target = NdArray.array(new double[]{1.0, 0.0, 0.0, 0.0, 1.0, 0.0}, DType.FLOAT64)
                .reshape(2, 3);

        // Per-row log-softmax: row0 logsumexp = log(e^2+e^1+e^0.5), row1 symmetric.
        double lse0 = Math.log(Math.exp(2.0) + Math.exp(1.0) + Math.exp(0.5));
        double lse1 = Math.log(Math.exp(0.5) + Math.exp(2.0) + Math.exp(1.0));
        double expectedLoss = ((lse0 - 2.0) + (lse1 - 2.0)) / 2.0;
        assertEquals(expectedLoss, ((Number) com.zifang.util.math.array.Array.get(loss.compute(pred, target).getData(), 0)).doubleValue(), 1e-9);

        NdArray grad = loss.gradient(pred, target);
        // Row 0: softmax([2,1,0.5]) - [1,0,0], divided by batch size 2.
        double e0 = Math.exp(0.0), e1 = Math.exp(-1.0), e2 = Math.exp(-1.5);
        double s = e0 + e1 + e2;
        assertEquals((e0 / s - 1.0) / 2.0, ((Number) com.zifang.util.math.array.Array.get(grad.getData(), 0)).doubleValue(), 1e-9);
        assertEquals((e1 / s) / 2.0, ((Number) com.zifang.util.math.array.Array.get(grad.getData(), 1)).doubleValue(), 1e-9);
        // Row 1: softmax([0.5,2,1]) - [0,1,0] over 2.
        double f0 = Math.exp(-1.5), f1 = Math.exp(0.0), f2 = Math.exp(-1.0);
        double t = f0 + f1 + f2;
        assertEquals((f0 / t) / 2.0, ((Number) com.zifang.util.math.array.Array.get(grad.getData(), 3)).doubleValue(), 1e-9);
        assertEquals((f1 / t - 1.0) / 2.0, ((Number) com.zifang.util.math.array.Array.get(grad.getData(), 4)).doubleValue(), 1e-9);
        assertEquals(2, grad.getShape().get(0));
        assertEquals(3, grad.getShape().get(1));
    }
}
