package com.zifang.util.text.bm25;

import com.zifang.util.text.token.MixedTokenizer;
import com.zifang.util.text.token.Tokenizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存 Okapi BM25 索引（收编 z-vector {@code BM25Scorer} + z-kb {@code Bm25Searcher}）。
 * <p>
 * 公式：{@code BM25(D,Q) = Σ IDF(qi) · (f(qi,D)·(k1+1)) / (f(qi,D) + k1·(1-b+b·|D|/avgdl))}，
 * 其中 {@code IDF = ln((N-df+0.5)/(df+0.5)+1)}。
 * <p>
 * 收编前两处实现的 k1 不一致（z-vector 1.5 / z-kb 1.2），默认取 1.5、b=0.75（Elasticsearch 口径），
 * 需要别的口径就注入构造参数 —— 口径由调用方显式选，不再各写一份。
 * <p>
 * 线程安全：读写都 synchronized（索引规模是「本地召回」量级，不追求并发吞吐）。
 */
public class Bm25Index {

    public static final double DEFAULT_K1 = 1.5;
    public static final double DEFAULT_B = 0.75;

    private final double k1;
    private final double b;
    private final Tokenizer tokenizer;

    private final Map<String, Map<String, Integer>> docTermFreq = new LinkedHashMap<>();
    private final Map<String, Integer> docFreq = new HashMap<>();
    private final Map<String, Integer> docLength = new HashMap<>();
    private long totalLength;

    public Bm25Index() {
        this(new MixedTokenizer(), DEFAULT_K1, DEFAULT_B);
    }

    public Bm25Index(Tokenizer tokenizer, double k1, double b) {
        if (tokenizer == null) throw new IllegalArgumentException("tokenizer must not be null");
        if (k1 <= 0) throw new IllegalArgumentException("k1 must be > 0");
        if (b < 0 || b > 1) throw new IllegalArgumentException("b must be within [0,1]");
        this.tokenizer = tokenizer;
        this.k1 = k1;
        this.b = b;
    }

    /**
     * 加入（或覆盖）一篇文档。
     */
    public synchronized void add(String docId, String text) {
        if (docId == null) throw new IllegalArgumentException("docId must not be null");
        if (docTermFreq.containsKey(docId)) {
            remove(docId);
        }
        List<String> terms = tokenizer.tokenize(text);
        Map<String, Integer> tf = new HashMap<>();
        for (String term : terms) {
            tf.merge(term, 1, Integer::sum);
        }
        docTermFreq.put(docId, tf);
        docLength.put(docId, terms.size());
        totalLength += terms.size();
        for (String term : tf.keySet()) {
            docFreq.merge(term, 1, Integer::sum);
        }
    }

    /**
     * 移除一篇文档（不存在则忽略）。
     */
    public synchronized void remove(String docId) {
        Map<String, Integer> tf = docTermFreq.remove(docId);
        if (tf == null) {
            return;
        }
        Integer len = docLength.remove(docId);
        if (len != null) {
            totalLength -= len;
        }
        for (String term : tf.keySet()) {
            docFreq.computeIfPresent(term, (k, v) -> v <= 1 ? null : v - 1);
        }
    }

    public synchronized int size() {
        return docTermFreq.size();
    }

    /**
     * 单文档打分（查询词由调用方给；空查询返回 0）。
     */
    public synchronized double score(List<String> queryTerms, String docId) {
        if (queryTerms == null || queryTerms.isEmpty()) {
            return 0d;
        }
        Map<String, Integer> tf = docTermFreq.get(docId);
        Integer len = docLength.get(docId);
        if (tf == null || len == null) {
            return 0d;
        }
        int n = docTermFreq.size();
        double avgdl = averageLength();
        if (avgdl <= 0) {
            return 0d;
        }
        double score = 0d;
        for (String term : queryTerms) {
            int f = tf.getOrDefault(term, 0);
            int df = docFreq.getOrDefault(term, 0);
            if (f == 0 || df == 0) {
                continue;
            }
            double idf = Math.log((n - df + 0.5d) / (df + 0.5d) + 1d);
            double tfNorm = (f * (k1 + 1)) / (f + k1 * (1 - b + b * len / avgdl));
            score += idf * tfNorm;
        }
        return score;
    }

    /**
     * 检索：按分数降序返回前 topK 篇（分数为 0 的不返回）。
     */
    public synchronized List<Scored> search(String query, int topK) {
        if (query == null || query.isEmpty() || topK <= 0) {
            return Collections.emptyList();
        }
        List<String> queryTerms = tokenizer.tokenize(query);
        if (queryTerms.isEmpty()) {
            return Collections.emptyList();
        }
        List<Scored> scored = new ArrayList<>();
        for (String docId : docTermFreq.keySet()) {
            double s = score(queryTerms, docId);
            if (s > 0d) {
                scored.add(new Scored(docId, s));
            }
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed());
        return scored.size() <= topK ? scored : new ArrayList<>(scored.subList(0, topK));
    }

    private double averageLength() {
        int n = docTermFreq.size();
        return n == 0 ? 0d : (double) totalLength / n;
    }

    public double k1() {
        return k1;
    }

    public double b() {
        return b;
    }

    /**
     * 一条检索结果。
     */
    public static final class Scored {
        private final String docId;
        private final double score;

        public Scored(String docId, double score) {
            this.docId = docId;
            this.score = score;
        }

        public String docId() {
            return docId;
        }

        public double score() {
            return score;
        }

        @Override
        public String toString() {
            return docId + "=" + score;
        }
    }
}
