package com.zifang.util.text.chunk;

import java.util.ArrayList;
import java.util.List;

/**
 * 标题感知的 Markdown 切块（收编 z-kb {@code Chunker}/{@code MarkdownChunker} + z-mill {@code MillChunker}）。
 * <p>
 * 规则：
 * <ul>
 *   <li>按 {@code #} 层级维护标题栈，每块带上 {@code headingPath}（如 {@code "指南 > 安装 > 依赖"}），
 *       检索命中后能直接知道这块属于哪一节；</li>
 *   <li>正文累积到 {@code maxChars} 就切；单行超长时硬切，不产生超长块；</li>
 *   <li>{@code overlapChars > 0} 时把上一块的尾部带进下一块，避免切点处的语义断裂；</li>
 *   <li>标题行本身留在块首（命中时能看见小节名）。</li>
 * </ul>
 * <p>
 * 三份被收编实现的差异（token 预算 vs 字符预算、是否 overlap）在这里变成构造参数，
 * 由调用方显式选；默认按字符预算、无 overlap。
 * <p>
 * 线程安全：不可变配置 + 局部状态，线程安全。
 */
public class MarkdownChunker {

    public static final int DEFAULT_MAX_CHARS = 1000;

    private final int maxChars;
    private final int overlapChars;

    public MarkdownChunker() {
        this(DEFAULT_MAX_CHARS, 0);
    }

    /**
     * @param maxChars     单块字符上限（> 0）
     * @param overlapChars 相邻块重叠字符数（0 表示不重叠，且必须 < maxChars）
     */
    public MarkdownChunker(int maxChars, int overlapChars) {
        if (maxChars <= 0) throw new IllegalArgumentException("maxChars must be > 0");
        if (overlapChars < 0) throw new IllegalArgumentException("overlapChars must be >= 0");
        if (overlapChars >= maxChars) throw new IllegalArgumentException("overlapChars must be < maxChars");
        this.maxChars = maxChars;
        this.overlapChars = overlapChars;
    }

    public List<TextChunk> chunk(String markdown) {
        List<TextChunk> chunks = new ArrayList<>();
        if (markdown == null || markdown.isEmpty()) {
            return chunks;
        }
        String[] headingStack = new String[7];
        String currentPath = "";
        StringBuilder buffer = new StringBuilder();
        int ordinal = 0;

        for (String rawLine : markdown.split("\n", -1)) {
            String line = rawLine.endsWith("\r") ? rawLine.substring(0, rawLine.length() - 1) : rawLine;
            int level = headingLevel(line);
            if (level > 0) {
                ordinal = flush(chunks, currentPath, buffer, ordinal);
                headingStack[level] = line.substring(level).trim();
                for (int i = level + 1; i < headingStack.length; i++) {
                    headingStack[i] = null;
                }
                currentPath = joinPath(headingStack);
                dropOverlapIfOverflow(buffer, line.length());
                appendLine(buffer, line);
                continue;
            }
            if (line.length() > maxChars) {
                ordinal = flush(chunks, currentPath, buffer, ordinal);
                int start = 0;
                while (start < line.length()) {
                    int remaining = maxChars - buffer.length() - (buffer.length() > 0 ? 1 : 0);
                    if (remaining <= 0) {
                        // overlap 占满容量时丢弃 overlap，保证硬切必有进展且不超上限
                        buffer.setLength(0);
                        remaining = maxChars;
                    }
                    int end = Math.min(start + remaining, line.length());
                    appendLine(buffer, line.substring(start, end));
                    ordinal = flush(chunks, currentPath, buffer, ordinal);
                    start = end;
                }
                continue;
            }
            if (buffer.length() > 0 && buffer.length() + line.length() + 1 > maxChars) {
                ordinal = flush(chunks, currentPath, buffer, ordinal);
                dropOverlapIfOverflow(buffer, line.length());
            }
            appendLine(buffer, line);
        }
        flush(chunks, currentPath, buffer, ordinal);
        return chunks;
    }

    private int flush(List<TextChunk> out, String headingPath, StringBuilder buffer, int ordinal) {
        String text = buffer.toString().trim();
        buffer.setLength(0);
        if (text.isEmpty()) {
            return ordinal;
        }
        out.add(new TextChunk(headingPath, text, ordinal++));
        if (overlapChars > 0) {
            String tail = text.length() <= overlapChars ? text : text.substring(text.length() - overlapChars);
            buffer.append(tail);
        }
        return ordinal;
    }

    /** flush 追回的 overlap 若与下一行合起来超上限，则丢弃 overlap（行本身 ≤ maxChars）。 */
    private void dropOverlapIfOverflow(StringBuilder buffer, int lineLength) {
        if (buffer.length() > 0 && buffer.length() + lineLength + 1 > maxChars) {
            buffer.setLength(0);
        }
    }

    private static void appendLine(StringBuilder buffer, String line) {
        if (buffer.length() > 0) {
            buffer.append('\n');
        }
        buffer.append(line);
    }

    /** 1..6 的标题层级；非标题行返回 0。 */
    private static int headingLevel(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == '#') {
            i++;
        }
        if (i == 0 || i > 6) {
            return 0;
        }
        if (i < line.length() && line.charAt(i) != ' ') {
            return 0;
        }
        return i;
    }

    private static String joinPath(String[] headingStack) {
        StringBuilder path = new StringBuilder();
        for (String heading : headingStack) {
            if (heading == null || heading.isEmpty()) {
                continue;
            }
            if (path.length() > 0) {
                path.append(" > ");
            }
            path.append(heading);
        }
        return path.toString();
    }
}
