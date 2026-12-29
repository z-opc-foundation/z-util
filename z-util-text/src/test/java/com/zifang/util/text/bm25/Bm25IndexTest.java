package com.zifang.util.text.bm25;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * BM25 的正反两侧：含查询词的文档必须排在前面、不含的不得出现；删文档后统计要跟着变。
 */
public class Bm25IndexTest {

    @Test
    public void relevantDocumentRanksFirst() {
        Bm25Index index = new Bm25Index();
        index.add("d1", "z-util 工具库提供分词与检索能力");
        index.add("d2", "今天天气不错，适合出门散步");
        index.add("d3", "检索能力是本地召回的地基");

        List<Bm25Index.Scored> hits = index.search("分词 检索", 5);
        assertFalse(hits.isEmpty());
        assertEquals( "d1",  hits.get(0).docId(), "d1 同时含分词与检索，应排第一");
        assertTrue(hits.get(0).score() > 0d);
    }

    @Test
    public void irrelevantQueryReturnsNothing() {
        Bm25Index index = new Bm25Index();
        index.add("d1", "z-util 工具库");
        assertTrue(index.search("量子力学", 5).isEmpty());
    }

    @Test
    public void emptyOrNullQueryReturnsEmpty() {
        Bm25Index index = new Bm25Index();
        index.add("d1", "内容");
        assertTrue(index.search(null, 5).isEmpty());
        assertTrue(index.search("", 5).isEmpty());
        assertTrue(index.search("内容", 0).isEmpty());
    }

    @Test
    public void removeDropsDocumentAndFreesTerm() {
        Bm25Index index = new Bm25Index();
        index.add("d1", "独有词 alpha");
        index.add("d2", "无关内容");
        assertEquals(2, index.size());

        index.remove("d1");
        assertEquals(1, index.size());
        assertTrue( index.search("alpha", 5).isEmpty(), "删掉的文档不应再命中");

        index.remove("不存在的");
        assertEquals(1, index.size());
    }

    @Test
    public void reAddingSameIdReplacesPreviousContent() {
        Bm25Index index = new Bm25Index();
        index.add("d1", "旧内容 alpha");
        index.add("d1", "新内容 beta");
        assertEquals(1, index.size());
        assertTrue(index.search("alpha", 5).isEmpty());
        assertFalse(index.search("beta", 5).isEmpty());
    }

    @Test
    public void scoreOfUnknownDocumentIsZero() {
        Bm25Index index = new Bm25Index();
        index.add("d1", "内容");
        assertEquals(0d, index.score(Arrays.asList("内容"), "不存在"), 0d);
        assertEquals(0d, index.score(null, "d1"), 0d);
        assertEquals(0d, index.score(Arrays.asList(), "d1"), 0d);
    }

    @Test
    public void topKLimitsResults() {
        Bm25Index index = new Bm25Index();
        for (int i = 0; i < 5; i++) {
            index.add("d" + i, "检索 检索 检索 文档" + i);
        }
        assertEquals(2, index.search("检索", 2).size());
    }

    @Test
    public void invalidParametersRejected() {
        try {
            new Bm25Index(null, 1.5, 0.75);
            fail("tokenizer 为 null 必须拒");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            new Bm25Index(new com.zifang.util.text.token.MixedTokenizer(), 0, 0.75);
            fail("k1 必须 > 0");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            new Bm25Index(new com.zifang.util.text.token.MixedTokenizer(), 1.5, 1.5);
            fail("b 必须在 [0,1]");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
    }
}
