package com.zifang.util.doc.docx;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import com.zifang.util.doc.DocSpan;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：本地化标题样式、嵌套页眉页脚、脚注/批注上下文（rels/编号/链接）、vMerge 拆格去重、zip 解压上限。 */
class DocxAuditFixTest {

    private final DocxDocReader reader = new DocxDocReader();

    private static String xml(String content) {
        return "<?xml version=\"1.0\"?>\n" + content;
    }

    private static byte[] zip(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static String text(List<DocSpan> spans) {
        StringBuilder sb = new StringBuilder();
        for (DocSpan span : spans) {
            sb.append(span.text());
        }
        return sb.toString();
    }

    @Test
    void localizedHeadingStylesAreRecognized() throws Exception {
        Map<String, String> entries = new HashMap<>();
        entries.put("[Content_Types].xml",
                xml("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>"));
        entries.put("word/document.xml", xml("""
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>德文标题</w:t></w:r></w:p>
                    <w:p><w:pPr><w:pStyle w:val="Titulo1"/></w:pPr><w:r><w:t>西文标题</w:t></w:r></w:p>
                  </w:body>
                </w:document>"""));
        entries.put("word/styles.xml", xml("""
                <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="Überschrift 1"/></w:style>
                  <w:style w:type="paragraph" w:styleId="Titulo1"><w:name w:val="Título 1"/></w:style>
                </w:styles>"""));

        List<DocBlock> blocks = reader.read(zip(entries)).getBlocks();
        assertEquals(2, blocks.size());
        assertTrue(blocks.get(0) instanceof DocBlock.Heading);
        assertEquals(1, ((DocBlock.Heading) blocks.get(0)).level());
        assertEquals("德文标题", text(((DocBlock.Heading) blocks.get(0)).spans()));
        assertTrue(blocks.get(1) instanceof DocBlock.Heading);
        assertEquals(1, ((DocBlock.Heading) blocks.get(1)).level());
        assertEquals("西文标题", text(((DocBlock.Heading) blocks.get(1)).spans()));
    }

    @Test
    void nestedHeaderFooterParagraphsAreCollected() throws Exception {
        Map<String, String> entries = new HashMap<>();
        entries.put("[Content_Types].xml",
                xml("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>"));
        entries.put("word/document.xml", xml("""
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <w:body>
                    <w:p><w:r><w:t>正文</w:t></w:r></w:p>
                    <w:sectPr>
                      <w:headerReference w:type="default" r:id="rIdH"/>
                      <w:footerReference w:type="default" r:id="rIdF"/>
                    </w:sectPr>
                  </w:body>
                </w:document>"""));
        entries.put("word/_rels/document.xml.rels", xml("""
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdH" Target="header1.xml"/>
                  <Relationship Id="rIdF" Target="footer1.xml"/>
                </Relationships>"""));
        entries.put("word/header1.xml", xml("""
                <w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:sdt><w:sdtContent><w:p><w:r><w:t>控件页眉</w:t></w:r></w:p></w:sdtContent></w:sdt>
                  <w:tbl><w:tr><w:tc><w:p><w:r><w:t>表格页眉</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                </w:hdr>"""));
        entries.put("word/footer1.xml", xml("""
                <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:sdt><w:sdtContent><w:tbl><w:tr><w:tc>
                    <w:p><w:r><w:t>表格页脚</w:t></w:r></w:p>
                  </w:tc></w:tr></w:tbl></w:sdtContent></w:sdt>
                </w:ftr>"""));

        String quotes = reader.read(zip(entries)).getBlocks().stream()
                .filter(b -> b instanceof DocBlock.Quote)
                .map(b -> text(((DocBlock.Quote) b).spans()))
                .reduce("", (a, b) -> a + "\n" + b);
        assertTrue(quotes.contains("[页眉] 控件页眉"), quotes);
        assertTrue(quotes.contains("表格页眉"), quotes);
        assertTrue(quotes.contains("[页脚] 表格页脚"), quotes);
    }

    @Test
    void footnoteAndCommentPreserveOwnRelsNumberingAndLinks() throws Exception {
        Map<String, String> entries = new HashMap<>();
        entries.put("[Content_Types].xml",
                xml("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>"));
        entries.put("word/document.xml", xml("""
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <w:body>
                    <w:p>
                      <w:r><w:t>正文</w:t></w:r>
                      <w:r><w:footnoteReference w:id="1"/></w:r>
                      <w:r><w:commentReference w:id="2"/></w:r>
                    </w:p>
                    <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr>
                      <w:r><w:t>正文项</w:t></w:r></w:p>
                  </w:body>
                </w:document>"""));
        entries.put("word/_rels/document.xml.rels", xml("""
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                </Relationships>"""));
        entries.put("word/footnotes.xml", xml("""
                <w:footnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                             xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <w:footnote w:type="separator" w:id="-1"><w:p><w:r><w:separator/></w:r></w:p></w:footnote>
                  <w:footnote w:id="1">
                    <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr>
                      <w:hyperlink r:id="rId1"><w:r><w:t>脚注链接</w:t></w:r></w:hyperlink>
                    </w:p>
                  </w:footnote>
                </w:footnotes>"""));
        entries.put("word/_rels/footnotes.xml.rels", xml("""
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Target="http://example.com/fn" TargetMode="External"/>
                </Relationships>"""));
        entries.put("word/comments.xml", xml("""
                <w:comments xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <w:comment w:id="2" w:author="张三">
                    <w:p><w:hyperlink r:id="rId2"><w:r><w:t>批注链接</w:t></w:r></w:hyperlink>
                      <w:r><w:t> 说明</w:t></w:r></w:p>
                  </w:comment>
                </w:comments>"""));
        entries.put("word/_rels/comments.xml.rels", xml("""
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId2" Target="http://example.com/cm" TargetMode="External"/>
                </Relationships>"""));
        entries.put("word/numbering.xml", xml("""
                <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:abstractNum w:abstractNumId="0">
                    <w:lvl w:ilvl="0"><w:numFmt w:val="decimal"/><w:lvlText w:val="%1."/><w:start w:val="1"/></w:lvl>
                  </w:abstractNum>
                  <w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num>
                </w:numbering>"""));

        DocDocument doc = reader.read(zip(entries));
        List<DocBlock> blocks = doc.getBlocks();

        // 正文列表编号从 1 开始，未被脚注解析消耗
        DocBlock.ListItem bodyItem = blocks.stream()
                .filter(b -> b instanceof DocBlock.ListItem)
                .map(b -> (DocBlock.ListItem) b)
                .findFirst().orElseThrow();
        assertEquals("1. 正文项", text(bodyItem.spans()));

        DocBlock.Quote footnoteQuote = blocks.stream()
                .filter(b -> b instanceof DocBlock.Quote)
                .filter(b -> text(((DocBlock.Quote) b).spans()).contains("脚注链接"))
                .map(b -> (DocBlock.Quote) b)
                .findFirst().orElseThrow();
        String fnText = text(footnoteQuote.spans());
        assertTrue(fnText.startsWith("1. "), "脚注内编号应保留且独立计数: " + fnText);
        DocSpan fnLink = footnoteQuote.spans().stream()
                .filter(s -> s.text().equals("脚注链接"))
                .findFirst().orElseThrow();
        assertEquals("http://example.com/fn", fnLink.link());

        DocBlock.Quote commentQuote = blocks.stream()
                .filter(b -> b instanceof DocBlock.Quote)
                .filter(b -> text(((DocBlock.Quote) b).spans()).contains("[批注 张三]"))
                .map(b -> (DocBlock.Quote) b)
                .findFirst().orElseThrow();
        String cmText = text(commentQuote.spans());
        assertTrue(cmText.contains("[批注 张三]"), cmText);
        assertTrue(cmText.contains("说明"), cmText);
        DocSpan cmLink = commentQuote.spans().stream()
                .filter(s -> s.text().equals("批注链接"))
                .findFirst().orElseThrow();
        assertEquals("http://example.com/cm", cmLink.link());
    }

    @Test
    void splitVMergeContinuationIncrementsRowspanOncePerRow() throws Exception {
        Map<String, String> entries = new HashMap<>();
        entries.put("[Content_Types].xml",
                xml("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>"));
        entries.put("word/document.xml", xml("""
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:tbl>
                      <w:tr>
                        <w:tc><w:tcPr><w:gridSpan w:val="2"/><w:vMerge w:val="restart"/></w:tcPr>
                          <w:p><w:r><w:t>合并</w:t></w:r></w:p></w:tc>
                        <w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc>
                      </w:tr>
                      <w:tr>
                        <w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p/></w:tc>
                        <w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p/></w:tc>
                        <w:tc><w:p><w:r><w:t>B2</w:t></w:r></w:p></w:tc>
                      </w:tr>
                    </w:tbl>
                  </w:body>
                </w:document>"""));

        DocBlock.Table table = (DocBlock.Table) reader.read(zip(entries)).getBlocks().get(0);
        assertEquals(2, table.rows().size());
        assertEquals(2, table.rows().get(0).cells().get(0).rowspan(), "拆成多个续格也只应 +1 rowspan");
        assertEquals(1, table.rows().get(1).cells().size());
        assertEquals("B2", text(((DocBlock.Paragraph) table.rows().get(1).cells().get(0).blocks().get(0)).spans()));
    }

    @Test
    void oversizedZipEntryIsRejectedByZipSupportLimit() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] zeros = new byte[8192];
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            // > 64 MiB（ZipSupport 单条目上限）
            for (int i = 0; i <= (64 * 1024 * 1024) / zeros.length; i++) {
                zip.write(zeros);
            }
            zip.closeEntry();
        }
        IOException ex = assertThrows(IOException.class, () -> reader.read(out.toByteArray()));
        assertTrue(ex.getMessage().contains("上限"), ex.getMessage());
        assertNotNull(ex.getMessage());
    }
}
