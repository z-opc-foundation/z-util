package com.zifang.util.ml.tree;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

import java.util.Arrays;
import java.util.Random;
import java.util.TreeSet;

/**
 * Gradient Boosting (simplified XGBoost-style) with second-order gradient information.
 * <p>
 * Binary and multi-class classification use the softmax objective. Each boosting
 * round fits one regression tree per class on the negative gradient / hessian
 * pseudo-residuals. Leaf values are -sum(g)/(sum(h)+lambda).
 */
public class XGBoost {
    private static final long DEFAULT_SEED = 42L;

    private int nEstimators;
    private double learningRate;
    private int maxDepth;
    private int minChildWeight;
    private double subsample;
    private double colsampleBytree;
    private double lambda;
    private double alpha;
    private RegressionTree[] trees;
    private double[] weights;
    private int nClasses;
    private int nFeatures;
    private int[] classLabels;
    private Random random;

    public XGBoost(int nEstimators, double learningRate, int maxDepth, int minChildWeight,
                   double subsample, double colsampleBytree, double lambda, double alpha) {
        this.nEstimators = nEstimators;
        this.learningRate = learningRate;
        this.maxDepth = maxDepth;
        this.minChildWeight = minChildWeight;
        this.subsample = subsample;
        this.colsampleBytree = colsampleBytree;
        this.lambda = lambda;
        this.alpha = alpha;
        this.random = new Random(DEFAULT_SEED);
    }

    public void setSeed(long seed) {
        this.random = new Random(seed);
    }

    public void fit(NdArray X, int[] y) {
        if (X.ndim() != 2) {
            throw new IllegalArgumentException("X must be 2D");
        }
        int nSamples = X.getShape().get(0);
        int nFeat = X.getShape().get(1);
        if (nSamples != y.length || nSamples == 0) {
            throw new IllegalArgumentException("X and y sample counts must match and be non-empty");
        }
        this.nFeatures = nFeat;

        TreeSet<Integer> uniqueLabels = new TreeSet<>();
        for (int label : y) {
            uniqueLabels.add(label);
        }
        this.classLabels = new int[uniqueLabels.size()];
        int idx = 0;
        for (int label : uniqueLabels) {
            classLabels[idx++] = label;
        }
        this.nClasses = classLabels.length;

        double[][] Xdata = toDouble2D(X);
        double[][] yOneHot = new double[nSamples][nClasses];
        for (int i = 0; i < nSamples; i++) {
            int cls = classIndex(y[i]);
            yOneHot[i][cls] = 1.0;
        }

        this.trees = new RegressionTree[nEstimators * nClasses];
        this.weights = new double[nClasses];
        double[][] f = new double[nSamples][nClasses];

        for (int iter = 0; iter < nEstimators; iter++) {
            // Softmax probabilities at the current raw scores.
            double[][] probs = new double[nSamples][nClasses];
            for (int i = 0; i < nSamples; i++) {
                double max = f[i][0];
                for (int c = 1; c < nClasses; c++) {
                    max = Math.max(max, f[i][c]);
                }
                double sum = 0.0;
                for (int c = 0; c < nClasses; c++) {
                    probs[i][c] = Math.exp(f[i][c] - max);
                    sum += probs[i][c];
                }
                for (int c = 0; c < nClasses; c++) {
                    probs[i][c] /= sum;
                }
            }

            int sampleSize = Math.max(1, (int) Math.round(nSamples * subsample));
            sampleSize = Math.min(sampleSize, nSamples);
            int[] sampleIndices = subsampleIndices(nSamples, sampleSize);
            int nSelectedFeatures = Math.max(1, Math.min(nFeatures,
                    (int) Math.round(nFeatures * colsampleBytree)));
            int[] featureIndices = selectRandomFeatures(nFeatures, nSelectedFeatures);

            double[][] XSample = new double[sampleSize][nFeatures];
            for (int i = 0; i < sampleSize; i++) {
                XSample[i] = Arrays.copyOf(Xdata[sampleIndices[i]], nFeatures);
            }

            for (int c = 0; c < nClasses; c++) {
                double[] gradSample = new double[sampleSize];
                double[] hessSample = new double[sampleSize];
                for (int i = 0; i < sampleSize; i++) {
                    int orig = sampleIndices[i];
                    double p = probs[orig][c];
                    gradSample[i] = p - yOneHot[orig][c];
                    hessSample[i] = Math.max(p * (1.0 - p), 1e-6);
                }

                RegressionTree tree = new RegressionTree(maxDepth, minChildWeight, nFeatures);
                tree.fitWithGradients(XSample, gradSample, hessSample, featureIndices, lambda, alpha);

                double[] treePredictions = tree.predict(Xdata);
                for (int i = 0; i < nSamples; i++) {
                    f[i][c] += learningRate * treePredictions[i];
                }
                trees[iter * nClasses + c] = tree;
            }
        }
    }

