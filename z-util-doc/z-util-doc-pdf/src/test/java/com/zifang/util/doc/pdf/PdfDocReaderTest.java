package com.zifang.util.doc.pdf;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;


class PdfDocReaderTest {

    private final PdfDocReader reader = new PdfDocReader();

    @Test
    void supports() {
        assertTrue(reader.supports(TestPdfs.simple("t")));
        assertFalse(reader.supports("plain text".getBytes()));
    }

    @Test
    void extractsTextAndHeading() throws IOException {
        DocDocument doc = reader.read(TestPdfs.simple("Quarterly Report", "Hello World", "Second line here"));
        assertEquals("Test Doc", doc.getMeta().getTitle());
        assertEquals("zifang", doc.getMeta().getAuthor());
        assertEquals(1, doc.getMeta().getPageCount());

        boolean hasHeading = doc.getBlocks().stream()
                .anyMatch(b -> b instanceof DocBlock.Heading h
                        && String.join("", text(h.spans())).contains("Quarterly Report"));
        assertTrue(hasHeading, "big first line should become heading, got: " + doc.getBlocks());

        String all = plainText(doc);
        assertTrue(all.contains("Hello World"));
        assertTrue(all.contains("Second line here"));
    }

    @Test
    void handlesFlateCompressedContent() throws IOException {
        DocDocument doc = reader.read(TestPdfs.flated("Compressed", "body text"));
        assertTrue(plainText(doc).contains("body text"));
        assertTrue(doc.getBlocks().stream().anyMatch(b -> b instanceof DocBlock.Heading));
    }

    @Test
    void markdownExport() throws IOException {
        String md = reader.read(TestPdfs.simple("Title X", "para one")).toMarkdown();
        assertTrue(md.contains("# Title X"));
        assertTrue(md.contains("para one"));
    }

    @Test
    void plainPdfWithoutInfo() throws IOException {
        DocDocument doc = reader.read(TestPdfs.withoutInfo());
        assertTrue(plainText(doc).contains("plain"));
    }

    @Test
    void encryptedPdfRejected() {
        // 带 /Encrypt 的 trailer → 明确拒绝并说明能力边界
        byte[] fake = "%PDF-1.4\n%%EOF".getBytes();
        com.zifang.util.doc.DocParseException notPdf = assertThrows(
                com.zifang.util.doc.DocParseException.class, () -> reader.read(fake));
        assertTrue(notPdf.getMessage().contains("startxref"), notPdf.getMessage());

        com.zifang.util.doc.DocParseException encrypted = assertThrows(
                com.zifang.util.doc.DocParseException.class, () -> reader.read(TestPdfs.encrypted()));
        assertTrue(encrypted.getMessage().contains("encrypted PDF"), encrypted.getMessage());
        assertTrue(encrypted.getMessage().contains("/Encrypt"), encrypted.getMessage());
        assertTrue(encrypted.getMessage().contains("未加密"), encrypted.getMessage());
    }

    @Test
    void pdfDateParsing() {
        assertEquals(2026, PdfDocReader.parsePdfDate("D:20261119120000Z").getYear());
        assertEquals(12, PdfDocReader.parsePdfDate("D:20261119120000Z").getHour());
        assertEquals(11, PdfDocReader.parsePdfDate("D:20261119").getMonthValue());
    }

    private static List<String> text(List<com.zifang.util.doc.DocSpan> spans) {
        return spans.stream().map(com.zifang.util.doc.DocSpan::text).toList();
    }

    private static String plainText(DocDocument doc) {
        return doc.toPlainText();
    }

    @Test
    void readsPageTreeWithIndirectKids() throws IOException {
        // 真实世界书件（495 页中文书）踩到的病灶：/Pages 的 /Kids 数组本身是间接对象
        try (java.io.InputStream in = getClass().getResourceAsStream("/corpus/indirect-kids.pdf")) {
            org.junit.jupiter.api.Assertions.assertNotNull(in, "corpus 缺失: indirect-kids.pdf");
            DocDocument doc = reader.read(in.readAllBytes());
            assertEquals(1, doc.getMeta().getPageCount());
            assertTrue(plainText(doc).contains("Hello indirect kids"), plainText(doc));
        }
    }
}
