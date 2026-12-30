package com.zifang.util.doc.pdf;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import com.zifang.util.doc.DocSpan;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * PDF 写入器：零第三方依赖生成带 Type0 字体的简单文本 PDF。
 * <p>
 * 支持段落、标题（按字号分档）、列表、引用、代码块、表格（按行文本化）、
 * 表格/幻灯片块展平；文本用 Identity-H + ToUnicode CMap 编码，支持中文/Unicode
 * 且可被 {@link PdfDocReader} 原样读回。
 */
public final class PdfWriter {

    private static final double PAGE_WIDTH = 595;
    private static final double PAGE_HEIGHT = 842;
    private static final double MARGIN_LEFT = 50;
    private static final double MARGIN_TOP = 792;
    private static final double MARGIN_BOTTOM = 50;
    private static final double BODY_FONT_SIZE = 12;

    private static final class Line {
        String text;
        double fontSize;
        double indent;

        Line(String text, double fontSize, double indent) {
            this.text = text == null ? "" : text;
            this.fontSize = fontSize;
            this.indent = indent;
        }
    }

    public byte[] write(DocDocument document) throws IOException {
        if (document == null) {
            throw new IllegalArgumentException("document 不能为 null");
        }
        List<Line> lines = new ArrayList<>();
        collect(document.getBlocks(), lines, 0);
        return buildPdf(lines, document);
    }

    public void write(DocDocument document, OutputStream out) throws IOException {
        out.write(write(document));
    }

    public void write(DocDocument document, Path path) throws IOException {
        Files.write(path, write(document));
    }

    private void collect(List<DocBlock> blocks, List<Line> lines, int indentLevel) {
        if (blocks == null) {
            return;
        }
        double indent = MARGIN_LEFT + indentLevel * 16.0;
        for (DocBlock block : blocks) {
            if (block == null) {
                continue;
            }
            if (block instanceof DocBlock.Paragraph p) {
                addWrapped(lines, joinSpans(p.spans()), BODY_FONT_SIZE, indent);
            } else if (block instanceof DocBlock.Heading h) {
                double size = headingSize(h.level());
                addWrapped(lines, joinSpans(h.spans()), size, MARGIN_LEFT);
            } else if (block instanceof DocBlock.ListItem li) {
                String marker = li.ordered() ? "1. " : "- ";
                addWrapped(lines, marker + joinSpans(li.spans()), BODY_FONT_SIZE,
                        MARGIN_LEFT + Math.max(0, li.level()) * 18.0);
            } else if (block instanceof DocBlock.Quote q) {
                addWrapped(lines, joinSpans(q.spans()), BODY_FONT_SIZE, indent + 16.0);
            } else if (block instanceof DocBlock.CodeBlock c) {
                String[] codeLines = c.text() == null ? new String[]{""} : c.text().split("\\R", -1);
                for (String cl : codeLines) {
                    addWrapped(lines, cl, 10, indent + 12.0);
                }
            } else if (block instanceof DocBlock.Table t) {
                addTable(lines, t);
            } else if (block instanceof DocBlock.Sheet sheet) {
                for (DocBlock.Sheet.SheetRow row : sheet.rows()) {
                    StringBuilder sb = new StringBuilder();
                    for (DocBlock.Sheet.SheetCell cell : row.cells()) {
                        if (sb.length() > 0) {
                            sb.append(" | ");
                        }
                        sb.append(cell.text());
                    }
                    if (sb.length() > 0) {
                        addWrapped(lines, sb.toString(), BODY_FONT_SIZE, indent);
                    }
                }
            } else if (block instanceof DocBlock.Slides slides) {
                for (DocBlock.Slides.Slide slide : slides.slides()) {
                    String title = slide.title() == null ? "" : slide.title();
                    addWrapped(lines, "Slide " + slide.index()
                            + (title.isEmpty() ? "" : ": " + title), 16, MARGIN_LEFT);
                    collect(slide.blocks(), lines, indentLevel + 1);
                }
            }
            // 图片不进入文本内容流（纯文本 PDF 写入器仅覆盖文本面）
        }
    }