    public NdArray predict(NdArray X) {
        int nSamples = X.getShape().get(0);
        double[][] Xdata = toDouble2D(X);
        double[][] logits = new double[nSamples][nClasses];
        for (int c = 0; c < nClasses; c++) {
            for (int iter = 0; iter < nEstimators; iter++) {
                RegressionTree tree = trees[iter * nClasses + c];
                if (tree != null) {
                    double[] predictions = tree.predict(Xdata);
                    for (int i = 0; i < nSamples; i++) {
                        logits[i][c] += learningRate * predictions[i];
                    }
                }
            }
        }
        return createNdArray(logits, nSamples, nClasses);
    }

    public int[] predictClass(NdArray X) {
        int nSamples = X.getShape().get(0);
        NdArray logits = predict(X);
        double[][] logitsData = toDouble2D(logits);
        int[] predictions = new int[nSamples];
        for (int i = 0; i < nSamples; i++) {
            int bestClass = 0;
            double maxLogit = logitsData[i][0];
            for (int c = 1; c < nClasses; c++) {
                if (logitsData[i][c] > maxLogit) {
                    maxLogit = logitsData[i][c];
                    bestClass = c;
                }
            }
            predictions[i] = classLabels != null ? classLabels[bestClass] : bestClass;
        }
        return predictions;
    }

    private int classIndex(int label) {
        for (int i = 0; i < classLabels.length; i++) {
            if (classLabels[i] == label) {
                return i;
            }
        }
        return -1;
    }

    private int[] subsampleIndices(int n, int size) {
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        for (int i = n - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
        return Arrays.copyOf(order, size);
    }

    private int[] selectRandomFeatures(int nFeat, int nSelect) {
        int[] indices = new int[nFeat];
        for (int i = 0; i < nFeat; i++) {
            indices[i] = i;
        }
        for (int i = nFeat - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int temp = indices[i];
            indices[i] = indices[j];
            indices[j] = temp;
        }
        return Arrays.copyOf(indices, nSelect);
    }

    private double[][] toDouble2D(NdArray arr) {
        Object data = arr.getData();
        int nRows = arr.getShape().get(0);
        int nCols = arr.getShape().get(1);
        double[][] result = new double[nRows][nCols];
        if (data instanceof double[][]) {
            double[][] d2 = (double[][]) data;
            for (int i = 0; i < nRows; i++) {
                for (int j = 0; j < nCols; j++) {
                    result[i][j] = d2[i][j];
                }
            }
        } else if (data instanceof double[]) {
            double[] d1 = (double[]) data;
            for (int i = 0; i < nRows; i++) {
                for (int j = 0; j < nCols; j++) {
                    result[i][j] = d1[i * nCols + j];
                }
            }
        } else if (data instanceof float[][]) {
            float[][] f2 = (float[][]) data;
            for (int i = 0; i < nRows; i++) {
                for (int j = 0; j < nCols; j++) {
                    result[i][j] = f2[i][j];
                }
            }
        } else if (data instanceof float[]) {
            float[] f1 = (float[]) data;
            for (int i = 0; i < nRows; i++) {
                for (int j = 0; j < nCols; j++) {
                    result[i][j] = f1[i * nCols + j];
                }
            }
        } else {
            for (int i = 0; i < nRows; i++) {
                for (int j = 0; j < nCols; j++) {
                    result[i][j] = ((Number) arr.get(i, j)).doubleValue();
                }
            }
        }
        return result;
    }

    private NdArray createNdArray(double[][] data, int rows, int cols) {
        double[] flat = new double[rows * cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                flat[i * cols + j] = data[i][j];
            }
        }
        return NdArray.array(flat, DType.FLOAT64).reshape(rows, cols);
    }

    /**
     * Regression tree base learner. The same class supports mean regression and
     * gradient-boosted regression using second-order leaf weights.
     */
    public static class RegressionTree {
        private int maxDepth;
        private int minChildWeight;
        private int nFeatures;
        private TreeNode root;

