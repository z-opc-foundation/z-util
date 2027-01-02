package com.zifang.util.ml.ensemble;

import com.zifang.util.ml.tree.DecisionTree;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for Voting ensemble classifier.
 */
class VotingTest {

    @Test
    void testVotingHard() {
        // Create synthetic training data
        int nSamples = 20;
        int nFeatures = 2;
        int nClasses = 3;

        double[] flatX = new double[nSamples * nFeatures];
        Random rand = new Random(42);
        for (int i = 0; i < flatX.length; i++) {
            flatX[i] = rand.nextDouble() * 10;
        }
        NdArray X = NdArray.array(flatX, DType.FLOAT32).reshape(nSamples, nFeatures);

        int[] y = new int[nSamples];
        for (int i = 0; i < nSamples; i++) {
            y[i] = rand.nextInt(nClasses);
        }

        // Create Voting with hard voting
        Estimator[] estimators = new Estimator[3];
        for (int i = 0; i < 3; i++) {
            estimators[i] = new DecisionTreeAdapter(new DecisionTree(5, 2, 1));
        }

        Voting voting = new Voting(estimators, Voting.HARD);
        voting.fit(X, y);

        // Predict
        int[] predictions = voting.predict(X);

        // Verify predictions size
        assertEquals(nSamples, predictions.length);

        // Check all predictions are valid class indices
        for (int pred : predictions) {
            assertTrue(pred >= 0 && pred < nClasses);
        }
    }

    @Test
    void testVotingSoft() {
        // Create synthetic training data
        int nSamples = 20;
        int nFeatures = 2;
        int nClasses = 3;

        double[] flatX = new double[nSamples * nFeatures];
        Random rand = new Random(42);
        for (int i = 0; i < flatX.length; i++) {
            flatX[i] = rand.nextDouble() * 10;
        }
        NdArray X = NdArray.array(flatX, DType.FLOAT32).reshape(nSamples, nFeatures);

        int[] y = new int[nSamples];
        for (int i = 0; i < nSamples; i++) {
            y[i] = rand.nextInt(nClasses);
        }

        // Create Voting with soft voting
        Estimator[] estimators = new Estimator[3];
        for (int i = 0; i < 3; i++) {
            estimators[i] = new DecisionTreeAdapter(new DecisionTree(5, 2, 1));
        }

        Voting voting = new Voting(estimators, Voting.SOFT);
        voting.fit(X, y);

        // Get probability predictions
        NdArray proba = voting.predictProba(X);

        // Verify probabilities shape
        assertEquals(nSamples, proba.getShape().get(0));
        assertEquals(nClasses, proba.getShape().get(1));

        // Verify probabilities sum to approximately 1
        Object data = proba.getData();
        for (int i = 0; i < nSamples; i++) {
            float sum = 0;
            for (int c = 0; c < nClasses; c++) {
                float val = ((Number) com.zifang.util.math.array.Array.get(data, i * nClasses + c)).floatValue();
                sum += val;
            }
            assertTrue(Math.abs(sum - 1.0f) < 0.01f, "Probabilities should sum to 1");
        }

        // Get predictions from soft voting
        int[] predictions = voting.predict(X);
        assertEquals(nSamples, predictions.length);
    }

    @Test
    void testHardVotingPredictProbaMatchesVoteShare() {
        // 4 个样本，3 个估计器；保留一个越界预测以验证非法票被丢弃
        double[] flatX = new double[]{1, 2, 3, 4};
        NdArray X = NdArray.array(flatX, DType.FLOAT32).reshape(4, 1);
        int[] y = new int[]{0, 1, 2, 2};

        Estimator[] estimators = new Estimator[]{
                new FixedEstimator(new int[]{0, 1, 2, 1}),
                new FixedEstimator(new int[]{0, 2, 2, 0}),
                new FixedEstimator(new int[]{1, 1, 3, 1})
        };
        Voting voting = new Voting(estimators, Voting.HARD);
        voting.fit(X, y);

        int[] predictions = voting.predict(X);
        NdArray proba = voting.predictProba(X);
        assertEquals(4, proba.getShape().get(0));
        assertEquals(3, proba.getShape().get(1));

        double[] expected = {
                2.0 / 3, 1.0 / 3, 0.0,
                0.0, 2.0 / 3, 1.0 / 3,
                0.0, 0.0, 1.0,
                1.0 / 3, 2.0 / 3, 0.0
        };
        for (int i = 0; i < 4; i++) {
            double sum = 0;
            int bestClass = 0;
            double bestProb = -1;
            for (int c = 0; c < 3; c++) {
                double v = ((Number) proba.get(i, c)).doubleValue();
                assertEquals(expected[i * 3 + c], v, 1e-6);
                sum += v;
                if (v > bestProb) {
                    bestProb = v;
                    bestClass = c;
                }
            }
            assertEquals(1.0, sum, 1e-6);
            assertEquals(predictions[i], bestClass);
        }
    }

    private static class FixedEstimator implements Estimator {
        private final int[] predictions;

        FixedEstimator(int[] predictions) {
            this.predictions = predictions;
        }

        @Override
        public void fit(NdArray X, Object y) {
        }

        @Override
        public Object predict(NdArray X) {
            return predictions;
        }

        @Override
        public NdArray predictProba(NdArray X) {
            throw new UnsupportedOperationException("hard voting should not call predictProba");
        }
    }

    /**
     * Adapter to use DecisionTree as Estimator.
     */
    private static class DecisionTreeAdapter implements Estimator {
        private final DecisionTree tree;

        DecisionTreeAdapter(DecisionTree tree) {
            this.tree = tree;
        }

        @Override
        /**
         * fit方法。
         *      * @param X NdArray类型参数
         * @param y Object类型参数
         */
        public void fit(NdArray X, Object y) {
            if (y instanceof int[]) {
                tree.fit(X, (int[]) y);
            }
        }

        @Override
        /**
         * predict方法。
         *      * @param X NdArray类型参数
         * @return Object类型返回值
         */
        public Object predict(NdArray X) {
            return tree.predict(X);
        }

        @Override
        /**
         * predictProba方法。
         *      * @param X NdArray类型参数
         * @return NdArray类型返回值
         */
        public NdArray predictProba(NdArray X) {
            return tree.predictProba(X);
        }
    }
}