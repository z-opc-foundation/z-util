package com.zifang.util.doc.docx;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import com.zifang.util.doc.DocMeta;
import com.zifang.util.doc.DocSpan;
import com.zifang.util.doc.zip.ZipSupport;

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
import java.util.TreeMap;

/**
 * DOCX 写入器：零第三方依赖生成 Word 2007+ 文档，可被 {@link DocxDocReader} 原样读回。
 * <p>
 * 覆盖段落/标题/列表/引用/代码块/表格（含 colspan/rowspan/表头）/图片（内嵌 media）/
 * 超链接（外部关系），以及 Sheet/Slides 块展平。
 */
public final class DocxWriter {

    private static final String NS_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String NS_WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";
    private static final String NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String NS_PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture";
    private static final String NS_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String NS_PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String NS_CT = "http://schemas.openxmlformats.org/package/2006/content-types";

    public byte[] write(DocDocument document) throws IOException {
        if (document == null) {
            throw new IllegalArgumentException("document 不能为 null");
        }
        State state = new State();
        String documentXml = buildDocumentXml(document, state);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml", utf8(contentTypes(state)));
        entries.put("_rels/.rels", utf8(rootRels()));
        entries.put("docProps/core.xml", utf8(coreProperties(document.getMeta())));
        entries.put("word/document.xml", utf8(documentXml));
        entries.put("word/_rels/document.xml.rels", utf8(documentRels(state)));
        entries.put("word/styles.xml", utf8(stylesXml()));
        entries.put("word/numbering.xml", utf8(numberingXml()));
        entries.putAll(state.media);
        return ZipSupport.write(entries);
    }

    public void write(DocDocument document, OutputStream out) throws IOException {
        out.write(write(document));
    }

    public void write(DocDocument document, Path path) throws IOException {
        Files.write(path, write(document));
    }

    private static final class State {
        private int nextRelId = 1;
        private final List<String> rels = new ArrayList<>();
        final Map<String, byte[]> media = new LinkedHashMap<>();

        String addLinkRel(String target) {
            String id = "rId" + nextRelId++;
            rels.add("<Relationship Id=\"" + id + "\" Type=\"" + NS_REL
                    + "/hyperlink\" Target=\"" + escapeAttr(target) + "\" TargetMode=\"External\"/>");
            return id;
        }

        String addImageRel(String target) {
            String id = "rId" + nextRelId++;
            rels.add("<Relationship Id=\"" + id + "\" Type=\"" + NS_REL
                    + "/image\" Target=\"" + escapeAttr(target) + "\"/>");
            return id;
        }

        String addMedia(byte[] data, String mimeType, String originalName) {
            String ext = extensionOf(originalName, mimeType);
            int index = media.size() + 1;
            String fileName = "image" + index + "." + ext;
            media.put("word/media/" + fileName, data == null ? new byte[0] : data);
            return "media/" + fileName;
        }
    }