    private void addTable(List<Line> lines, DocBlock.Table table) {
        for (DocBlock.Table.Row row : table.rows()) {
            StringBuilder sb = new StringBuilder();
            for (DocBlock.Table.Cell cell : row.cells()) {
                if (sb.length() > 0) {
                    sb.append(" | ");
                }
                List<String> texts = new ArrayList<>();
                collectCellText(cell.blocks(), texts);
                sb.append(String.join(" ", texts));
            }
            addWrapped(lines, sb.toString(), BODY_FONT_SIZE, MARGIN_LEFT);
        }
    }

    private void collectCellText(List<DocBlock> blocks, List<String> out) {
        if (blocks == null) {
            return;
        }
        for (DocBlock block : blocks) {
            if (block instanceof DocBlock.Paragraph p) {
                out.add(joinSpans(p.spans()));
            } else if (block instanceof DocBlock.Heading h) {
                out.add(joinSpans(h.spans()));
            } else if (block instanceof DocBlock.ListItem li) {
                out.add(joinSpans(li.spans()));
            } else if (block instanceof DocBlock.Quote q) {
                out.add(joinSpans(q.spans()));
            } else if (block instanceof DocBlock.CodeBlock c) {
                out.add(c.text());
            } else if (block instanceof DocBlock.Table nested) {
                for (DocBlock.Table.Row nr : nested.rows()) {
                    for (DocBlock.Table.Cell nc : nr.cells()) {
                        collectCellText(nc.blocks(), out);
                    }
                }
            }
        }
    }

