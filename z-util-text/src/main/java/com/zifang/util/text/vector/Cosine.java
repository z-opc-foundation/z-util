package com.zifang.util.text.vector;

/**
 * 余弦相似度（收编 z-kb {@code LocalHashEmbedding.cosine} / z-memory {@code MemoryScoring} 三处副本）。
 * <p>
 * 口径：入参为空、长度不等或任一侧是零向量时返回 0；结果截断到 [-1, 1]。
 * <p>
 * 线程安全：无状态，线程安全。
 */
public final class Cosine {

    private Cosine() {
    }

    public static double similarity(double[] left, double[] right) {
        if (left == null || right == null || left.length != right.length || left.length == 0) {
            return 0d;
        }
        double dot = 0d;
        double leftNorm = 0d;
        double rightNorm = 0d;
        for (int i = 0; i < left.length; i++) {
            dot += left[i] * right[i];
            leftNorm += left[i] * left[i];
            rightNorm += right[i] * right[i];
        }
        if (leftNorm == 0d || rightNorm == 0d) {
            return 0d;
        }
        double value = dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
        if (value > 1d) {
            return 1d;
        }
        if (value < -1d) {
            return -1d;
        }
        return value;
    }
}
