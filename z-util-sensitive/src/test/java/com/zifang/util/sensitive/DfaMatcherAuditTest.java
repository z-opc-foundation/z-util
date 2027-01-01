package com.zifang.util.sensitive;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class DfaMatcherAuditTest {

    @Test
    public void shorterWordMatchEndsAtMatchedWordNotTriePathEnd() {
        DfaMatcher matcher = WordDictionary.create()
                .add("abcd")
                .add("abcdef")
                .build();

        // 文本 abcde：路径能走到 abcde 的 abc d 节点终止，但后续 e 不再匹配词条
        List<SensitiveMatch> hits = matcher.match("abcde");
        assertEquals(1, hits.size());
        SensitiveMatch hit = hits.get(0);
        assertEquals("abcd", hit.value());
        assertEquals(0, hit.start());
        assertEquals(4, hit.end());
    }
}
