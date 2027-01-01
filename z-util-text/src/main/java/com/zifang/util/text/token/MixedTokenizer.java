package com.zifang.util.text.token;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 中英混合分词器（收编 z-vector {@code SimpleTokenizer} + z-memory {@code MemoryTokens} 口径）。
 * <p>
 * 规则：
 * <ul>
 *   <li>先按「连续的字母/数字」切出 token，全部转小写；</li>
 *   <li>拉丁 token：去掉停用词与长度不足 {@code minLatinLength} 的碎片；</li>
 *   <li>含 CJK 的 token：拆成单字（unigram）+ 相邻双字（bigram），单字里的停用词丢掉 ——
 *       这样「编程」与「编」都能命中，召回不靠词典；</li>
 * </ul>
 * <p>
 * 与被收编实现的差异（都是有意的）：
 * <ul>
 *   <li>原实现对所有 token 一律「长度 ≤ 1 就丢」，会把**单个汉字**整段丢掉；
 *       这里只对拉丁 token 应用最小长度，CJK 单字照常产出 unigram。</li>
 *   <li>停用词表与最小长度可注入，便于各仓保留自己的口径而不必再复制一份实现。</li>
 * </ul>
 * <p>
 * 线程安全：不可变配置 + 局部变量，线程安全。
 */
public class MixedTokenizer implements Tokenizer {

    public static final String NAME = "mixed-cjk-latin-v1";

    private static final Pattern WORD_PATTERN = Pattern.compile("[\\p{L}\\p{N}]+");

    /** 默认停用词（英文 + 中文），收编自 z-vector SimpleTokenizer。 */
    public static final Set<String> DEFAULT_STOP_WORDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            // English
            "the", "a", "an", "is", "are", "was", "were", "be", "been", "being",
            "have", "has", "had", "do", "does", "did", "will", "would", "could",
            "should", "may", "might", "shall", "can", "need", "dare", "ought",
            "used", "to", "of", "in", "for", "on", "with", "at", "by", "from",
            "as", "into", "through", "during", "before", "after", "above", "below",
            "between", "out", "off", "over", "under", "again", "further", "then",
            "once", "here", "there", "when", "where", "why", "how", "all", "any",
            "both", "each", "few", "more", "most", "other", "some", "such", "no",
            "nor", "not", "only", "own", "same", "so", "than", "too", "very",
            "and", "but", "or", "because", "until", "while", "it", "its",
            // 中文
            "的", "了", "在", "是", "我", "有", "和", "就", "不", "人", "都", "一",
            "一个", "上", "也", "很", "到", "说", "要", "去", "你", "会", "着",
            "没有", "看", "好", "自己", "这", "他", "她", "它"
    )));

    private final Set<String> stopWords;
    private final int minLatinLength;

    public MixedTokenizer() {
        this(DEFAULT_STOP_WORDS, 2);
    }

    /**
     * @param stopWords      停用词表（null 表示用默认表）
     * @param minLatinLength 拉丁 token 最小长度（< 1 视为 1）
     */
    public MixedTokenizer(Set<String> stopWords, int minLatinLength) {
        this.stopWords = stopWords == null ? DEFAULT_STOP_WORDS : stopWords;
        this.minLatinLength = Math.max(1, minLatinLength);
    }

    @Override
    public List<String> tokenize(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> terms = new ArrayList<>();
        Matcher matcher = WORD_PATTERN.matcher(text.toLowerCase());
        while (matcher.find()) {
            String token = matcher.group();
            // 一个 token 内可能混排 CJK 与拉丁/数字（如 "Python3编程"），按类别分段处理，
            // 两段都保留，不能因为含 CJK 就把拉丁字母数字整段丢掉
            int start = 0;
            while (start < token.length()) {
                boolean cjk = isCjkChar(token.charAt(start));
                int end = start + 1;
                while (end < token.length() && isCjkChar(token.charAt(end)) == cjk) {
                    end++;
                }
                String segment = token.substring(start, end);
                if (cjk) {
                    addCjkTerms(segment, terms);
                } else if (segment.length() >= minLatinLength && !stopWords.contains(segment)) {
                    terms.add(segment);
                }
                start = end;
            }
        }
        return terms;
    }

    @Override
    public String name() {
        return NAME;
    }

    private static boolean isCjkChar(char c) {
        return c >= '\u4E00' && c <= '\u9FFF';
    }

    /** CJK 段拆 unigram + bigram：「编程语言」→ 编/程/语/言 + 编程/程语/语言。 */
    private void addCjkTerms(String token, List<String> terms) {
        List<Character> chars = new ArrayList<>();
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (isCjkChar(c)) {
                chars.add(c);
            }
        }
        for (char c : chars) {
            String unigram = String.valueOf(c);
            if (!stopWords.contains(unigram)) {
                terms.add(unigram);
            }
        }
        for (int i = 0; i + 1 < chars.size(); i++) {
            terms.add("" + chars.get(i) + chars.get(i + 1));
        }
    }
}
