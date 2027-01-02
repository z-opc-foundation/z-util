package com.zifang.util.ml.tree;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for tree models (XGBoost/DecisionTree/RandomForest/AdaBoost).
 */
class TreeRegressionTest {

    private static NdArray createNdArray(double[][] data) {
        int rows = data.length;
        int cols = data[0].length;
        double[] flat = new double[rows * cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) flat[i * cols + j] = data[i][j];
        }
        return NdArray.array(flat, DType.FLOAT32).reshape(rows, cols);
    }

    private static double accuracy(int[] pred, int[] y) {
        int correct = 0;
        for (int i = 0; i < y.length; i++) if (pred[i] == y[i]) correct++;
        return (double) correct / y.length;
    }

    @Test
    void testXGBoostLearnsSeparableBinaryAndMulticlass() {
        int n = 80;
        double[][] data = new double[n][2];
        int[] y = new int[n];
        for (int i = 0; i < n / 2; i++) {
            data[i][0] = -2.0 + (i % 5) * 0.05;
            data[i][1] = -1.0 + (i % 3) * 0.1;
            y[i] = 0;
        }
        for (int i = n / 2; i < n; i++) {
            data[i][0] = 2.0 + (i % 5) * 0.05;
            data[i][1] = 1.0 + (i % 3) * 0.1;
            y[i] = 1;
        }
        NdArray X = createNdArray(data);
        XGBoost xgb = new XGBoost(20, 0.5, 3, 0, 1.0, 1.0, 1.0, 0.0);
        xgb.fit(X, y);
        int[] pred = xgb.predictClass(X);
        assertTrue(accuracy(pred, y) > 0.9, "XGBoost should learn separable binary data, acc=" + accuracy(pred, y));

        // Multiclass with non-contiguous class labels
        double[][] data3 = new double[60][2];
        int[] y3 = new int[60];
        for (int i = 0; i < 60; i++) {
            int cls = i / 20; // 0,1,2
            data3[i][0] = -4.0 + cls * 4.0 + (i % 5) * 0.02;
            data3[i][1] = -1.0 + cls * 1.5 + (i % 3) * 0.02;
            y3[i] = cls == 0 ? 1 : (cls == 1 ? 5 : 9);
        }
        NdArray X3 = createNdArray(data3);
        XGBoost xgb3 = new XGBoost(20, 0.5, 3, 0, 1.0, 1.0, 1.0, 0.0);
        xgb3.fit(X3, y3);
        int[] pred3 = xgb3.predictClass(X3);
        assertTrue(accuracy(pred3, y3) > 0.9, "XGBoost multiclass acc=" + accuracy(pred3, y3));
        for (int p : pred3) {
            assertTrue(p == 1 || p == 5 || p == 9, "Unexpected label " + p);
        }
    }

    @Test
    void testDecisionTreeArbitraryLabels() {
        double[][] data = new double[20][2];
        int[] y = new int[20];
        for (int i = 0; i < 20; i++) {
            data[i][0] = i < 10 ? -2.0 : 2.0;
            data[i][1] = i % 2;
            y[i] = i < 10 ? -5 : 7;
        }
        NdArray X = createNdArray(data);
        DecisionTree tree = new DecisionTree(3, 2, 1);
        tree.fit(X, y);
        int[] pred = tree.predict(X);
        assertEquals(20, pred.length);
        assertTrue(accuracy(pred, y) > 0.95);
        for (int p : pred) {
            assertTrue(p == -5 || p == 7);
        }
    }

    @Test
    void testRandomForestReappliesFeatureSubsetsAtPredictAndLabels() {
        int n = 60;
        double[][] data = new double[n][2];
        int[] y = new int[n];
        for (int i = 0; i < n; i++) {
            double x1 = i < n / 2 ? -2.0 - (i % 5) * 0.05 : 2.0 + (i % 5) * 0.05;
            data[i][0] = -x1; // both features individually determine the label
            data[i][1] = x1;
            y[i] = x1 > 0 ? 5 : -5;
        }
        NdArray X = createNdArray(data);
        RandomForest rf = new RandomForest(21, 5, 2, 1);
        rf.fit(X, y);
        int[] pred = rf.predict(X);
        assertTrue(accuracy(pred, y) > 0.9, "RF feature subset predict acc=" + accuracy(pred, y));
        for (int p : pred) {
            assertTrue(p == -5 || p == 5);
        }
        NdArray proba = rf.predictProba(X);
        assertEquals(n, proba.getShape().get(0));
        assertEquals(2, proba.getShape().get(1));
        for (int i = 0; i < n; i++) {
            double sum = 0;
            for (int c = 0; c < 2; c++) {
                sum += ((Number) com.zifang.util.math.array.Array.get(proba.getData(), i * 2 + c)).doubleValue();
            }
            assertEquals(1.0, sum, 1e-6);
        }
    }

    @Test
    void testAdaBoostVotesWithAlpha() {
        double[][] data = new double[40][2];
        int[] y = new int[40];
        for (int i = 0; i < 40; i++) {
            double x = i < 20 ? -2.0 - (i % 4) * 0.1 : 2.0 + (i % 4) * 0.1;
            data[i][0] = x;
            data[i][1] = (i % 2 == 0) ? 0.5 : -0.5;
            y[i] = i < 20 ? 0 : 1;
        }
        NdArray X = createNdArray(data);
        AdaBoost ada = new AdaBoost(15, 0.5);
        ada.fit(X, y);
        int[] pred = ada.predict(X);
        assertTrue(accuracy(pred, y) > 0.9, "AdaBoost voting acc=" + accuracy(pred, y));
        NdArray proba = ada.predictProba(X);
        assertEquals(40, proba.getShape().get(0));
        assertEquals(2, proba.getShape().get(1));
        for (int i = 0; i < 40; i++) {
            double sum = 0;
            for (int c = 0; c < 2; c++) {
                sum += ((Number) com.zifang.util.math.array.Array.get(proba.getData(), i * 2 + c)).doubleValue();
            }
            assertEquals(1.0, sum, 1e-6);
        }
    }
}
