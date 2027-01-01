package com.zifang.util.doc;

import com.zifang.util.doc.export.HtmlExporter;
import com.zifang.util.doc.export.MarkdownExporter;
import com.zifang.util.doc.xml.XmlSupport;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审计回归：span 链接只包自身、XmlSupport 属性命名空间/空值语义与 XXE 防护、
 * DocFormatDetector 损坏 zip 的兜底识别。
 */
class DocAuditFixTest {

    private static DocDocument linkDoc() {
        DocDocument doc = new DocDocument();
        doc.add(new DocBlock.Paragraph(List.of(
                DocSpan.plain("前文").withBold(),
                DocSpan.plain("链接").withLink("https://example.com/a?b=1&c=2"),
                DocSpan.plain("后文"))));
        doc.add(new DocBlock.Paragraph(List.of(
                new DocSpan("code", false, false, true, false, "https://example.com/code"))));
        return doc;
    }

    @Test
    void htmlLinkWrapsOnlyItsOwnSpan() {
        String html = new HtmlExporter().export(linkDoc());
        assertTrue(html.contains("<strong>前文</strong>"
                + "<a href=\"https://example.com/a?b=1&amp;c=2\">链接</a>后文"), html);
        assertTrue(html.contains("<a href=\"https://example.com/code\"><code>code</code></a>"), html);
        // 不允许出现把前面已渲染内容整段包进 <a> 的错乱嵌套
        assertTrue(!html.contains("<a href=\"https://example.com/a?b=1&amp;c=2\"><strong>"), html);
    }

    @Test
    void markdownLinkKeepsMonoAndWrapsOnlyItsOwnSpan() {
        String md = new MarkdownExporter().export(linkDoc());
        assertTrue(md.contains("**前文**[链接](https://example.com/a?b=1&c=2)后文"), md);
        assertTrue(md.contains("[`code`](https://example.com/code)"), md);
    }

    @Test
    void xmlAttrKeepsExplicitEmptyValueAndSeparatesNamespaces() throws Exception {
        String xml = "<root xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
                + " id=\"\" r:id=\"rId9\" name=\"v\"/>";
        Document doc = XmlSupport.parse(xml.getBytes(StandardCharsets.UTF_8));
        Element root = doc.getDocumentElement();
        assertEquals("", XmlSupport.attr(root, "id"), "显式空值不得回退成 r:id");
        assertEquals("rId9", XmlSupport.attr(root, "r:id"));
        assertEquals("v", XmlSupport.attr(root, "name"));
        assertEquals("rId9", XmlSupport.attrNs(root,
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id"));
    }

    @Test
    void xmlAttrOnlyNamespacedFallbackStillWorksForOdfStyle() throws Exception {
        String xml = "<table:table xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
                + " table:name=\"Sheet1\"/>";
        Document doc = XmlSupport.parse(xml.getBytes(StandardCharsets.UTF_8));
        assertEquals("Sheet1", XmlSupport.attr(doc.getDocumentElement(), "name"));
    }

    @Test
    void xmlParseRejectsDoctypeAndExternalEntities() {
        byte[] evil = ("<?xml version=\"1.0\"?>"
                + "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
                + "<root>&xxe;</root>").getBytes(StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> XmlSupport.parse(evil));
    }

    @Test
    void corruptZipStillSniffedByRawSignature() {
        byte[] prefix = {'P', 'K', 3, 4};
        byte[] body = "garbage word/document.xml".getBytes(StandardCharsets.US_ASCII);
        byte[] data = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, data, 0, prefix.length);
        System.arraycopy(body, 0, data, prefix.length, body.length);
        assertEquals(DocFormat.DOCX, DocFormatDetector.detectZipContainer(data));

        // 既不是有效 zip 也没有任何可识别入口：安全返回 null 而不抛异常
        assertNull(DocFormatDetector.detectZipContainer(new byte[]{'P', 'K', 3, 4, 1, 2, 3}));
        assertNotNull(DocFormatDetector.detectZipContainer(data));
    }
}
