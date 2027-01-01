package com.zifang.util.text.chunk;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MarkdownChunkerAuditTest {

    @Test
    public void overlapNeverPushesChunkPastMaxChars() {
        StringBuilder md = new StringBuilder("# 标题\n\n");
        // 行本身接近 maxChars，overlap 追回后若无长度校验会超限
        for (int i = 0; i < 20; i++) {
            md.append("012345678\n");
        }
        List<TextChunk> chunks = new MarkdownChunker(10, 5).chunk(md.toString());
        assertFalse(chunks.isEmpty());
        for (TextChunk chunk : chunks) {
            assertTrue(chunk.text().length() <= 10,
                    "块长 " + chunk.text().length() + " 超过上限 10: " + chunk.text());
        }
    }

    @Test
    public void longLineWithOverlapNeverExceedsMaxChars() {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            line.append(i % 10);
        }
        List<TextChunk> chunks = new MarkdownChunker(10, 5).chunk(line.toString());
        assertFalse(chunks.isEmpty());
        for (TextChunk chunk : chunks) {
            assertTrue(chunk.text().length() <= 10,
                    "块长 " + chunk.text().length() + " 超过上限 10");
        }
    }
}
