package com.zifang.util.text.vector;

import com.zifang.util.text.token.MixedTokenizer;
import com.zifang.util.text.token.Tokenizer;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地确定性向量：分词后按词频加权做特征哈希（FNV-1a），再 L2 归一化。
 * <p>
 * 收编 z-kb {@code LocalHashEmbedding}（384 维）与 z-memory {@code HashingEmbeddingProvider}（256 维）——
 * 两处维度不同但算法一致，收口后维度由构造参数决定。
 * <p>
 * 只用于**无模型环境下的本地召回**，不代表生产嵌入模型；{@link #model()} 随块写入索引，
 * 换实现后按标识重建即可。
 * <p>
 * 线程安全：不可变配置，线程安全。
 */
public class HashingEmbedding {

    public static final String DEFAULT_MODEL = "local-hash-ngram-v1";
    public static final int DEFAULT_DIMENSION = 384;

    private static final int FNV_OFFSET_BASIS = 0x811c9dc5;
    private static final int FNV_PRIME = 0x01000193;

    private final int dimension;
    private final Tokenizer tokenizer;
    private final String model;

    public HashingEmbedding() {
        this(DEFAULT_DIMENSION, new MixedTokenizer());
    }

    public HashingEmbedding(int dimension, Tokenizer tokenizer) {
        this(dimension, tokenizer, DEFAULT_MODEL);
    }

    public HashingEmbedding(int dimension, Tokenizer tokenizer, String model) {
        if (dimension <= 0) throw new IllegalArgumentException("dimension must be > 0");
        if (tokenizer == null) throw new IllegalArgumentException("tokenizer must not be null");
        this.dimension = dimension;
        this.tokenizer = tokenizer;
        this.model = model == null ? DEFAULT_MODEL : model;
    }

    public String model() {
        return model;
    }

    public int dimension() {
        return dimension;
    }

    /**
     * 文本 → 归一化向量（空文本返回零向量，长度恒为 {@link #dimension()}）。
     */
    public double[] embed(String text) {
        double[] vector = new double[dimension];
        List<String> tokens = tokenizer.tokenize(text);
        if (tokens.isEmpty()) {
            return vector;
        }
        Map<String, Integer> frequencies = new HashMap<>();
        for (String token : tokens) {
            frequencies.merge(token, 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> entry : frequencies.entrySet()) {
            double weight = 1.0d + Math.log(entry.getValue());
            int hash = fnv1a(entry.getKey());
            int index = Math.floorMod(hash, dimension);
            int sign = ((hash >>> 16) & 1) == 0 ? 1 : -1;
            vector[index] += sign * weight;
        }
        double norm = 0d;
        for (double value : vector) {
            norm += value * value;
        }
        if (norm > 0d) {
            double root = Math.sqrt(norm);
            for (int i = 0; i < vector.length; i++) {
                vector[i] = vector[i] / root;
            }
        }
        return vector;
    }

    /**
     * 文本 → 向量 → 与另一段文本的余弦相似度。
     */
    public double similarity(String left, String right) {
        return Cosine.similarity(embed(left), embed(right));
    }

    private static int fnv1a(String value) {
        int hash = FNV_OFFSET_BASIS;
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xff);
            hash *= FNV_PRIME;
        }
        return hash;
    }
}
