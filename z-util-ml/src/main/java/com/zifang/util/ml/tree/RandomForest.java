package com.zifang.util.ml.tree;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

import java.util.Arrays;
import java.util.Random;
import java.util.TreeSet;

/**
 * Random Forest ensemble classifier
 * Uses bootstrap sampling and random feature selection
 * Aggregates predictions via majority vote
 */
public class RandomForest {
    private static final long DEFAULT_SEED = 42L;
    private int nEstimators;
    private int maxDepth;
    private int minSamplesSplit;
    private int maxFeatures;
    private DecisionTree[] trees;
    private int[][] treeFeatureIndices;
    private int[] classLabels;
    private Random random;

    /**
     * RandomForest方法。
     * * @param nEstimators int类型参数
     *
     * @param maxDepth        int类型参数
     * @param minSamplesSplit int类型参数
     * @param maxFeatures     int类型参数
     */
    public RandomForest(int nEstimators, int maxDepth, int minSamplesSplit, int maxFeatures) {
        this.nEstimators = nEstimators;
        this.maxDepth = maxDepth;
        this.minSamplesSplit = minSamplesSplit;
        this.maxFeatures = maxFeatures;
        this.trees = new DecisionTree[nEstimators];
        this.random = new Random(DEFAULT_SEED);
    }

    public void setSeed(long seed) {
        this.random = new Random(seed);
    }

    /**
     * fit方法。
     * * @param X NdArray类型参数
     *
     * @param y int[]类型参数
     */
    public void fit(NdArray X, int[] y) {
        if (X.ndim() != 2) {
            throw new IllegalArgumentException("X must be 2D");
        }
        int nSamples = X.getShape().get(0);
        int nFeatures = X.getShape().get(1);
        if (nSamples == 0 || nSamples != y.length) {
            throw new IllegalArgumentException("X and y must be non-empty and have matching sample counts");
        }
        TreeSet<Integer> uniqueLabels = new TreeSet<>();
        for (int label : y) {
            uniqueLabels.add(label);
        }
        this.classLabels = new int[uniqueLabels.size()];
        int idx = 0;
        for (int label : uniqueLabels) {
            classLabels[idx++] = label;
        }

        if (this.maxFeatures <= 0) {
            this.maxFeatures = Math.max(1, (int) Math.sqrt(nFeatures));
        }
        if (this.maxFeatures > nFeatures) {
            this.maxFeatures = nFeatures;
        }

        double[][] Xdata = toDouble2D(X);
        this.treeFeatureIndices = new int[nEstimators][];

        for (int i = 0; i < nEstimators; i++) {
            int[] bootstrapIndices = bootstrapSample(nSamples);
            int[] featureIndices = randomFeatureIndices(nFeatures);
            treeFeatureIndices[i] = featureIndices;

            double[][] XBootstrap = new double[nSamples][maxFeatures];
            int[] yBootstrap = new int[nSamples];
            for (int j = 0; j < nSamples; j++) {
                int origIdx = bootstrapIndices[j];
                yBootstrap[j] = y[origIdx];
                for (int k = 0; k < maxFeatures; k++) {
                    XBootstrap[j][k] = Xdata[origIdx][featureIndices[k]];
                }
            }

            DecisionTree tree = new DecisionTree(maxDepth, minSamplesSplit, 1);
            NdArray XbootstrapNd = createNdArray(XBootstrap, nSamples, maxFeatures);
            tree.fit(XbootstrapNd, yBootstrap);
            trees[i] = tree;
        }
    }

    private double[][] selectTreeFeatures(double[][] Xdata, int treeIndex) {
        int[] featureIndices = treeFeatureIndices[treeIndex];
        int nSamples = Xdata.length;
        int nCols = featureIndices.length;
        double[][] selected = new double[nSamples][nCols];
        for (int i = 0; i < nSamples; i++) {
            for (int j = 0; j < nCols; j++) {
                selected[i][j] = Xdata[i][featureIndices[j]];
            }
        }
        return selected;
    }

    private int labelIndex(int label) {
        for (int i = 0; i < classLabels.length; i++) {
            if (classLabels[i] == label) {
                return i;
            }
        }
        return -1;
    }

    public int[] predict(NdArray X) {
        int nSamples = X.getShape().get(0);
        double[][] Xdata = toDouble2D(X);
        int nClasses = classLabels.length;
        int[] finalPredictions = new int[nSamples];

        for (int i = 0; i < nSamples; i++) {
            int[] votes = new int[nClasses];
            for (int t = 0; t < nEstimators; t++) {
                double[][] selected = selectTreeFeatures(Xdata, t);
                NdArray selectedNd = createNdArray(selected, nSamples, selected[0].length);
                int[] treePred = trees[t].predict(selectedNd);
                int label = treePred[i];
                int mapped = labelIndex(label);
                if (mapped >= 0) {
                    votes[mapped]++;
                }
            }
            int maxVote = -1;
            int bestClass = 0;
            for (int c = 0; c < nClasses; c++) {
                if (votes[c] > maxVote) {
                    maxVote = votes[c];
                    bestClass = c;
                }
            }
            finalPredictions[i] = classLabels[bestClass];
        }
        return finalPredictions;
    }

    public NdArray predictProba(NdArray X) {
        int nSamples = X.getShape().get(0);
        double[][] Xdata = toDouble2D(X);
        int nClasses = classLabels.length;
        double[][] avgProba = new double[nSamples][nClasses];

        for (int t = 0; t < nEstimators; t++) {
            double[][] selected = selectTreeFeatures(Xdata, t);
            NdArray selectedNd = createNdArray(selected, nSamples, selected[0].length);
            NdArray treeProba = trees[t].predictProba(selectedNd);
            double[][] probaData = toDouble2D(treeProba);
            int[] treeLabels = trees[t].getClassLabels();
            for (int j = 0; j < nSamples; j++) {
                for (int k = 0; k < treeLabels.length; k++) {
                    int global = labelIndex(treeLabels[k]);
                    if (global >= 0) {
                        avgProba[j][global] += probaData[j][k];
                    }
                }
            }
        }

        for (int i = 0; i < nSamples; i++) {
            double sum = 0;
            for (int c = 0; c < nClasses; c++) {
                sum += avgProba[i][c];
            }
            if (sum > 0) {
                for (int c = 0; c < nClasses; c++) {
                    avgProba[i][c] /= sum;
                }
            }
        }
        return createNdArray(avgProba, nSamples, nClasses);
    }

    private int[] bootstrapSample(int nSamples) {
        int[] indices = new int[nSamples];
        for (int i = 0; i < nSamples; i++) {
            indices[i] = random.nextInt(nSamples);
        }
        return indices;
    }

    private int[] randomFeatureIndices(int nFeatures) {
        int[] shuffled = new int[nFeatures];
        for (int i = 0; i < nFeatures; i++) {
            shuffled[i] = i;
        }

        // Fisher-Yates shuffle
        for (int i = nFeatures - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int temp = shuffled[i];
            shuffled[i] = shuffled[j];
            shuffled[j] = temp;
        }

        int[] result = new int[maxFeatures];
        for (int i = 0; i < maxFeatures; i++) {
            result[i] = shuffled[i];
        }
        return result;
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
}
