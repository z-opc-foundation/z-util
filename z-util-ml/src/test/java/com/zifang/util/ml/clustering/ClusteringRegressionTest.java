package com.zifang.util.ml.clustering;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for KMeans/DBSCAN/GMM.
 */
class ClusteringRegressionTest {

    private static NdArray createNdArray(double[][] data) {
        int rows = data.length;
        int cols = data[0].length;
        double[] flat = new double[rows * cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) flat[i * cols + j] = data[i][j];
        }
        return NdArray.array(flat, DType.FLOAT32).reshape(rows, cols);
    }

    @Test
    void testKMeansConvergesFromInitialStateAndIsReproducible() {
        double[][] data = new double[40][2];
        for (int i = 0; i < 20; i++) {
            data[i][0] = i % 5 * 0.05;
            data[i][1] = (i / 5) % 4 * 0.05;
            data[20 + i][0] = 10.0 + i % 5 * 0.05;
            data[20 + i][1] = 10.0 + (i / 5) % 4 * 0.05;
        }
        NdArray X = createNdArray(data);

        KMeans km = new KMeans(2, 100, 1e-6);
        km.setSeed(7);
        int[] labels = km.fitPredict(X);
        // First 20 should share one label, last 20 the other, and labels must differ
        assertTrue(labels[0] != labels[20], "KMeans must separate two clusters");
        for (int i = 0; i < 20; i++) {
            assertEquals(labels[0], labels[i]);
            assertEquals(labels[20], labels[20 + i]);
        }

        KMeans km2 = new KMeans(2, 100, 1e-6);
        km2.setSeed(7);
        int[] labels2 = km2.fitPredict(X);
        assertArrayEquals(labels, labels2, "KMeans must be reproducible with fixed seed");

        NdArray tiny = createNdArray(new double[][]{{0, 0}, {1, 1}, {2, 2}});
        KMeans tooMany = new KMeans(5, 10, 1e-6);
        assertThrows(IllegalArgumentException.class, () -> tooMany.fit(tiny));
    }

    @Test
    void testDbscanIncludesSelfInRegionQueryAndPredictBatchLength() {
        // 4 points all within eps=0.2 of each other; minPts=4 requires self-count
        double[][] pts = {{0.0, 0.0}, {0.1, 0.0}, {0.0, 0.1}, {0.1, 0.1}};
        NdArray X = createNdArray(pts);
        DBSCAN dbscan = new DBSCAN(0.2, 4);
        int[] labels = dbscan.fit(X);
        for (int i = 0; i < 4; i++) {
            assertEquals(0, labels[i], "Core points must include themselves: index " + i);
        }

        // All-noise training data; predict on a different batch size must return one label per test sample
        double[][] sparse = {{0, 0}, {10, 10}, {20, 20}, {30, 30}, {40, 40}};
        DBSCAN noiseDb = new DBSCAN(0.01, 2);
        noiseDb.fit(createNdArray(sparse));
        int[] testPred = noiseDb.predict(createNdArray(new double[][]{{1, 1}, {2, 2}, {3, 3}}));
        assertEquals(3, testPred.length);
        for (int p : testPred) assertEquals(-1, p);
    }

    @Test
    void testGmmPredictProbaUsesTestBatchSize() {
        double[][] data = new double[60][2];
        for (int i = 0; i < 30; i++) {
            data[i][0] = (i % 5) * 0.05;
            data[i][1] = (i / 5) * 0.05;
            data[30 + i][0] = 5.0 + (i % 5) * 0.05;
            data[30 + i][1] = 5.0 + (i / 5) * 0.05;
        }
        NdArray X = createNdArray(data);
        GMM gmm = new GMM(2, 100, 1e-6);
        gmm.setSeed(42);
        gmm.fit(X);

        NdArray test = createNdArray(new double[][]{{0.1, 0.1}, {0.2, 0.0}, {5.0, 5.0}, {5.1, 5.2}, {0.0, 0.1}});
        NdArray proba = gmm.predictProba(test);
        assertEquals(5, proba.getShape().get(0));
        assertEquals(2, proba.getShape().get(1));
        for (int i = 0; i < 5; i++) {
            double sum = 0;
            for (int c = 0; c < 2; c++) {
                double v = ((Number) com.zifang.util.math.array.Array.get(proba.getData(), i * 2 + c)).doubleValue();
                assertTrue(Double.isFinite(v) && v >= 0);
                sum += v;
            }
            assertEquals(1.0, sum, 1e-6);
        }
    }
}
