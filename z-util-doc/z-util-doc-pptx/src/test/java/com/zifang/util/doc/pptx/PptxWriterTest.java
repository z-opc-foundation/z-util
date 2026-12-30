package com.zifang.util.doc.pptx;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import com.zifang.util.doc.DocFormat;
import com.zifang.util.doc.DocFormatDetector;
import com.zifang.util.doc.DocSpan;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PptxWriterTest {

    private final PptxWriter writer = new PptxWriter();
    private final PptxDocReader reader = new PptxDocReader();

    private DocDocument sample() {
        DocDocument doc = new DocDocument();
        doc.getMeta().setTitle("演示");
        doc.getMeta().setAuthor("王五");

        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7};
        List<DocBlock> slide1Blocks = new ArrayList<>();
        slide1Blocks.add(new DocBlock.Paragraph(List.of(
                DocSpan.plain("普通 "),
                DocSpan.plain("加粗").withBold(),
                DocSpan.plain("斜体").withItalic(),
                DocSpan.plain("删除").withStrike())));
        slide1Blocks.add(new DocBlock.ListItem(true, 0, List.of(DocSpan.plain("要点一"))));
        slide1Blocks.add(new DocBlock.Quote(List.of(DocSpan.plain("引用内容"))));
        slide1Blocks.add(new DocBlock.CodeBlock("java", "int x = 1;\nint y = 2;"));
        slide1Blocks.add(new DocBlock.Table(List.of(
                new DocBlock.Table.Row(List.of(DocBlock.Table.Cell.of("列A"), DocBlock.Table.Cell.of("列B")), true),
                new DocBlock.Table.Row(List.of(DocBlock.Table.Cell.of("值1"), DocBlock.Table.Cell.of("值2")), false))));
        slide1Blocks.add(new DocBlock.Image("pic.png", "image/png", png, 160, 90));
        DocBlock.Slides.Slide slide1 = new DocBlock.Slides.Slide(1, "标题一", slide1Blocks);
        DocBlock.Slides.Slide slide2 = new DocBlock.Slides.Slide(2, "第二页",
                List.of(new DocBlock.Paragraph("只有文字")));
        doc.add(new DocBlock.Slides(List.of(slide1, slide2)));
        return doc;
    }

    @Test
    void writesDetectablePptxReadableByReader() throws Exception {
        byte[] data = writer.write(sample());
        assertTrue(DocFormatDetector.isZip(data));
        assertEquals(DocFormat.PPTX, DocFormatDetector.detectZipContainer(data));
        assertTrue(reader.supports(data));

        DocDocument doc = reader.read(data);
        assertEquals(1, doc.getBlocks().size());
        DocBlock.Slides slidesBlock = (DocBlock.Slides) doc.getBlocks().get(0);
        assertEquals(2, slidesBlock.slides().size());

        DocBlock.Slides.Slide slide1 = slidesBlock.slides().get(0);
        assertEquals(1, slide1.index());
        assertEquals("标题一", slide1.title());

        List<DocSpan> allSpans = slide1.blocks().stream()
                .filter(b -> b instanceof DocBlock.Paragraph)
                .flatMap(b -> ((DocBlock.Paragraph) b).spans().stream())
                .collect(Collectors.toList());
        String slideText = allSpans.stream().map(DocSpan::text).collect(Collectors.joining(""));
        assertTrue(slideText.contains("普通 加粗斜体删除"), slideText);
        assertTrue(allSpans.stream().anyMatch(s -> s.text().equals("加粗") && s.bold()));
        assertTrue(allSpans.stream().anyMatch(s -> s.text().equals("斜体") && s.italic()));
        assertTrue(allSpans.stream().anyMatch(s -> s.text().equals("删除") && s.strike()));
        assertTrue(slideText.contains("要点一"), slideText);
        assertTrue(slideText.contains("引用内容"), slideText);
        assertTrue(slideText.contains("int x = 1;"), slideText);
        assertTrue(slideText.contains("int y = 2;"), slideText);

        DocBlock.Table table = slide1.blocks().stream()
                .filter(b -> b instanceof DocBlock.Table)
                .map(b -> (DocBlock.Table) b)
                .findFirst().orElseThrow();
        assertEquals(2, table.rows().size());
        assertTrue(table.rows().get(0).header());
        assertEquals("列A", cellText(table.rows().get(0).cells().get(0)));
        assertEquals("列B", cellText(table.rows().get(0).cells().get(1)));
        assertEquals("值1", cellText(table.rows().get(1).cells().get(0)));
        assertEquals("值2", cellText(table.rows().get(1).cells().get(1)));

        DocBlock.Image image = slide1.blocks().stream()
                .filter(b -> b instanceof DocBlock.Image)
                .map(b -> (DocBlock.Image) b)
                .findFirst().orElseThrow();
        assertEquals("image1.png", image.name());
        assertEquals("image/png", image.mimeType());
        assertArrayEquals(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7},
                image.data());
        assertEquals(160, image.width());
        assertEquals(90, image.height());

        DocBlock.Slides.Slide slide2 = slidesBlock.slides().get(1);
        assertEquals(2, slide2.index());
        assertEquals("第二页", slide2.title());
        assertNotNull(slide2.blocks().get(0));
        assertTrue(plainText(slide2.blocks()).contains("只有文字"));
    }

    private static String cellText(DocBlock.Table.Cell cell) {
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

    private static String plainText(List<DocBlock> blocks) {
        StringBuilder sb = new StringBuilder();
        for (DocBlock block : blocks) {
            if (block instanceof DocBlock.Paragraph p) {
                for (DocSpan span : p.spans()) {
                    sb.append(span.text());
                }
            }
        }
        return sb.toString();
    }

    @Test
    void writesEmptyDeckAndBrokenInputGracefully() throws Exception {
        DocDocument empty = new DocDocument();
        empty.add(new DocBlock.Slides(List.of()));
        byte[] data = writer.write(empty);
        assertEquals(DocFormat.PPTX, DocFormatDetector.detectZipContainer(data));
        DocBlock.Slides slides = (DocBlock.Slides) reader.read(data).getBlocks().get(0);
        assertTrue(slides.slides().isEmpty());

        DocDocument noSlides = new DocDocument();
        noSlides.add(new DocBlock.Paragraph("不是幻灯片"));
        assertEquals(DocFormat.PPTX, DocFormatDetector.detectZipContainer(writer.write(noSlides)));
    }

    @Test
    void writesToStreamAndPath() throws Exception {
        DocDocument doc = sample();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.write(doc, out);
        assertTrue(out.size() > 100);
        Path path = Files.createTempFile("z-util-pptx-writer", ".pptx");
        try {
            writer.write(doc, path);
            assertEquals(DocFormat.PPTX,
                    DocFormatDetector.detectZipContainer(Files.readAllBytes(path)));
        } finally {
            Files.deleteIfExists(path);
        }
        assertThrows(IllegalArgumentException.class, () -> writer.write((DocDocument) null));
    }
}