    private String buildDocumentXml(DocDocument document, State state) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<w:document xmlns:w=\"").append(NS_W)
                .append("\" xmlns:r=\"").append(NS_R)
                .append("\" xmlns:wp=\"").append(NS_WP)
                .append("\" xmlns:a=\"").append(NS_A)
                .append("\" xmlns:pic=\"").append(NS_PIC).append("\"><w:body>");
        appendBlocks(sb, document.getBlocks(), state);
        sb.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
                .append("<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/></w:sectPr>");
        sb.append("</w:body></w:document>");
        return sb.toString();
    }

    private void appendBlocks(StringBuilder sb, List<DocBlock> blocks, State state) {
        if (blocks == null) {
            return;
        }
        for (DocBlock block : blocks) {
            if (block == null) {
                continue;
            }
            if (block instanceof DocBlock.Paragraph p) {
                appendParagraph(sb, null, p.spans(), null, state);
            } else if (block instanceof DocBlock.Heading h) {
                appendParagraph(sb, "Heading" + h.level(), h.spans(), null, state);
            } else if (block instanceof DocBlock.ListItem li) {
                int numId = li.ordered() ? 2 : 1;
                appendParagraph(sb, null, li.spans(), new int[]{numId, Math.max(0, li.level())}, state);
            } else if (block instanceof DocBlock.Quote q) {
                appendParagraph(sb, "Quote", q.spans(), null, state);
            } else if (block instanceof DocBlock.CodeBlock c) {
                sb.append("<w:p><w:pPr><w:pStyle w:val=\"Code\"/></w:pPr><w:r><w:rPr>")
                        .append(runProps(DocSpan.plain("").withMono())).append("</w:rPr>");
                String[] lines = c.text() == null ? new String[]{""} : c.text().split("\\R", -1);
                for (int i = 0; i < lines.length; i++) {
                    if (i > 0) {
                        sb.append("<w:br/>");
                    }
                    if (!lines[i].isEmpty()) {
                        sb.append("<w:t xml:space=\"preserve\">").append(escape(lines[i]))
                                .append("</w:t>");
                    }
                }
                sb.append("</w:r></w:p>");
            } else if (block instanceof DocBlock.Table t) {
                appendTable(sb, t, state);
            } else if (block instanceof DocBlock.Image img) {
                appendImage(sb, img, state);
            } else if (block instanceof DocBlock.Sheet sheet) {
                for (DocBlock.Sheet.SheetRow row : sheet.rows()) {
                    StringBuilder text = new StringBuilder();
                    for (DocBlock.Sheet.SheetCell cell : row.cells()) {
                        if (text.length() > 0) {
                            text.append(" | ");
                        }
                        text.append(cell.text());
                    }
                    appendParagraph(sb, null, List.of(DocSpan.plain(text.toString())), null, state);
                }
            } else if (block instanceof DocBlock.Slides slides) {
                for (DocBlock.Slides.Slide slide : slides.slides()) {
                    appendParagraph(sb, "Heading2", List.of(DocSpan.plain("Slide " + slide.index()
                            + (slide.title() == null || slide.title().isEmpty()
                            ? "" : ": " + slide.title()))), null, state);
                    appendBlocks(sb, slide.blocks(), state);
                }
            }
        }
    }

    private void appendParagraph(StringBuilder sb, String style, List<DocSpan> spans,
                                 int[] numPr, State state) {
        sb.append("<w:p><w:pPr>");
        if (style != null) {
            sb.append("<w:pStyle w:val=\"").append(escapeAttr(style)).append("\"/>");
        }
        if (numPr != null) {
            sb.append("<w:numPr><w:ilvl w:val=\"").append(numPr[1])
                    .append("\"/><w:numId w:val=\"").append(numPr[0]).append("\"/></w:numPr>");
        }
        sb.append("</w:pPr>");
        appendSpans(sb, spans, state);
        sb.append("</w:p>");
    }

    private void appendSpans(StringBuilder sb, List<DocSpan> spans, State state) {
        if (spans == null) {
            return;
        }
        for (DocSpan span : spans) {
            if (span == null) {
                continue;
            }
            String link = span.link();
            if (link != null && !link.isBlank()) {
                if (link.startsWith("#")) {
                    sb.append("<w:hyperlink w:anchor=\"").append(escapeAttr(link.substring(1))).append("\">");
                    appendRun(sb, span);
                    sb.append("</w:hyperlink>");
                } else {
                    String relId = state.addLinkRel(link);
                    sb.append("<w:hyperlink r:id=\"").append(relId).append("\">");
                    appendRun(sb, span);
                    sb.append("</w:hyperlink>");
                }
            } else {
                appendRun(sb, span);
            }
        }
    }

    private void appendRun(StringBuilder sb, DocSpan span) {
        sb.append("<w:r><w:rPr>").append(runProps(span)).append("</w:rPr>");
        String text = span.text() == null ? "" : span.text();
        String[] parts = text.split("\n", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                sb.append("<w:br/>");
            }
            if (!parts[i].isEmpty()) {
                sb.append("<w:t xml:space=\"preserve\">").append(escape(parts[i])).append("</w:t>");
            }
        }
        sb.append("</w:r>");
    }

    private String runProps(DocSpan span) {
        StringBuilder sb = new StringBuilder();
        if (span.bold()) {
            sb.append("<w:b/>");
        }
        if (span.italic()) {
            sb.append("<w:i/>");
        }
        if (span.strike()) {
            sb.append("<w:strike/>");
        }
        if (span.mono()) {
            sb.append("<w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/>");
        }
        return sb.toString();
    }

    private void appendImage(StringBuilder sb, DocBlock.Image img, State state) {
        String target = state.addMedia(img.data(), img.mimeType(), img.name());
        String relId = state.addImageRel(target);
        int width = img.width() != null && img.width() > 0 ? img.width() : 100;
        int height = img.height() != null && img.height() > 0 ? img.height() : 100;
        long cx = width * 9525L;
        long cy = height * 9525L;
        String fileName = target.substring(target.lastIndexOf('/') + 1);
        sb.append("<w:p><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
                .append("<wp:extent cx=\"").append(cx).append("\" cy=\"").append(cy).append("\"/>")
                .append("<wp:docPr id=\"").append(state.nextRelId).append("\" name=\"")
                .append(escapeAttr(fileName)).append("\"/>")
                .append("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">")
                .append("<pic:pic><pic:nvPicPr><pic:cNvPr id=\"").append(state.nextRelId)
                .append("\" name=\"").append(escapeAttr(fileName)).append("\"/><pic:cNvPicPr/></pic:nvPicPr>")
                .append("<pic:blipFill><a:blip r:embed=\"").append(relId)
                .append("\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>")
                .append("<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cx)
                .append("\" cy=\"").append(cy).append("\"/></a:xfrm>")
                .append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>")
                .append("</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>");
    }

    private static final class Pending {
        final int colspan;
        final int remaining;

        Pending(int colspan, int remaining) {
            this.colspan = colspan;
            this.remaining = remaining;
        }
    }

    private static final class Place {
        final int col;
        final Pending continuation;
        final DocBlock.Table.Cell cell;

        Place(int col, Pending continuation, DocBlock.Table.Cell cell) {
            this.col = col;
            this.continuation = continuation;
            this.cell = cell;
        }
    }

    private void appendTable(StringBuilder sb, DocBlock.Table table, State state) {
        List<DocBlock.Table.Row> rows = table.rows();
        boolean anyHeader = rows.stream().anyMatch(DocBlock.Table.Row::header);
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"0\" w:type=\"auto\"/>")
                .append("<w:tblBorders>")
                .append("<w:top w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>")
                .append("<w:left w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>")
                .append("<w:bottom w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>")
                .append("<w:right w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>")
                .append("<w:insideH w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>")
                .append("<w:insideV w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>")
                .append("</w:tblBorders></w:tblPr>");
        TreeMap<Integer, Pending> pending = new TreeMap<>();
        for (int r = 0; r < rows.size(); r++) {
            DocBlock.Table.Row row = rows.get(r);
            List<Place> places = new ArrayList<>();
            TreeMap<Integer, Pending> currentPending = new TreeMap<>(pending);
            List<DocBlock.Table.Cell> cells = row.cells();
            int ci = 0;
            int col = 0;
            while (ci < cells.size() || !currentPending.isEmpty()) {
                if (currentPending.containsKey(col)) {
                    Pending p = currentPending.remove(col);
                    places.add(new Place(col, p, null));
                    col += p.colspan;
                } else if (ci < cells.size()) {
                    DocBlock.Table.Cell cell = cells.get(ci++);
                    places.add(new Place(col, null, cell));
                    col += Math.max(1, cell.colspan());
                } else {
                    var entry = currentPending.pollFirstEntry();
                    places.add(new Place(entry.getKey(), entry.getValue(), null));
                    col = entry.getKey() + entry.getValue().colspan;
                }
            }
            boolean header = row.header() || (!anyHeader && r == 0);
            sb.append("<w:tr>");
            if (header) {
                sb.append("<w:trPr><w:tblHeader/></w:trPr>");
            }
            TreeMap<Integer, Pending> nextPending = new TreeMap<>();
            for (Place place : places) {
                sb.append("<w:tc><w:tcPr>");
                if (place.continuation != null) {
                    Pending p = place.continuation;
                    if (p.colspan > 1) {
                        sb.append("<w:gridSpan w:val=\"").append(p.colspan).append("\"/>");
                    }
                    sb.append("<w:vMerge/></w:tcPr><w:p/></w:tc>");
                    if (p.remaining > 1) {
                        nextPending.put(place.col, new Pending(p.colspan, p.remaining - 1));
                    }
                } else {
                    DocBlock.Table.Cell cell = place.cell;
                    int colspan = Math.max(1, cell.colspan());
                    int rowspan = Math.max(1, cell.rowspan());
                    if (colspan > 1) {
                        sb.append("<w:gridSpan w:val=\"").append(colspan).append("\"/>");
                    }
                    if (rowspan > 1) {
                        sb.append("<w:vMerge w:val=\"restart\"/>");
                    }
                    sb.append("</w:tcPr>");
                    if (cell.blocks() == null || cell.blocks().isEmpty()) {
                        sb.append("<w:p/>");
                    } else {
                        appendBlocks(sb, cell.blocks(), state);
                    }
                    sb.append("</w:tc>");
                    if (rowspan > 1) {
                        nextPending.put(place.col, new Pending(colspan, rowspan - 1));
                    }
                }
            }
            sb.append("</w:tr>");
            pending = nextPending;
        }
        sb.append("</w:tbl>");
    }

    private String contentTypes(State state) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<Types xmlns=\"").append(NS_CT).append("\">")
                .append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
                .append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
                .append("<Default Extension=\"png\" ContentType=\"image/png\"/>")
                .append("<Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>")
                .append("<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>")
                .append("<Default Extension=\"gif\" ContentType=\"image/gif\"/>")
                .append("<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>")
                .append("<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>")
                .append("<Override PartName=\"/word/numbering.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml\"/>")
                .append("<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>")
                .append("</Types>");
        return sb.toString();
    }

    private String rootRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"" + NS_PKG_REL + "\">"
                + "<Relationship Id=\"rId1\" Type=\"" + NS_REL + "/officeDocument\" Target=\"word/document.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                + "</Relationships>";
    }

    private String documentRels(State state) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<Relationships xmlns=\"").append(NS_PKG_REL).append("\">");
        int base = state.nextRelId;
        sb.append("<Relationship Id=\"rId").append(base)
                .append("\" Type=\"").append(NS_REL).append("/styles\" Target=\"styles.xml\"/>")
                .append("<Relationship Id=\"rId").append(base + 1)
                .append("\" Type=\"").append(NS_REL).append("/numbering\" Target=\"numbering.xml\"/>");
        for (String rel : state.rels) {
            sb.append(rel);
        }
        sb.append("</Relationships>");
        return sb.toString();
    }

    private String stylesXml() {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<w:styles xmlns:w=\"").append(NS_W).append("\">")
                .append("<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\">")
                .append("<w:name w:val=\"Normal\"/></w:style>");
        for (int level = 1; level <= 6; level++) {
            sb.append("<w:style w:type=\"paragraph\" w:styleId=\"Heading").append(level).append("\">")
                    .append("<w:name w:val=\"heading ").append(level).append("\"/>")
                    .append("<w:pPr><w:outlineLvl w:val=\"").append(level - 1).append("\"/></w:pPr>")
                    .append("</w:style>");
        }
        sb.append("<w:style w:type=\"paragraph\" w:styleId=\"Quote\"><w:name w:val=\"Quote\"/>")
                .append("<w:pPr><w:ind w:left=\"720\"/></w:pPr></w:style>")
                .append("<w:style w:type=\"paragraph\" w:styleId=\"Code\"><w:name w:val=\"Code\"/>")
                .append("<w:rPr><w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\"/></w:rPr></w:style>")
                .append("</w:styles>");
        return sb.toString();
    }

    private String numberingXml() {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<w:numbering xmlns:w=\"").append(NS_W).append("\">");
        // abstractNum 0: bullet；abstractNum 1: decimal
        sb.append("<w:abstractNum w:abstractNumId=\"0\">");
        for (int lvl = 0; lvl < 9; lvl++) {
            sb.append("<w:lvl w:ilvl=\"").append(lvl).append("\"><w:start w:val=\"1\"/>")
                    .append("<w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"•\"/></w:lvl>");
        }
        sb.append("</w:abstractNum>");
        sb.append("<w:abstractNum w:abstractNumId=\"1\">");
        for (int lvl = 0; lvl < 9; lvl++) {
            sb.append("<w:lvl w:ilvl=\"").append(lvl).append("\"><w:start w:val=\"1\"/>")
                    .append("<w:numFmt w:val=\"decimal\"/><w:lvlText w:val=\"%")
                    .append(lvl + 1).append(".\"/></w:lvl>");
        }
        sb.append("</w:abstractNum>")
                .append("<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>")
                .append("<w:num w:numId=\"2\"><w:abstractNumId w:val=\"1\"/></w:num>")
                .append("</w:numbering>");
        return sb.toString();
    }

    private String coreProperties(DocMeta meta) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\"")
                .append(" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"")
                .append(" xmlns:dcterms=\"http://purl.org/dc/terms/\"")
                .append(" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">");
        if (meta != null) {
            appendElem(sb, "dc:title", meta.getTitle());
            appendElem(sb, "dc:creator", meta.getAuthor());
            appendElem(sb, "cp:lastModifiedBy", meta.getCreator());
            appendElem(sb, "dc:subject", meta.getSubject());
            appendElem(sb, "dc:keywords", meta.getKeywords());
            if (meta.getCreationDate() != null) {
                appendElem(sb, "dcterms:created", w3cDate(meta.getCreationDate()), " xsi:type=\"dcterms:W3CDTF\"");
            }
            if (meta.getModDate() != null) {
                appendElem(sb, "dcterms:modified", w3cDate(meta.getModDate()), " xsi:type=\"dcterms:W3CDTF\"");
            }
        }
        sb.append("</cp:coreProperties>");
        return sb.toString();
    }

    private static void appendElem(StringBuilder sb, String tag, String value) {
        appendElem(sb, tag, value, "");
    }

    private static void appendElem(StringBuilder sb, String tag, String value, String attrs) {
        if (value == null) {
            return;
        }
        sb.append('<').append(tag).append(attrs).append('>').append(escape(value))
                .append("</").append(tag).append('>');
    }

    private static String w3cDate(OffsetDateTime date) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(date);
    }

    private static String extensionOf(String name, String mimeType) {
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                String ext = name.substring(dot + 1).toLowerCase();
                if (ext.matches("[a-z0-9]{1,8}")) {
                    return ext;
                }
            }
        }
        if (mimeType != null) {
            switch (mimeType.toLowerCase()) {
                case "image/png":
                    return "png";
                case "image/jpeg":
                case "image/jpg":
                    return "jpg";
                case "image/gif":
                    return "gif";
                default:
                    break;
            }
        }
        return "bin";
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&apos;");
                default -> {
                    if (c == '\t' || c == '\n' || c == '\r' || c >= 0x20) {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static String escapeAttr(String text) {
        return escape(text);
    }
}
