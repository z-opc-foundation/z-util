package com.zifang.util.doc;

import com.zifang.util.doc.export.HtmlExporter;
import com.zifang.util.doc.export.MarkdownExporter;
import com.zifang.util.doc.xml.XmlSupport;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：导出器链接只包裹本 span、XmlSupport 空属性/命名空间与 XXE、损坏 zip 兜底嗅探。 */
class DocDefineAuditFixTest {

    @Test
    void exporterLinkWrapsOnlyOwnSpanIncludingMonoLink() {
        DocDocument doc = new DocDocument();
        doc.add(new DocBlock.Paragraph(List.of(
                DocSpan.plain("前"),
                DocSpan.plain("链").withBold().withLink("https://e/1"),
                DocSpan.plain("中"),
                DocSpan.plain("码").withMono().withLink("https://e/2"),
                DocSpan.plain("后"))));

        String html = new HtmlExporter().export(doc);
        assertTrue(html.contains(
                "前<a href=\"https://e/1\"><strong>链</strong></a>中<a href=\"https://e/2\"><code>码</code></a>后"),
                html);
        assertFalse(html.contains("<a href=\"https://e/1\">前"), html);

        String md = new MarkdownExporter().export(doc);
        assertTrue(md.contains("前[**链**](https://e/1)中[`码`](https://e/2)后"), md);
    }

    @Test
    void xmlSupportEmptyAttributeDoesNotFallBackAndNamespacedFallbackWorks() throws Exception {
        String xml = """
                <root xmlns:a="urn:a" xmlns:xlink="urn:xlink" a:id="A" id="">
                  <item xlink:href="u"/>
                  <other a:id="only"/>
                  <both a:id="prefixed" id="plain"/>
                </root>""";
        Document doc = XmlSupport.parse(xml.getBytes(StandardCharsets.UTF_8));
        Element root = doc.getDocumentElement();
        assertEquals("", XmlSupport.attr(root, "id"));
        assertEquals("plain", XmlSupport.attr(XmlSupport.child(root, "both"), "id"));
        assertEquals("only", XmlSupport.attr(XmlSupport.child(root, "other"), "id"));
        assertEquals("u", XmlSupport.attr(XmlSupport.child(root, "item"), "href"));
    }

    @Test
    void xmlSupportRejectsDoctypeAndExternalEntities() {
        byte[] xxe = ("<?xml version=\"1.0\"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
                + "<root>&xxe;</root>").getBytes(StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> XmlSupport.parse(xxe));

        byte[] externalDtd = ("<?xml version=\"1.0\"?><!DOCTYPE root SYSTEM \"http://127.0.0.1:1/x.dtd\">"
                + "<root/>").getBytes(StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> XmlSupport.parse(externalDtd));
    }

    @Test
    void corruptedZipStillDetectedByRawMarkerFallback() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{'P', 'K', 3, 4, 1, 2, 3, 4, 5, 6, 7, 8});
        out.write("word/document.xml".getBytes(StandardCharsets.ISO_8859_1));
        byte[] corrupt = out.toByteArray();
        assertTrue(DocFormatDetector.isZip(corrupt));
        assertEquals(DocFormat.DOCX, DocFormatDetector.detectZipContainer(corrupt));
    }
}
