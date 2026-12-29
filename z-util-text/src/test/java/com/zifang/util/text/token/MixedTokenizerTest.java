package com.zifang.util.text.token;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分词口径的正反两侧：中英各自切对、停用词丢掉、单字汉字不再被整段丢弃。
 */
public class MixedTokenizerTest {

    private final MixedTokenizer tokenizer = new MixedTokenizer();

    @Test
    public void latinWordsLowercasedAndStopWordsDropped() {
        List<String> terms = tokenizer.tokenize("The Quick Brown Fox");
        assertTrue(terms.contains("quick"));
        assertTrue(terms.contains("brown"));
        assertTrue(terms.contains("fox"));
        assertFalse( terms.contains("the"), "停用词必须丢掉");
    }

    @Test
    public void cjkProducesUnigramAndBigram() {
        List<String> terms = tokenizer.tokenize("编程语言");
        assertTrue(terms.contains("编"));
        assertTrue(terms.contains("程"));
        assertTrue(terms.contains("语"));
        assertTrue(terms.contains("言"));
        assertTrue(terms.contains("编程"));
        assertTrue(terms.contains("程语"));
        assertTrue(terms.contains("语言"));
    }

    @Test
    public void singleCjkCharIsKept() {
        // 被收编的原实现对所有 token 一律「长度 ≤ 1 就丢」，单字汉字会被整段丢掉
        List<String> terms = tokenizer.tokenize("猫");
        assertTrue( terms.contains("猫"), "单个汉字必须产出 unigram");
    }

    @Test
    public void cjkStopWordUnigramDroppedButBigramKept() {
        List<String> terms = tokenizer.tokenize("我的书");
        assertFalse( terms.contains("的"), "停用词单字必须丢");
        assertTrue( terms.contains("我的") || terms.contains("的书"), "bigram 保留");
    }

    @Test
    public void shortLatinTokenDroppedByMinLength() {
        List<String> terms = tokenizer.tokenize("a bc");
        assertFalse(terms.contains("a"));
        assertTrue(terms.contains("bc"));
    }

    @Test
    public void nullAndEmptyReturnEmptyList() {
        assertTrue(tokenizer.tokenize(null).isEmpty());
        assertTrue(tokenizer.tokenize("").isEmpty());
        assertTrue(tokenizer.tokenize("   \n\t ").isEmpty());
    }

    @Test
    public void customStopWordsAndMinLengthAreHonoured() {
        MixedTokenizer custom = new MixedTokenizer(
                new HashSet<>(Collections.singletonList("quick")), 4);
        List<String> terms = custom.tokenize("quick brown fox");
        assertFalse( terms.contains("quick"), "自定义停用词生效");
        assertFalse( terms.contains("fox"), "最小长度 4：brown 保留、fox 丢掉");
        assertTrue(terms.contains("brown"));
    }

    @Test
    public void nameIsStable() {
        assertEquals(MixedTokenizer.NAME, tokenizer.name());
    }

    @Test
    public void mixedTextSplitsBothScripts() {
        List<String> terms = tokenizer.tokenize("z-util 工具库 v2");
        assertTrue(terms.containsAll(Arrays.asList("util", "工具", "具库")));
    }
}
