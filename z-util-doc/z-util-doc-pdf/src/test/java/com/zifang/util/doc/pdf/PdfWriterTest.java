package com.zifang.util.doc.pdf;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import com.zifang.util.doc.DocFormatDetector;
import com.zifang.util.doc.DocSpan;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfWriterTest {

    private final PdfWriter writer = new PdfWriter();
    private final PdfDocReader reader = new PdfDocReader();

    private DocDocument sample() {
        DocDocument doc = new DocDocument();
        doc.getMeta().setTitle("年度报告");
        doc.getMeta().setAuthor("张三");
        doc.getMeta().setSubject("测试主题");
        doc.getMeta().setKeywords("pdf,测试");
        doc.getMeta().setCreator("z-util");
        doc.getMeta().setCreationDate(OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC));
        doc.add(new DocBlock.Heading(1, "第一部分 简介"));
        doc.add(new DocBlock.Paragraph(List.of(
                DocSpan.plain("普通段落 "),
                DocSpan.plain("加粗").withBold(),
                DocSpan.plain(" Hello World"))));
        doc.add(new DocBlock.ListItem(true, 0, List.of(DocSpan.plain("第一项"))));
        doc.add(new DocBlock.ListItem(false, 1, List.of(DocSpan.plain("子项"))));
        doc.add(new DocBlock.Quote(List.of(DocSpan.plain("引用内容"))));
        doc.add(new DocBlock.CodeBlock("java", "int a = 1;\nSystem.out.println(a);"));
        doc.add(new DocBlock.Table(List.of(
                new DocBlock.Table.Row(List.of(DocBlock.Table.Cell.of("列A"), DocBlock.Table.Cell.of("列B")), true),
                new DocBlock.Table.Row(List.of(DocBlock.Table.Cell.of("值1"), DocBlock.Table.Cell.of("值2")), false))));
        return doc;
    }

    @Test
    void writesReadablePdfWithChineseAndMetadata() throws Exception {
        byte[] pdf = writer.write(sample());
        assertTrue(DocFormatDetector.isPdf(pdf));
        DocDocument read = reader.read(pdf);
        assertEquals("年度报告", read.getMeta().getTitle());
        assertEquals("张三", read.getMeta().getAuthor());
        assertEquals("测试主题", read.getMeta().getSubject());
        assertEquals("pdf,测试", read.getMeta().getKeywords());
        assertNotNull(read.getMeta().getCreationDate());
        assertTrue(read.getMeta().getPageCount() >= 1);
        String text = read.toPlainText();
        assertTrue(text.contains("第一部分 简介"), text);
        assertTrue(text.contains("普通段落 加粗 Hello World"), text);
        assertTrue(text.contains("第一项"), text);
        assertTrue(text.contains("子项"), text);
        assertTrue(text.contains("引用内容"), text);
        assertTrue(text.contains("int a = 1;"), text);
        assertTrue(text.contains("System.out.println(a);"), text);
        assertTrue(text.contains("列A | 列B"), text);
        assertTrue(text.contains("值1 | 值2"), text);
    }

    @Test
    void longContentPaginates() throws Exception {
        DocDocument doc = new DocDocument();
        doc.getMeta().setTitle("长文");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            sb.append("这是一段很长的中文内容，用来触发分页。");
        }
        doc.add(new DocBlock.Paragraph(sb.toString()));
        byte[] pdf = writer.write(doc);
        DocDocument read = reader.read(pdf);
        assertTrue(read.getMeta().getPageCount() > 1,
                "应分多页，实际 " + read.getMeta().getPageCount());
        assertTrue(read.toPlainText().contains("触发分页"));
    }

    @Test
    void writesToStreamAndPath() throws Exception {
        DocDocument doc = sample();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.write(doc, out);
        assertTrue(out.size() > 100);
        java.nio.file.Path path = java.nio.file.Files.createTempFile("z-util-pdf-writer", ".pdf");
        try {
            writer.write(doc, path);
            assertTrue(java.nio.file.Files.size(path) > 100);
            assertTrue(DocFormatDetector.isPdf(java.nio.file.Files.readAllBytes(path)));
        } finally {
            java.nio.file.Files.deleteIfExists(path);
        }
    }
}
