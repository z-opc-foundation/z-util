package com.zifang.util.text.token;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class MixedTokenizerAuditTest {

    @Test
    public void mixedTokenKeepsLatinDigitsAndCjkSegments() {
        MixedTokenizer tokenizer = new MixedTokenizer();
        List<String> terms = tokenizer.tokenize("Python3编程");
        assertTrue(terms.contains("python3"), "拉丁字母数字段必须保留: " + terms);
        assertTrue(terms.contains("编"), "CJK 单字保留: " + terms);
        assertTrue(terms.contains("程"), "CJK 单字保留: " + terms);
        assertTrue(terms.contains("编程"), "CJK 二元组保留: " + terms);
    }
}
