package com.zifang.util.ml.loss;

import com.zifang.util.math.array.Array;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

/**
 * Cross Entropy Loss combining LogSoftmax and NLL for one-hot targets.
 * The last dimension is treated as classes; the loss and gradient are averaged
 * over all leading rows (batch size).
 */
public class CrossEntropyLoss implements LossFunction {

    @Override
    public NdArray compute(NdArray predictions, NdArray targets) {
        validateInputs(predictions, targets);
        int classes = classCount(predictions);
        int rows = predictions.size() / classes;
        double[] pred = toDoubleArray(predictions);
        double[] target = toDoubleArray(targets);

        double total = 0.0;
        for (int row = 0; row < rows; row++) {
            int offset = row * classes;
            double maxVal = Double.NEGATIVE_INFINITY;
            for (int c = 0; c < classes; c++) {
                maxVal = Math.max(maxVal, pred[offset + c]);
            }
            double sumExp = 0.0;
            for (int c = 0; c < classes; c++) {
                sumExp += Math.exp(pred[offset + c] - maxVal);
            }
            double logSumExp = Math.log(sumExp);
            for (int c = 0; c < classes; c++) {
                double logProb = pred[offset + c] - maxVal - logSumExp;
                total += -target[offset + c] * logProb;
            }
        }
        return NdArray.array(new double[]{total / rows}, DType.FLOAT64);
    }

    @Override
    public NdArray gradient(NdArray predictions, NdArray targets) {
        validateInputs(predictions, targets);
        int classes = classCount(predictions);
        int rows = predictions.size() / classes;
        double[] pred = toDoubleArray(predictions);
        double[] target = toDoubleArray(targets);
        double[] result = new double[pred.length];

        for (int row = 0; row < rows; row++) {
            int offset = row * classes;
            double maxVal = Double.NEGATIVE_INFINITY;
            for (int c = 0; c < classes; c++) {
                maxVal = Math.max(maxVal, pred[offset + c]);
            }
            double sumExp = 0.0;
            for (int c = 0; c < classes; c++) {
                sumExp += Math.exp(pred[offset + c] - maxVal);
            }
            for (int c = 0; c < classes; c++) {
                double prob = Math.exp(pred[offset + c] - maxVal) / sumExp;
                result[offset + c] = (prob - target[offset + c]) / rows;
            }
        }
        return NdArray.array(result, DType.FLOAT64).reshape(predictions.getShape().getDimensions());
    }

    private int classCount(NdArray predictions) {
        int ndim = predictions.ndim();
        if (ndim < 1) {
            throw new IllegalArgumentException("Predictions must have at least one dimension");
        }
        int classes = predictions.getShape().get(ndim - 1);
        if (classes <= 0) {
            throw new IllegalArgumentException("Number of classes must be positive");
        }
        return classes;
    }

    private void validateInputs(NdArray predictions, NdArray targets) {
        if (!predictions.getShape().equals(targets.getShape())) {
            throw new IllegalArgumentException(
                    "Predictions and targets must have the same shape: " +
                            predictions.getShape() + " vs " + targets.getShape());
        }
    }

    private double[] toDoubleArray(NdArray arr) {
        int size = arr.size();
        double[] result = new double[size];
        Object data = arr.getData();
        if (data instanceof double[]) {
            return (double[]) data;
        }
        for (int i = 0; i < size; i++) {
            result[i] = ((Number) Array.get(data, i)).doubleValue();
        }
        return result;
    }
}