    private void addWrapped(List<Line> lines, String text, double fontSize, double indent) {
        String normalized = text == null ? "" : text;
        if (normalized.isEmpty()) {
            lines.add(new Line("", fontSize, indent));
            return;
        }
        double maxWidth = PAGE_WIDTH - MARGIN_LEFT - indent - 40;
        StringBuilder cur = new StringBuilder();
        double width = 0;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c == '\n' || c == '\r') {
                if (cur.length() > 0 || i == 0) {
                    lines.add(new Line(cur.toString(), fontSize, indent));
                    cur.setLength(0);
                    width = 0;
                }
                continue;
            }
            double charWidth = fontSize * (LayoutAssembler.isWide(c) ? 1.0 : 0.55);
            if (width + charWidth > maxWidth && cur.length() > 0) {
                lines.add(new Line(cur.toString(), fontSize, indent));
                cur.setLength(0);
                width = 0;
            }
            cur.append(c);
            width += charWidth;
        }
        lines.add(new Line(cur.toString(), fontSize, indent));
    }

    private static double headingSize(int level) {
        return switch (level) {
            case 1 -> 20;
            case 2 -> 17;
            case 3 -> 15;
            default -> 14;
        };
    }

    private static String joinSpans(List<DocSpan> spans) {
        if (spans == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (DocSpan span : spans) {
            if (span != null && span.text() != null) {
                sb.append(span.text());
            }
        }
        return sb.toString();
    }

    private byte[] buildPdf(List<Line> lines, DocDocument doc) throws IOException {
        List<List<Line>> pages = paginate(lines);
        if (pages.isEmpty()) {
            pages.add(new ArrayList<>());
        }
        TreeSet<Integer> usedChars = new TreeSet<>();
        for (List<Line> page : pages) {
            for (Line line : page) {
                for (int i = 0; i < line.text.length(); i++) {
                    usedChars.add((int) line.text.charAt(i));
                }
            }
        }

        int pageCount = pages.size();
        int fontId = 3 + pageCount * 2;
        int cmapId = fontId + 1;
        int infoId = cmapId + 1;
        int maxObj = infoId;

        List<byte[]> pageObjs = new ArrayList<>(pageCount);
        List<byte[]> contentObjs = new ArrayList<>(pageCount);
        for (int i = 0; i < pageCount; i++) {
            int pageId = 3 + i * 2;
            int contentId = pageId + 1;
            byte[] content = renderPageContent(pages.get(i)).getBytes(StandardCharsets.US_ASCII);
            contentObjs.add(streamObject(content));
            StringBuilder page = new StringBuilder();
            page.append("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ")
                    .append((int) PAGE_WIDTH).append(' ').append((int) PAGE_HEIGHT)
                    .append("] /Resources << /Font << /F1 ").append(fontId)
                    .append(" 0 R >> >> /Contents ").append(contentId).append(" 0 R >>");
            pageObjs.add(page.toString().getBytes(StandardCharsets.US_ASCII));
        }

        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pageCount; i++) {
            if (i > 0) {
                kids.append(' ');
            }
            kids.append(3 + i * 2).append(" 0 R");
        }
        byte[] catalog = "<< /Type /Catalog /Pages 2 0 R >>".getBytes(StandardCharsets.US_ASCII);
        byte[] pagesObj = ("<< /Type /Pages /Kids [" + kids + "] /Count " + pageCount + " >>")
                .getBytes(StandardCharsets.US_ASCII);
        byte[] font = ("<< /Type /Font /Subtype /Type0 /BaseFont /STSong-Light"
                + " /Encoding /Identity-H /DescendantFonts ["
                + "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /STSong-Light"
                + " /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >>"
                + " /DW 1000 >> ] /ToUnicode " + cmapId + " 0 R >>")
                .getBytes(StandardCharsets.US_ASCII);
        byte[] cmap = streamObject(cmapBytes(usedChars));
        byte[] info = buildInfo(doc.getMeta());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeAscii(out, "%PDF-1.4\n");
        out.write(new byte[]{(byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});
        long[] offsets = new long[maxObj + 1];
        for (int id = 1; id <= maxObj; id++) {
            byte[] obj;
            if (id == 1) {
                obj = catalog;
            } else if (id == 2) {
                obj = pagesObj;
            } else if (id >= 3 && id < 3 + pageCount * 2) {
                int idx = id - 3;
                obj = (idx % 2 == 0) ? pageObjs.get(idx / 2) : contentObjs.get(idx / 2);
            } else if (id == fontId) {
                obj = font;
            } else if (id == cmapId) {
                obj = cmap;
            } else {
                obj = info;
            }
            offsets[id] = out.size();
            writeAscii(out, id + " 0 obj\n");
            out.write(obj);
            writeAscii(out, "\nendobj\n");
        }
        long xrefOffset = out.size();
        StringBuilder xref = new StringBuilder();
        xref.append("xref\n0 ").append(maxObj + 1).append('\n');
        xref.append("0000000000 65535 f \n");
        for (int id = 1; id <= maxObj; id++) {
            xref.append(String.format("%010d 00000 n \n", offsets[id]));
        }
        xref.append("trailer\n<< /Size ").append(maxObj + 1)
                .append(" /Root 1 0 R /Info ").append(infoId).append(" 0 R >>\n")
                .append("startxref\n").append(xrefOffset).append('\n').append("%%EOF\n");
        writeAscii(out, xref.toString());
        return out.toByteArray();
    }

    private List<List<Line>> paginate(List<Line> lines) {
        List<List<Line>> pages = new ArrayList<>();
        List<Line> current = new ArrayList<>();
        double y = MARGIN_TOP;
        for (Line line : lines) {
            double lineHeight = line.fontSize * 1.45 + 4;
            if (y - lineHeight < MARGIN_BOTTOM && !current.isEmpty()) {
                pages.add(current);
                current = new ArrayList<>();
                y = MARGIN_TOP;
            }
            current.add(line);
            y -= lineHeight;
        }
        if (!current.isEmpty()) {
            pages.add(current);
        }
        return pages;
    }

    private String renderPageContent(List<Line> lines) {
        StringBuilder sb = new StringBuilder();
        sb.append("BT\n");
        double y = MARGIN_TOP;
        for (Line line : lines) {
            double lineHeight = line.fontSize * 1.45 + 4;
            if (line.text.isEmpty()) {
                y -= lineHeight;
                continue;
            }
            sb.append("/F1 ").append(formatNumber(line.fontSize)).append(" Tf\n");
            sb.append("1 0 0 1 ").append(formatNumber(line.indent)).append(' ')
                    .append(formatNumber(y)).append(" Tm\n");
            sb.append('<').append(hexText(line.text)).append("> Tj\n");
            y -= lineHeight;
        }
        sb.append("ET\n");
        return sb.toString();
    }

    private static String formatNumber(double v) {
        if (v == Math.rint(v)) {
            return Long.toString((long) v);
        }
        return String.format(java.util.Locale.ROOT, "%.2f", v);
    }

    private static String hexText(String text) {
        StringBuilder sb = new StringBuilder(text.length() * 4);
        for (int i = 0; i < text.length(); i++) {
            sb.append(String.format("%04X", (int) text.charAt(i)));
        }
        return sb.toString();
    }

    private static byte[] cmapBytes(TreeSet<Integer> chars) {
        StringBuilder sb = new StringBuilder();
        sb.append("/CIDInit /ProcSet findresource begin\n")
                .append("12 dict begin\n")
                .append("begincmap\n")
                .append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
                .append("/CMapName /Adobe-Identity-UCS def\n")
                .append("/CMapType 2 def\n")
                .append("1 begincodespacerange\n")
                .append("<0000> <FFFF>\n")
                .append("endcodespacerange\n");
        List<Integer> all = new ArrayList<>(chars);
        int cursor = 0;
        while (cursor < all.size()) {
            int end = Math.min(all.size(), cursor + 100);
            sb.append(end - cursor).append(" beginbfchar\n");
            for (int i = cursor; i < end; i++) {
                int c = all.get(i);
                sb.append(String.format("<%04X> <%04X>\n", c, c));
            }
            sb.append("endbfchar\n");
            cursor = end;
        }
        sb.append("endcmap\n")
                .append("CMapName currentdict /CMap defineresource pop\n")
                .append("end\nend\n");
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private byte[] buildInfo(com.zifang.util.doc.DocMeta meta) {
        StringBuilder sb = new StringBuilder("<< /Producer (z-util PdfWriter)");
        if (meta != null) {
            appendTextEntry(sb, "Title", meta.getTitle());
            appendTextEntry(sb, "Author", meta.getAuthor());
            appendTextEntry(sb, "Subject", meta.getSubject());
            appendTextEntry(sb, "Keywords", meta.getKeywords());
            appendTextEntry(sb, "Creator", meta.getCreator());
            if (meta.getCreationDate() != null) {
                sb.append(" /CreationDate (").append(pdfDate(meta.getCreationDate())).append(')');
            }
            if (meta.getModDate() != null) {
                sb.append(" /ModDate (").append(pdfDate(meta.getModDate())).append(')');
            }
        }
        sb.append(" >>");
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private static void appendTextEntry(StringBuilder sb, String key, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        sb.append(" /").append(key).append(" <FEFF");
        for (int i = 0; i < value.length(); i++) {
            sb.append(String.format("%04X", (int) value.charAt(i)));
        }
        sb.append('>');
    }

    private static String pdfDate(OffsetDateTime time) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
        OffsetDateTime utc = time.withOffsetSameInstant(java.time.ZoneOffset.UTC);
        return "D:" + fmt.format(utc) + "Z";
    }

    private static byte[] streamObject(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeAscii(out, "<< /Length " + data.length + " >>\nstream\n");
        out.writeBytes(data);
        writeAscii(out, "\nendstream");
        return out.toByteArray();
    }

    private static void writeAscii(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.US_ASCII));
    }
}
