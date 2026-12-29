package com.zifang.util.text.vector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本地哈希向量与余弦：同文本自相似为 1、空文本为零向量、维度恒定、非法入参不抛异常只返 0。
 */
public class HashingEmbeddingTest {

    private final HashingEmbedding embedding = new HashingEmbedding();

    @Test
    public void sameTextIsFullySimilar() {
        double[] v = embedding.embed("z-util 工具库");
        assertEquals(1d, Cosine.similarity(v, v), 1e-9);
        assertEquals(1d, embedding.similarity("z-util 工具库", "z-util 工具库"), 1e-9);
    }

    @Test
    public void vectorIsNormalizedAndFixedDimension() {
        double[] v = embedding.embed("编程语言与检索");
        assertEquals(HashingEmbedding.DEFAULT_DIMENSION, v.length);
        double norm = 0d;
        for (double x : v) {
            norm += x * x;
        }
        assertEquals(1d, Math.sqrt(norm), 1e-9, "L2 归一化后模长为 1");
    }

    @Test
    public void emptyTextYieldsZeroVector() {
        double[] v = embedding.embed("");
        assertEquals(HashingEmbedding.DEFAULT_DIMENSION, v.length);
        for (double x : v) {
            assertEquals(0d, x, 0d);
        }
        assertEquals(0d, Cosine.similarity(v, embedding.embed("内容")), 0d, "零向量与任何向量的余弦为 0");
    }

    @Test
    public void differentTextIsLessSimilar() {
        double s = embedding.similarity("分词与检索", "量子力学与天体物理");
        assertTrue( s < 1d, "不同文本相似度应小于 1，实际 " + s);
    }

    @Test
    public void cosineGuardsAgainstNullAndMismatch() {
        assertEquals(0d, Cosine.similarity(null, new double[]{1}), 0d);
        assertEquals(0d, Cosine.similarity(new double[]{1}, null), 0d);
        assertEquals(0d, Cosine.similarity(new double[]{1}, new double[]{1, 2}), 0d);
        assertEquals(0d, Cosine.similarity(new double[0], new double[0]), 0d);
        assertEquals(0d, Cosine.similarity(new double[]{0, 0}, new double[]{1, 1}), 0d);
    }

    @Test
    public void customDimensionAndModelAreHonoured() {
        HashingEmbedding small = new HashingEmbedding(64, new com.zifang.util.text.token.MixedTokenizer(), "m1");
        assertEquals(64, small.dimension());
        assertEquals("m1", small.model());
        assertEquals(64, small.embed("内容").length);
    }

    @Test
    public void defaultModelIdIsStable() {
        assertEquals(HashingEmbedding.DEFAULT_MODEL, embedding.model());
    }
}
