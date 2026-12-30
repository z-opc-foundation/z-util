package com.zifang.util.doc.pptx;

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

/**
 * PPTX 写入器：零第三方依赖生成 PowerPoint 2007+ 演示文稿，可被 {@link PptxDocReader} 读回。
 * <p>
 * 支持标题占位符、正文段落/标题/列表/引用/代码块/表格/图片（内嵌 ppt/media），
 * 并附带最小可用的母版、版式、主题与文档属性。
 */
public final class PptxWriter {

    private static final String NS_P = "http://schemas.openxmlformats.org/presentationml/2006/main";
    private static final String NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String NS_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String NS_PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String NS_CT = "http://schemas.openxmlformats.org/package/2006/content-types";
    private static final String REL_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";

    public byte[] write(DocDocument document) throws IOException {
        if (document == null) {
            throw new IllegalArgumentException("document 不能为 null");
        }
        List<DocBlock.Slides.Slide> slides = extractSlides(document.getBlocks());
        Map<String, byte[]> entries = new LinkedHashMap<>();
        List<SlideState> states = new ArrayList<>();
        for (int i = 0; i < slides.size(); i++) {
            SlideState state = new SlideState();
            String xml = buildSlideXml(slides.get(i), state);
            states.add(state);
            entries.put("ppt/slides/slide" + (i + 1) + ".xml", utf8(xml));
            entries.put("ppt/slides/_rels/slide" + (i + 1) + ".xml.rels", utf8(slideRels(state)));
            entries.putAll(state.media);
        }
        entries.put("[Content_Types].xml", utf8(contentTypes(slides.size(), states)));
        entries.put("_rels/.rels", utf8(rootRels()));
        entries.put("docProps/core.xml", utf8(coreProperties(document.getMeta())));
        entries.put("ppt/presentation.xml", utf8(presentationXml(slides.size())));
        entries.put("ppt/_rels/presentation.xml.rels", utf8(presentationRels(slides.size())));
        entries.put("ppt/slideMasters/slideMaster1.xml", utf8(slideMasterXml()));
        entries.put("ppt/slideMasters/_rels/slideMaster1.xml.rels", utf8(slideMasterRels()));
        entries.put("ppt/slideLayouts/slideLayout1.xml", utf8(slideLayoutXml()));
        entries.put("ppt/slideLayouts/_rels/slideLayout1.xml.rels", utf8(slideLayoutRels()));
        entries.put("ppt/theme/theme1.xml", utf8(themeXml()));
        return ZipSupport.write(entries);
    }

    public void write(DocDocument document, OutputStream out) throws IOException {
        out.write(write(document));
    }

    public void write(DocDocument document, Path path) throws IOException {
        Files.write(path, write(document));
    }

    private List<DocBlock.Slides.Slide> extractSlides(List<DocBlock> blocks) {
        List<DocBlock.Slides.Slide> slides = new ArrayList<>();
        if (blocks == null) {
            return slides;
        }
        for (DocBlock block : blocks) {
            if (block instanceof DocBlock.Slides s) {
                slides.addAll(s.slides());
            }
        }
        return slides;
    }

    private static final class SlideState {
        private int nextRelId = 2;
        private int nextShapeId = 2;
        final List<String> rels = new ArrayList<>();
        final Map<String, byte[]> media = new LinkedHashMap<>();

        int nextShapeId() {
            return nextShapeId++;
        }

        String addImage(byte[] data, String mimeType, String originalName) {
            String ext = extensionOf(originalName, mimeType);
            int index = media.size() + 1;
            String fileName = "image" + index + "." + ext;
            media.put("ppt/media/" + fileName, data == null ? new byte[0] : data);
            String id = "rId" + nextRelId++;
            rels.add("<Relationship Id=\"" + id + "\" Type=\"" + NS_REL
                    + "/image\" Target=\"../media/" + fileName + "\"/>");
            return id;
        }
    }