        public RegressionTree(int maxDepth, int minChildWeight, int nFeatures) {
            this.maxDepth = maxDepth;
            this.minChildWeight = minChildWeight;
            this.nFeatures = nFeatures;
        }

        public void fit(double[][] X, double[] y, int[] featureIndices) {
            int[] indices = new int[X.length];
            for (int i = 0; i < indices.length; i++) {
                indices[i] = i;
            }
            this.root = buildRegression(X, y, indices, featureIndices, 0);
        }

        /**
         * Fit using negative-gradient/hessian objective. Leaf value is
         * -sum(g)/(sum(h)+lambda) (with optional L1 soft-thresholding by alpha).
         * minChildWeight is interpreted as minimum hessian sum in each child.
         */
        public void fitWithGradients(double[][] X, double[] gradients, double[] hessians,
                                     int[] featureIndices, double lambda, double alpha) {
            if (X.length != gradients.length || X.length != hessians.length) {
                throw new IllegalArgumentException("X, gradients and hessians must have same length");
            }
            int[] indices = new int[X.length];
            for (int i = 0; i < indices.length; i++) {
                indices[i] = i;
            }
            this.root = buildGradient(X, gradients, hessians, indices, featureIndices, 0, lambda, alpha);
        }

        public double[] predict(double[][] X) {
            double[] predictions = new double[X.length];
            for (int i = 0; i < X.length; i++) {
                predictions[i] = predictSingle(X[i], root);
            }
            return predictions;
        }

        private double predictSingle(double[] x, TreeNode node) {
            if (node == null) {
                return 0.0;
            }
            if (node.isLeaf) {
                return node.value;
            }
            if (x[node.featureIndex] <= node.threshold) {
                return predictSingle(x, node.left);
            } else {
                return predictSingle(x, node.right);
            }
        }

        private TreeNode buildRegression(double[][] X, double[] y, int[] indices,
                                        int[] featureIndices, int depth) {
            int nSamples = indices.length;
            TreeNode node = new TreeNode();
            double mean = mean(y, indices);
            if (depth >= maxDepth || nSamples < Math.max(2, minChildWeight * 2)) {
                node.isLeaf = true;
                node.value = mean;
                return node;
            }

            double totalSum = 0.0;
            double totalSumSq = 0.0;
            for (int index : indices) {
                double v = y[index];
                totalSum += v;
                totalSumSq += v * v;
            }
            double bestGain = 0.0;
            int bestFeature = -1;
            double bestThreshold = 0.0;

            for (int featureIdx : featureIndices) {
                double[] values = new double[nSamples];
                for (int i = 0; i < nSamples; i++) {
                    values[i] = X[indices[i]][featureIdx];
                }
                Arrays.sort(values);
                for (int i = 0; i < nSamples - 1; i++) {
                    if (values[i] == values[i + 1]) {
                        continue;
                    }
                    double threshold = (values[i] + values[i + 1]) / 2.0;
                    double sumL = 0.0;
                    double sumSqL = 0.0;
                    int countL = 0;
                    for (int index : indices) {
                        if (X[index][featureIdx] <= threshold) {
                            double v = y[index];
                            sumL += v;
                            sumSqL += v * v;
                            countL++;
                        }
                    }
                    int countR = nSamples - countL;
                    if (countL < minChildWeight || countR < minChildWeight) {
                        continue;
                    }
                    double sumR = totalSum - sumL;
                    double sumSqR = totalSumSq - sumSqL;
                    double sseBefore = totalSumSq - totalSum * totalSum / nSamples;
                    double sseAfter = (sumSqL - sumL * sumL / countL) + (sumSqR - sumR * sumR / countR);
                    double gain = sseBefore - sseAfter;
                    if (gain > bestGain) {
                        bestGain = gain;
                        bestFeature = featureIdx;
                        bestThreshold = threshold;
                    }
                }
            }

            if (bestFeature == -1) {
                node.isLeaf = true;
                node.value = mean;
                return node;
            }

            int leftCount = 0;
            for (int index : indices) {
                if (X[index][bestFeature] <= bestThreshold) {
                    leftCount++;
                }
            }
            int[] leftIndices = new int[leftCount];
            int[] rightIndices = new int[nSamples - leftCount];
            int li = 0;
            int ri = 0;
            for (int index : indices) {
                if (X[index][bestFeature] <= bestThreshold) {
                    leftIndices[li++] = index;
                } else {
                    rightIndices[ri++] = index;
                }
            }
            node.featureIndex = bestFeature;
            node.threshold = bestThreshold;
            node.left = buildRegression(X, y, leftIndices, featureIndices, depth + 1);
            node.right = buildRegression(X, y, rightIndices, featureIndices, depth + 1);
            return node;
        }

