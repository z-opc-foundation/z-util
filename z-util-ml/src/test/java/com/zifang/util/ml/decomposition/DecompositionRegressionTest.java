package com.zifang.util.ml.decomposition;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for PCA/tSNE.
 */
class DecompositionRegressionTest {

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
    void testPcaExplainedVarianceRatioAndValidation() {
        int n = 50;
        double[][] data = new double[n][2];
        for (int i = 0; i < n; i++) {
            double x = i * 0.1;
            data[i][0] = x;
            data[i][1] = 2.0 * x + 0.001 * (i % 3);
        }
        NdArray X = createNdArray(data);
        PCA pca = new PCA(1);
        pca.fit(X);
        double ratio = pca.getExplainedVarianceRatio();
        assertTrue(ratio > 0.99 && ratio <= 1.0 + 1e-6,
                "PC1 should explain almost all variance, got " + ratio);

        NdArray projected = pca.transform(X);
        assertEquals(n, projected.getShape().get(0));
        assertEquals(1, projected.getShape().get(1));

        NdArray wrongCols = createNdArray(new double[][]{{1, 2, 3}, {4, 5, 6}});
        assertThrows(IllegalArgumentException.class, () -> pca.transform(wrongCols));

        PCA invalid = new PCA(0);
        assertThrows(IllegalArgumentException.class, () -> invalid.fit(X));
        PCA tooMany = new PCA(3);
        assertThrows(IllegalArgumentException.class, () -> tooMany.fit(X));
    }

    @Test
    void testTSneNoNaNOnZeroDistances() {
        double[][] data = new double[10][3];
        // all identical points -> distances and Student-t denominator can underflow to 0
        NdArray X = createNdArray(data);
        tSNE tsne = new tSNE(2, 5, 20, 50.0);
        tsne.setSeed(42);
        NdArray embedding = tsne.fitTransform(X);
        assertEquals(10, embedding.getShape().get(0));
        assertEquals(2, embedding.getShape().get(1));
        for (int i = 0; i < embedding.size(); i++) {
            assertTrue(Double.isFinite(((Number) com.zifang.util.math.array.Array.get(embedding.getData(), i)).doubleValue()),
                    "tSNE output must not contain NaN/Inf for zero distances");
        }
    }
}