    private String buildSlideXml(DocBlock.Slides.Slide slide, SlideState state) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<p:sld xmlns:a=\"").append(NS_A)
                .append("\" xmlns:r=\"").append(NS_R)
                .append("\" xmlns:p=\"").append(NS_P).append("\">")
                .append("<p:cSld><p:spTree>")
                .append("<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>")
                .append("<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>")
                .append("<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>");
        if (slide.title() != null && !slide.title().isEmpty()) {
            appendTitleShape(sb, slide.title(), state);
        }
        appendSlideBlocks(sb, slide.blocks(), state);
        sb.append("</p:spTree></p:cSld>")
                .append("<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>");
        return sb.toString();
    }

    private void appendTitleShape(StringBuilder sb, String title, SlideState state) {
        int id = state.nextShapeId();
        sb.append("<p:sp><p:nvSpPr><p:cNvPr id=\"").append(id).append("\" name=\"Title ")
                .append(id).append("\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr>")
                .append("<p:nvPr><p:ph type=\"title\"/></p:nvPr></p:nvSpPr>")
                .append("<p:spPr><a:xfrm><a:off x=\"457200\" y=\"274638\"/>")
                .append("<a:ext cx=\"8229600\" cy=\"1143000\"/></a:xfrm>")
                .append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>")
                .append("<p:txBody><a:bodyPr/><a:lstStyle/><a:p>")
                .append("<a:r><a:rPr lang=\"zh-CN\" sz=\"3200\" b=\"1\"/><a:t>")
                .append(escape(title)).append("</a:t></a:r></a:p></p:txBody></p:sp>");
    }

    private void appendSlideBlocks(StringBuilder sb, List<DocBlock> blocks, SlideState state) {
        if (blocks == null) {
            return;
        }
        for (DocBlock block : blocks) {
            if (block == null) {
                continue;
            }
            if (block instanceof DocBlock.Table table) {
                appendTable(sb, table, state);
            } else if (block instanceof DocBlock.Image image) {
                appendImage(sb, image, state);
            } else {
                List<List<DocSpan>> paragraphs = paragraphsOf(block);
                if (!paragraphs.isEmpty()) {
                    appendTextShape(sb, paragraphs, state);
                }
            }
        }
    }

    private List<List<DocSpan>> paragraphsOf(DocBlock block) {
        List<List<DocSpan>> result = new ArrayList<>();
        if (block instanceof DocBlock.Paragraph p) {
            result.add(p.spans());
        } else if (block instanceof DocBlock.Heading h) {
            List<DocSpan> spans = new ArrayList<>();
            if (h.spans() != null) {
                for (DocSpan span : h.spans()) {
                    spans.add(span == null ? null : span.withBold());
                }
            }
            result.add(spans);
        } else if (block instanceof DocBlock.ListItem li) {
            String marker = li.ordered() ? "1. " : "• ";
            List<DocSpan> spans = new ArrayList<>();
            spans.add(DocSpan.plain(marker));
            if (li.spans() != null) {
                spans.addAll(li.spans());
            }
            result.add(spans);
        } else if (block instanceof DocBlock.Quote q) {
            result.add(q.spans());
        } else if (block instanceof DocBlock.CodeBlock c) {
            String[] lines = c.text() == null ? new String[]{""} : c.text().split("\\R", -1);
            for (String line : lines) {
                result.add(List.of(DocSpan.plain(line).withMono()));
            }
        } else if (block instanceof DocBlock.Sheet sheet) {
            for (DocBlock.Sheet.SheetRow row : sheet.rows()) {
                StringBuilder line = new StringBuilder();
                for (DocBlock.Sheet.SheetCell cell : row.cells()) {
                    if (line.length() > 0) {
                        line.append(" | ");
                    }
                    line.append(cell.text());
                }
                if (line.length() > 0) {
                    result.add(List.of(DocSpan.plain(line.toString())));
                }
            }
        } else if (block instanceof DocBlock.Slides slides) {
            for (DocBlock.Slides.Slide nested : slides.slides()) {
                result.add(List.of(DocSpan.plain("Slide " + nested.index()
                        + (nested.title() == null || nested.title().isEmpty()
                        ? "" : ": " + nested.title())).withBold()));
                for (DocBlock inner : nested.blocks()) {
                    result.addAll(paragraphsOf(inner));
                }
            }
        }
        return result;
    }

    private void appendTextShape(StringBuilder sb, List<List<DocSpan>> paragraphs, SlideState state) {
        int id = state.nextShapeId();
        long y = 1600000L + Math.max(0, id - 3) * 600000L;
        sb.append("<p:sp><p:nvSpPr><p:cNvPr id=\"").append(id).append("\" name=\"Content ")
                .append(id).append("\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>")
                .append("<p:spPr><a:xfrm><a:off x=\"457200\" y=\"").append(y).append("\"/>")
                .append("<a:ext cx=\"8229600\" cy=\"560000\"/></a:xfrm>")
                .append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>")
                .append("<p:txBody><a:bodyPr wrap=\"square\"/><a:lstStyle/>");
        for (List<DocSpan> spans : paragraphs) {
            sb.append("<a:p>");
            if (spans != null) {
                for (DocSpan span : spans) {
                    if (span == null || span.text() == null || span.text().isEmpty()) {
                        continue;
                    }
                    sb.append("<a:r>");
                    boolean styled = span.bold() || span.italic() || span.strike() || span.mono();
                    if (styled) {
                        sb.append("<a:rPr lang=\"zh-CN\"");
                        if (span.bold()) {
                            sb.append(" b=\"1\"");
                        }
                        if (span.italic()) {
                            sb.append(" i=\"1\"");
                        }
                        if (span.strike()) {
                            sb.append(" strike=\"sngStrike\"");
                        }
                        if (span.mono()) {
                            sb.append("><a:latin typeface=\"Consolas\"/></a:rPr>");
                        } else {
                            sb.append("/>");
                        }
                    }
                    sb.append("<a:t>").append(escape(span.text())).append("</a:t></a:r>");
                }
            }
            sb.append("</a:p>");
        }
        sb.append("</p:txBody></p:sp>");
    }

    private void appendTable(StringBuilder sb, DocBlock.Table table, SlideState state) {
        List<DocBlock.Table.Row> rows = table.rows();
        int maxCols = 1;
        for (DocBlock.Table.Row row : rows) {
            int cols = 0;
            for (DocBlock.Table.Cell cell : row.cells()) {
                cols += Math.max(1, cell.colspan());
            }
            maxCols = Math.max(maxCols, cols);
        }
        int id = state.nextShapeId();
        long totalWidth = 8229600L;
        long colWidth = totalWidth / maxCols;
        long rowHeight = 370840L;
        sb.append("<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"").append(id)
                .append("\" name=\"Table ").append(id).append("\"/>")
                .append("<p:cNvGraphicFramePr><a:graphicFrameLocks noGrp=\"1\"/></p:cNvGraphicFramePr>")
                .append("<p:nvPr/></p:nvGraphicFramePr>")
                .append("<p:xfrm><a:off x=\"457200\" y=\"1600000\"/>")
                .append("<a:ext cx=\"").append(totalWidth).append("\" cy=\"")
                .append(rowHeight * Math.max(1, rows.size())).append("\"/></p:xfrm>")
                .append("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/table\">")
                .append("<a:tbl><a:tblPr firstRow=\"1\"/><a:tblGrid>");
        for (int c = 0; c < maxCols; c++) {
            sb.append("<a:gridCol w=\"").append(colWidth).append("\"/>");
        }
        sb.append("</a:tblGrid>");
        for (DocBlock.Table.Row row : rows) {
            sb.append("<a:tr h=\"").append(rowHeight).append("\">");
            for (DocBlock.Table.Cell cell : row.cells()) {
                int colspan = Math.max(1, cell.colspan());
                sb.append("<a:tc gridSpan=\"").append(colspan).append("\"><a:txBody>")
                        .append("<a:bodyPr/><a:lstStyle/>");
                List<List<DocSpan>> paragraphs = cellParagraphs(cell);
                if (paragraphs.isEmpty()) {
                    sb.append("<a:p/>");
                } else {
                    for (List<DocSpan> spans : paragraphs) {
                        sb.append("<a:p>");
                        if (spans != null) {
                            for (DocSpan span : spans) {
                                if (span == null || span.text() == null || span.text().isEmpty()) {
                                    continue;
                                }
                                sb.append("<a:r><a:t>").append(escape(span.text()))
                                        .append("</a:t></a:r>");
                            }
                        }
                        sb.append("</a:p>");
                    }
                }
                sb.append("</a:txBody><a:tcPr/></a:tc>");
            }
            sb.append("</a:tr>");
        }
        sb.append("</a:tbl></a:graphicData></a:graphic></p:graphicFrame>");
    }

    private List<List<DocSpan>> cellParagraphs(DocBlock.Table.Cell cell) {
        List<List<DocSpan>> result = new ArrayList<>();
        if (cell.blocks() == null) {
            return result;
        }
        for (DocBlock block : cell.blocks()) {
            result.addAll(paragraphsOf(block));
        }
        return result;
    }

    private void appendImage(StringBuilder sb, DocBlock.Image image, SlideState state) {
        String relId = state.addImage(image.data(), image.mimeType(), image.name());
        int width = image.width() != null && image.width() > 0 ? image.width() : 100;
        int height = image.height() != null && image.height() > 0 ? image.height() : 100;
        long cx = width * 9525L;
        long cy = height * 9525L;
        int id = state.nextShapeId();
        String name = image.name() == null || image.name().isEmpty() ? "image" + id : image.name();
        sb.append("<p:pic><p:nvPicPr><p:cNvPr id=\"").append(id).append("\" name=\"")
                .append(escapeAttr(name)).append("\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/>")
                .append("</p:cNvPicPr><p:nvPr/></p:nvPicPr>")
                .append("<p:blipFill><a:blip r:embed=\"").append(relId)
                .append("\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>")
                .append("<p:spPr><a:xfrm><a:off x=\"457200\" y=\"1600000\"/>")
                .append("<a:ext cx=\"").append(cx).append("\" cy=\"").append(cy).append("\"/></a:xfrm>")
                .append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic>");
    }

    private String slideRels(SlideState state) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<Relationships xmlns=\"").append(NS_PKG_REL).append("\">")
                .append("<Relationship Id=\"rId1\" Type=\"").append(REL_TYPE)
                .append("slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>");
        for (String rel : state.rels) {
            sb.append(rel);
        }
        sb.append("</Relationships>");
        return sb.toString();
    }

    private String presentationXml(int slideCount) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<p:presentation xmlns:a=\"").append(NS_A)
                .append("\" xmlns:r=\"").append(NS_R)
                .append("\" xmlns:p=\"").append(NS_P).append("\">")
                .append("<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/>")
                .append("</p:sldMasterIdLst>");
        if (slideCount > 0) {
            sb.append("<p:sldIdLst>");
            for (int i = 0; i < slideCount; i++) {
                sb.append("<p:sldId id=\"").append(256 + i).append("\" r:id=\"rId")
                        .append(2 + i).append("\"/>");
            }
            sb.append("</p:sldIdLst>");
        }
        sb.append("<p:sldSz cx=\"9144000\" cy=\"6858000\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/>")
                .append("</p:presentation>");
        return sb.toString();
    }

    private String presentationRels(int slideCount) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<Relationships xmlns=\"").append(NS_PKG_REL).append("\">")
                .append("<Relationship Id=\"rId1\" Type=\"").append(REL_TYPE)
                .append("slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>");
        for (int i = 0; i < slideCount; i++) {
            sb.append("<Relationship Id=\"rId").append(2 + i).append("\" Type=\"")
                    .append(REL_TYPE).append("slide\" Target=\"slides/slide")
                    .append(i + 1).append(".xml\"/>");
        }
        sb.append("</Relationships>");
        return sb.toString();
    }

    private String contentTypes(int slideCount, List<SlideState> states) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<Types xmlns=\"").append(NS_CT).append("\">")
                .append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
                .append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
                .append("<Default Extension=\"png\" ContentType=\"image/png\"/>")
                .append("<Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>")
                .append("<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>")
                .append("<Default Extension=\"gif\" ContentType=\"image/gif\"/>")
                .append("<Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>")
                .append("<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/>")
                .append("<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/>")
                .append("<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>")
                .append("<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>");
        for (int i = 0; i < slideCount; i++) {
            sb.append("<Override PartName=\"/ppt/slides/slide").append(i + 1)
                    .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>");
        }
        sb.append("</Types>");
        return sb.toString();
    }

    private String rootRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"" + NS_PKG_REL + "\">"
                + "<Relationship Id=\"rId1\" Type=\"" + NS_REL + "/officeDocument\" Target=\"ppt/presentation.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                + "</Relationships>";
    }

    private String slideMasterXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<p:sldMaster xmlns:a=\"" + NS_A + "\" xmlns:r=\"" + NS_R
                + "\" xmlns:p=\"" + NS_P + "\">"
                + "<p:cSld><p:spTree>"
                + "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>"
                + "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>"
                + "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"
                + "</p:spTree></p:cSld>"
                + "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\""
                + " accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\""
                + " accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>"
                + "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst>"
                + "</p:sldMaster>";
    }

    private String slideMasterRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"" + NS_PKG_REL + "\">"
                + "<Relationship Id=\"rId1\" Type=\"" + NS_REL + "/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"" + NS_REL + "/theme\" Target=\"../theme/theme1.xml\"/>"
                + "</Relationships>";
    }

    private String slideLayoutXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<p:sldLayout xmlns:a=\"" + NS_A + "\" xmlns:r=\"" + NS_R
                + "\" xmlns:p=\"" + NS_P + "\" type=\"blank\" preserve=\"1\">"
                + "<p:cSld name=\"Blank\"><p:spTree>"
                + "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>"
                + "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>"
                + "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"
                + "</p:spTree></p:cSld>"
                + "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>";
    }

    private String slideLayoutRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"" + NS_PKG_REL + "\">"
                + "<Relationship Id=\"rId1\" Type=\"" + NS_REL + "/slideMaster\" Target=\"../slideMasters/slideMaster1.xml\"/>"
                + "</Relationships>";
    }

    private String themeXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<a:theme xmlns:a=\"" + NS_A + "\" name=\"Office Theme\"><a:themeElements>"
                + "<a:clrScheme name=\"Office\">"
                + "<a:dk1><a:sysClr val=\"windowText\" lastClr=\"000000\"/></a:dk1>"
                + "<a:lt1><a:sysClr val=\"window\" lastClr=\"FFFFFF\"/></a:lt1>"
                + "<a:dk2><a:srgbClr val=\"44546A\"/></a:dk2>"
                + "<a:lt2><a:srgbClr val=\"E7E6E6\"/></a:lt2>"
                + "<a:accent1><a:srgbClr val=\"4472C4\"/></a:accent1>"
                + "<a:accent2><a:srgbClr val=\"ED7D31\"/></a:accent2>"
                + "<a:accent3><a:srgbClr val=\"A5A5A5\"/></a:accent3>"
                + "<a:accent4><a:srgbClr val=\"FFC000\"/></a:accent4>"
                + "<a:accent5><a:srgbClr val=\"5B9BD5\"/></a:accent5>"
                + "<a:accent6><a:srgbClr val=\"70AD47\"/></a:accent6>"
                + "<a:hlink><a:srgbClr val=\"0563C1\"/></a:hlink>"
                + "<a:folHlink><a:srgbClr val=\"954F72\"/></a:folHlink>"
                + "</a:clrScheme>"
                + "<a:fontScheme name=\"Office\">"
                + "<a:majorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont>"
                + "<a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont>"
                + "</a:fontScheme>"
                + "<a:fmtScheme name=\"Office\"><a:fillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:fillStyleLst>"
                + "<a:lnStyleLst><a:ln w=\"9525\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln></a:lnStyleLst>"
                + "<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>"
                + "<a:bgFillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:bgFillStyleLst>"
                + "</a:fmtScheme></a:themeElements></a:theme>";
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
                appendElem(sb, "dcterms:created", w3cDate(meta.getCreationDate()));
            }
            if (meta.getModDate() != null) {
                appendElem(sb, "dcterms:modified", w3cDate(meta.getModDate()));
            }
        }
        sb.append("</cp:coreProperties>");
        return sb.toString();
    }

    private static void appendElem(StringBuilder sb, String tag, String value) {
        if (value == null) {
            return;
        }
        sb.append('<').append(tag).append('>').append(escape(value))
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
