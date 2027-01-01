package com.zifang.util.doc.html;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：容器内/外 flush 标题级别必须被消费，后续普通段落不能误判为标题。 */
class HtmlDocReaderAuditTest {

    private final HtmlDocReader reader = new HtmlDocReader();

    private static String text(DocBlock block) {
        if (block instanceof DocBlock.Paragraph p) {
            return p.spans().stream().map(s -> s.text()).reduce("", String::concat);
        }
        if (block instanceof DocBlock.Heading h) {
            return h.spans().stream().map(s -> s.text()).reduce("", String::concat);
        }
        return "";
    }

    @Test
    void headingLevelDoesNotLeakIntoCellsOrFollowingParagraphs() throws Exception {
        String html = "<html><body>"
                + "<h1>一级标题</h1><p>普通段落</p>"
                + "<table><tr><td><h2>格内标题</h2></td></tr></table>"
                + "<p>表后正文</p>"
                + "</body></html>";
        DocDocument doc = reader.read(html.getBytes(StandardCharsets.UTF_8));
        DocBlock second = doc.getBlocks().get(1);
        assertTrue(second instanceof DocBlock.Paragraph, "标题后的普通段落不应是 Heading: " + second);
        assertEquals("普通段落", text(second));

        DocBlock afterTable = doc.getBlocks().stream()
                .filter(b -> !(b instanceof DocBlock.Table))
                .filter(b -> text(b).contains("表后正文"))
                .findFirst().orElseThrow();
        assertTrue(afterTable instanceof DocBlock.Paragraph,
                "单元格内标题后的普通段落不应是 Heading: " + afterTable);
        assertFalse(doc.getBlocks().stream()
                .filter(b -> b instanceof DocBlock.Heading)
                .map(b -> text(b))
                .anyMatch(t -> t.contains("表后正文")));
    }
}