        private TreeNode buildGradient(double[][] X, double[] g, double[] h, int[] indices,
                                       int[] featureIndices, int depth, double lambda, double alpha) {
            int nSamples = indices.length;
            TreeNode node = new TreeNode();
            double totalG = 0.0;
            double totalH = 0.0;
            for (int index : indices) {
                totalG += g[index];
                totalH += h[index];
            }
            if (depth >= maxDepth || nSamples < 2 || totalH < minChildWeight) {
                node.isLeaf = true;
                node.value = leafWeight(totalG, totalH, lambda, alpha);
                return node;
            }

            double bestGain = 0.0;
            int bestFeature = -1;
            double bestThreshold = 0.0;
            double baseScore = totalG * totalG / (totalH + lambda);

            for (int featureIdx : featureIndices) {
                double[] values = new double[nSamples];
                for (int i = 0; i < nSamples; i++) {
                    values[i] = X[indices[i]][featureIdx];
                }
                Arrays.sort(values);
                for (int i = 0; i < nSamples - 1; i++) {
                    if (values[i] == values[i + 1]) {
                        continue;
                    }
                    double threshold = (values[i] + values[i + 1]) / 2.0;
                    double gl = 0.0;
                    double hl = 0.0;
                    for (int index : indices) {
                        if (X[index][featureIdx] <= threshold) {
                            gl += g[index];
                            hl += h[index];
                        }
                    }
                    double gr = totalG - gl;
                    double hr = totalH - hl;
                    if (hl < minChildWeight || hr < minChildWeight) {
                        continue;
                    }
                    double gain = 0.5 * (gl * gl / (hl + lambda)
                            + gr * gr / (hr + lambda) - baseScore);
                    if (gain > bestGain) {
                        bestGain = gain;
                        bestFeature = featureIdx;
                        bestThreshold = threshold;
                    }
                }
            }

            if (bestFeature == -1) {
                node.isLeaf = true;
                node.value = leafWeight(totalG, totalH, lambda, alpha);
                return node;
            }

            int leftCount = 0;
            for (int index : indices) {
                if (X[index][bestFeature] <= bestThreshold) {
                    leftCount++;
                }
            }
            int[] leftIndices = new int[leftCount];
            int[] rightIndices = new int[nSamples - leftCount];
            int li = 0;
            int ri = 0;
            for (int index : indices) {
                if (X[index][bestFeature] <= bestThreshold) {
                    leftIndices[li++] = index;
                } else {
                    rightIndices[ri++] = index;
                }
            }
            node.featureIndex = bestFeature;
            node.threshold = bestThreshold;
            node.left = buildGradient(X, g, h, leftIndices, featureIndices, depth + 1, lambda, alpha);
            node.right = buildGradient(X, g, h, rightIndices, featureIndices, depth + 1, lambda, alpha);
            return node;
        }

        private double leafWeight(double sumG, double sumH, double lambda, double alpha) {
            double numerator = -sumG;
            if (alpha > 0.0) {
                if (numerator > alpha) {
                    numerator -= alpha;
                } else if (numerator < -alpha) {
                    numerator += alpha;
                } else {
                    numerator = 0.0;
                }
            }
            double denom = sumH + lambda;
            if (denom <= 0.0) {
                return 0.0;
            }
            return numerator / denom;
        }

        private double mean(double[] y, int[] indices) {
            if (indices.length == 0) {
                return 0.0;
            }
            double sum = 0.0;
            for (int index : indices) {
                sum += y[index];
            }
            return sum / indices.length;
        }

        public static class TreeNode {
            public boolean isLeaf;
            public double value;
            public TreeNode left;
            public TreeNode right;
            public int featureIndex;
            public double threshold;

            public TreeNode() {
                this.isLeaf = false;
                this.value = 0.0;
                this.left = null;
                this.right = null;
                this.featureIndex = -1;
                this.threshold = 0.0;
            }
        }
    }
}
