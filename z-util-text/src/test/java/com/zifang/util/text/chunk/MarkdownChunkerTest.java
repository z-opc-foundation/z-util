package com.zifang.util.text.chunk;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 切块的正反两侧：标题路径要对、块不得超长、重叠要生效、空输入不产块。
 */
public class MarkdownChunkerTest {

    @Test
    public void headingPathTracksHierarchy() {
        String md = "# 指南\n\n## 安装\n\n### 依赖\n\n需要 JDK 17。\n";
        List<TextChunk> chunks = new MarkdownChunker(1000, 0).chunk(md);

        assertFalse(chunks.isEmpty());
        TextChunk last = chunks.get(chunks.size() - 1);
        assertEquals("指南 > 安装 > 依赖", last.headingPath());
        assertTrue(last.text().contains("需要 JDK 17"));
    }

    @Test
    public void ordinalsAreSequentialFromZero() {
        String md = "# A\n\n内容一\n\n# B\n\n内容二\n";
        List<TextChunk> chunks = new MarkdownChunker(1000, 0).chunk(md);
        for (int i = 0; i < chunks.size(); i++) {
            assertEquals(i, chunks.get(i).ordinal());
        }
        assertTrue(chunks.size() >= 2);
    }

    @Test
    public void chunksNeverExceedMaxChars() {
        StringBuilder md = new StringBuilder("# 标题\n\n");
        for (int i = 0; i < 200; i++) {
            md.append("这是一行正文内容，用于把块撑大。\n");
        }
        List<TextChunk> chunks = new MarkdownChunker(100, 0).chunk(md.toString());
        assertTrue(chunks.size() > 1);
        for (TextChunk chunk : chunks) {
            assertTrue( chunk.text().length() <= 100, "块长 " + chunk.text().length() + " 超过上限 100");
        }
    }

    @Test
    public void singleOverlongLineIsHardSplit() {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            line.append("0123456789");
        }
        List<TextChunk> chunks = new MarkdownChunker(100, 0).chunk(line.toString());
        assertTrue(chunks.size() >= 5);
        for (TextChunk chunk : chunks) {
            assertTrue(chunk.text().length() <= 100);
        }
    }

    @Test
    public void overlapCarriesTailIntoNextChunk() {
        StringBuilder md = new StringBuilder("# 标题\n\n");
        for (int i = 0; i < 30; i++) {
            md.append("第").append(i).append("行内容\n");
        }
        List<TextChunk> noOverlap = new MarkdownChunker(60, 0).chunk(md.toString());
        List<TextChunk> overlapped = new MarkdownChunker(60, 20).chunk(md.toString());

        assertTrue(overlapped.size() >= noOverlap.size());
        boolean foundSharedTail = false;
        for (int i = 1; i < overlapped.size(); i++) {
            String prev = overlapped.get(i - 1).text();
            String cur = overlapped.get(i).text();
            String tail = prev.substring(Math.max(0, prev.length() - 20));
            if (cur.startsWith(tail)) {
                foundSharedTail = true;
            }
        }
        assertTrue( foundSharedTail, "重叠块应以「上一块尾部」开头");
    }

    @Test
    public void emptyAndNullProduceNoChunks() {
        MarkdownChunker chunker = new MarkdownChunker();
        assertTrue(chunker.chunk(null).isEmpty());
        assertTrue(chunker.chunk("").isEmpty());
        assertTrue(chunker.chunk("   \n\n  ").isEmpty());
    }

    @Test
    public void invalidParametersRejected() {
        try {
            new MarkdownChunker(0, 0);
            fail("maxChars 必须 > 0");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            new MarkdownChunker(10, 10);
            fail("overlap 必须小于 maxChars");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            new MarkdownChunker(10, -1);
            fail("overlap 不能为负");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
    }

    @Test
    public void nonHeadingHashIsNotTreatedAsHeading() {
        List<TextChunk> chunks = new MarkdownChunker(1000, 0).chunk("#hashtag 不是标题\n正文\n");
        assertEquals(1, chunks.size());
        assertEquals("", chunks.get(0).headingPath());
    }
}
