package com.zifang.util.doc.docx;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import com.zifang.util.doc.DocFormat;
import com.zifang.util.doc.DocFormatDetector;
import com.zifang.util.doc.DocSpan;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocxWriterTest {

    private final DocxWriter writer = new DocxWriter();
    private final DocxDocReader reader = new DocxDocReader();

    private DocDocument sample() {
        DocDocument doc = new DocDocument();
        doc.getMeta().setTitle("测试文档");
        doc.getMeta().setAuthor("李四");
        doc.getMeta().setCreator("z-util");
        doc.getMeta().setSubject("主题");
        doc.getMeta().setKeywords("docx,测试");
        doc.getMeta().setCreationDate(OffsetDateTime.of(2026, 2, 3, 4, 5, 6, 0, ZoneOffset.UTC));
        doc.getMeta().setModDate(OffsetDateTime.of(2026, 2, 4, 4, 5, 6, 0, ZoneOffset.UTC));

        doc.add(new DocBlock.Heading(2, "章节标题"));
        doc.add(new DocBlock.Paragraph(List.of(
                DocSpan.plain("普通 "),
                DocSpan.plain("粗体").withBold(),
                DocSpan.plain("斜体").withItalic(),
                DocSpan.plain("删除").withStrike(),
                DocSpan.plain("代码").withMono(),
                DocSpan.plain("链接").withLink("https://example.com/doc"))));
        doc.add(new DocBlock.Paragraph(List.of(DocSpan.plain("第一行\n第二行"))));
        doc.add(new DocBlock.ListItem(true, 0, List.of(DocSpan.plain("有序项"))));
        doc.add(new DocBlock.ListItem(false, 1, List.of(DocSpan.plain("无序项"))));
        doc.add(new DocBlock.Quote(List.of(DocSpan.plain("引用内容"))));
        doc.add(new DocBlock.CodeBlock("java", "int a = 1;\nprintln(a);"));

        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};
        doc.add(new DocBlock.Image("pic.png", "image/png", png, 120, 80));

        DocBlock.Table.Cell level2 = new DocBlock.Table.Cell(
                List.of(new DocBlock.Paragraph("合并两列")), 2, 1);
        DocBlock.Table.Cell spanRow = new DocBlock.Table.Cell(
                List.of(new DocBlock.Paragraph("跨两行")), 1, 2);
        doc.add(new DocBlock.Table(List.of(
                new DocBlock.Table.Row(List.of(
                        DocBlock.Table.Cell.of("列A"),
                        DocBlock.Table.Cell.of("列B"),
                        DocBlock.Table.Cell.of("列C")), true),
                new DocBlock.Table.Row(List.of(
                        level2,
                        DocBlock.Table.Cell.of("二行三列")), false),
                new DocBlock.Table.Row(List.of(
                        spanRow,
                        DocBlock.Table.Cell.of("三行二列"),
                        DocBlock.Table.Cell.of("三行三列")), false),
                new DocBlock.Table.Row(List.of(
                        DocBlock.Table.Cell.of("四行二列"),
                        DocBlock.Table.Cell.of("四行三列")), false))));
        return doc;
    }

    @Test
    void writesDetectableDocxWithMetadataAndBlocks() throws Exception {
        byte[] data = writer.write(sample());
        assertTrue(DocFormatDetector.isZip(data));
        assertEquals(DocFormat.DOCX, DocFormatDetector.detectZipContainer(data));
        assertTrue(reader.supports(data));

        DocDocument doc = reader.read(data);
        assertEquals("测试文档", doc.getMeta().getTitle());
        assertEquals("李四", doc.getMeta().getAuthor());
        assertEquals("z-util", doc.getMeta().getCreator());
        assertEquals("主题", doc.getMeta().getSubject());
        assertEquals("docx,测试", doc.getMeta().getKeywords());
        assertNotNull(doc.getMeta().getCreationDate());
        assertNotNull(doc.getMeta().getModDate());

        List<DocBlock> blocks = doc.getBlocks();
        DocBlock.Heading heading = (DocBlock.Heading) blocks.get(0);
        assertEquals(2, heading.level());
        assertEquals("章节标题", heading.spans().get(0).text());

        DocBlock.Paragraph styled = (DocBlock.Paragraph) blocks.get(1);
        assertTrue(styled.spans().stream().anyMatch(DocSpan::bold));
        assertTrue(styled.spans().stream().anyMatch(DocSpan::italic));
        assertTrue(styled.spans().stream().anyMatch(DocSpan::strike));
        assertTrue(styled.spans().stream().anyMatch(DocSpan::mono));
        DocSpan linkSpan = styled.spans().stream().filter(s -> s.link() != null).findFirst().orElseThrow();
        assertEquals("链接", linkSpan.text());
        assertEquals("https://example.com/doc", linkSpan.link());

        DocBlock.Paragraph multiline = (DocBlock.Paragraph) blocks.get(2);
        String joined = String.join("", multiline.spans().stream().map(DocSpan::text).toList());
        assertTrue(joined.contains("第一行") && joined.contains("第二行"), joined);

        DocBlock.ListItem ordered = (DocBlock.ListItem) blocks.get(3);
        assertTrue(ordered.ordered());
        assertEquals(0, ordered.level());
        assertTrue(ordered.spans().get(ordered.spans().size() - 1).text().contains("有序项"));

        DocBlock.ListItem bullet = (DocBlock.ListItem) blocks.get(4);
        assertFalse(bullet.ordered());
        assertEquals(1, bullet.level());

        DocBlock.Paragraph quote = (DocBlock.Paragraph) blocks.get(5);
        assertTrue(quote.spans().stream().anyMatch(s -> s.text().contains("引用内容")));

        DocBlock.Paragraph code = (DocBlock.Paragraph) blocks.get(6);
        String codeText = String.join("", code.spans().stream().map(DocSpan::text).toList());
        assertTrue(codeText.contains("int a = 1;"), codeText);
        assertTrue(codeText.contains("println(a);"), codeText);
        assertTrue(code.spans().stream().allMatch(DocSpan::mono));

        DocBlock.Image image = (DocBlock.Image) blocks.get(7);
        assertEquals("image1.png", image.name());
        assertEquals("image/png", image.mimeType());
        assertArrayEquals(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3},
                image.data());
        assertEquals(120, image.width());
        assertEquals(80, image.height());

        DocBlock.Table table = (DocBlock.Table) blocks.get(8);
        assertEquals(4, table.rows().size());
        assertTrue(table.rows().get(0).header());
        assertFalse(table.rows().get(1).header());
        assertEquals(3, table.rows().get(0).cells().size());
        assertEquals("列C", text(table.rows().get(0).cells().get(2)));
        assertEquals(2, table.rows().get(1).cells().size());
        assertEquals(2, table.rows().get(1).cells().get(0).colspan());
        assertEquals("合并两列", text(table.rows().get(1).cells().get(0)));
        assertEquals("二行三列", text(table.rows().get(1).cells().get(1)));
        assertEquals(3, table.rows().get(2).cells().size());
        assertEquals(2, table.rows().get(2).cells().get(0).rowspan());
        assertEquals("跨两行", text(table.rows().get(2).cells().get(0)));
        assertEquals("三行二列", text(table.rows().get(2).cells().get(1)));
        assertEquals("三行三列", text(table.rows().get(2).cells().get(2)));
        assertEquals(2, table.rows().get(3).cells().size());
        assertEquals("四行二列", text(table.rows().get(3).cells().get(0)));
        assertEquals("四行三列", text(table.rows().get(3).cells().get(1)));
    }

    private static String text(DocBlock.Table.Cell cell) {
        StringBuilder sb = new StringBuilder();
        for (DocBlock block : cell.blocks()) {
            if (block instanceof DocBlock.Paragraph p) {
                for (DocSpan span : p.spans()) {
                    sb.append(span.text());
                }
            }
        }
        return sb.toString();
    }

    @Test
    void writesToStreamAndPath() throws Exception {
        DocDocument doc = sample();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.write(doc, out);
        assertTrue(out.size() > 100);
        Path path = Files.createTempFile("z-util-docx-writer", ".docx");
        try {
            writer.write(doc, path);
            assertEquals(DocFormat.DOCX,
                    DocFormatDetector.detectZipContainer(Files.readAllBytes(path)));
        } finally {
            Files.deleteIfExists(path);
        }
    }

    @Test
    void rejectsNullDocument() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> writer.write((DocDocument) null));
    }
}
