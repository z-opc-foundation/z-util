package com.zifang.util.yaml.core;

import com.zifang.util.yaml.exception.YamlParseException;
import com.zifang.util.yaml.model.YamlArray;
import com.zifang.util.yaml.model.YamlMap;

import java.util.ArrayList;
import java.util.List;

/**
 * 自研 YAML 块解析器：缩进驱动的递归下降
 * <p>
 * 覆盖日常配置面：块映射/块序列（含序列项内嵌映射）、行内集合 {@code {…}/[…] }、
 * 单双引号字符串、字面/折叠块标量（| |− |+ > 及 chomping）、行尾注释、
 * 文档分隔（只取第一个文档）、纯标量文档。锚点/别名与多行 plain 标量折叠
 * 不在支持面内，遇到即报错。
 */
public final class YamlBlockParser {

    private final String[] rawLines;
    private final List<Line> lines;
    private int idx;
    /** 序列项内嵌块时插回的虚拟行（如 "- - 1" 拆出内层首行） */
    private Line pushback;

    /** 取当前行：优先虚拟行 */
    private Line peek() {
        return pushback != null ? pushback : lines.get(idx);
    }

    private void advance() {
        if (pushback != null) {
            pushback = null;
        } else {
            idx++;
        }
    }

    /** 消费当前真实行后插回一个虚拟行（缩进取 contentCol） */
    private void replaceCurrentWith(int newIndent, String newText, int number) {
        idx++;
        pushback = new Line(newIndent, newText, number);
    }

    /** 处理后的行：indent 是缩进列数，text 是去缩进、去行尾注释后的内容；空行/注释行为 null */
    private static final class Line {
        final int indent;
        final String text;
        final int number;

        Line(int indent, String text, int number) {
            this.indent = indent;
            this.text = text;
            this.number = number;
        }
    }

    private YamlBlockParser(String text) {
        this.rawLines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        this.lines = new ArrayList<>(rawLines.length);
        boolean inDocument = false;
        boolean documentSeen = false;
        for (int i = 0; i < rawLines.length; i++) {
            String raw = rawLines[i];
            int indent = 0;
            while (indent < raw.length() && raw.charAt(indent) == ' ') {
                indent++;
            }
            if (indent < raw.length() && raw.charAt(indent) == '\t') {
                throw new YamlParseException("YAML 缩进不允许 TAB（第 " + (i + 1) + " 行）");
            }
            String trimmed = raw.substring(indent).trim();
            if (!inDocument) {
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    lines.add(new Line(indent, null, i + 1));
                    continue;
                }
                if (trimmed.equals("---")) {
                    inDocument = true;
                    documentSeen = true;
                    lines.add(new Line(indent, null, i + 1));
                    continue;
                }
                if (trimmed.startsWith("%")) {
                    lines.add(new Line(indent, null, i + 1));
                    continue;
                }
                inDocument = true;
                documentSeen = true;
            } else {
                if (trimmed.equals("---") || trimmed.equals("...")) {
                    // 只取第一个文档：其后所有行作废
                    for (int j = i; j < rawLines.length; j++) {
                        lines.add(new Line(0, null, j + 1));
                    }
                    break;
                }
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    lines.add(new Line(indent, null, i + 1));
                    continue;
                }
            }
            String stripped = stripComment(raw.substring(indent));
            lines.add(new Line(indent, stripped.trim().isEmpty() ? null : stripped, i + 1));
        }
        if (!documentSeen) {
            idx = lines.size();
        }
    }

    /**
     * 解析 YAML 文本的第一个文档
     *
     * @param text YAML 文本
     * @return YamlMap / YamlArray / 标量；空文档返回 null
     */
    public static Object parseDocument(String text) {
        return new YamlBlockParser(text).parseRoot();
    }

    private Object parseRoot() {
        skipBlank();
        if (idx >= lines.size()) {
            return null;
        }
        Line first = peek();
        if (first.indent > 0) {
            throw new YamlParseException("首行不应有缩进（第 " + first.number + " 行）");
        }
        if (isSeqItem(first.text)) {
            return parseSequence(0);
        }
        if (splitKey(first.text) != null) {
            return parseMapping(0);
        }
        // 纯标量文档
        advance();
        return parseInlineValue(first.text, -1, first.number);
    }

    /** 解析一个比 parentIndent 更深的块（映射或序列） */
    private Object parseNode(int parentIndent) {
        skipBlank();
        if (idx >= lines.size()) {
            return null;
        }
        Line line = peek();
        if (line.indent <= parentIndent) {
            return null;
        }
        if (isSeqItem(line.text)) {
            return parseSequence(line.indent);
        }
        if (splitKey(line.text) != null) {
            return parseMapping(line.indent);
        }
        advance();
        return parseInlineValue(line.text, line.indent, line.number);
    }

    private Object parseMapping(int indent) {
        YamlMap map = new YamlMap();
        while (true) {
            skipBlank();
            if (idx >= lines.size()) {
                break;
            }
            Line line = peek();
            if (line.indent < indent) {
                break;
            }
            if (line.indent > indent) {
                throw new YamlParseException("映射缩进不一致（第 " + line.number + " 行）：期望 "
                        + indent + " 列，实际 " + line.indent + " 列");
            }
            String[] kv = splitKey(line.text);
            if (kv == null) {
                throw new YamlParseException("映射行缺少 key（第 " + line.number + " 行）: " + line.text);
            }
            advance();
            Object key = YamlScalar.parse(kv[0]);
            if (key == null) {
                throw new YamlParseException("映射 key 不能为 null（第 " + line.number + " 行）");
            }
            if (kv[1].isEmpty()) {
                map.put(key.toString(), parseChildOrAfterKey(indent, line.number));
            } else {
                map.put(key.toString(), parseInlineValue(kv[1], indent, line.number));
            }
        }
        return map;
    }

    /** key: 后值为空：子块、同缩进序列或 null */
    private Object parseChildOrAfterKey(int indent, int lineNo) {
        skipBlank();
        if (idx >= lines.size()) {
            return null;
        }
        Line next = peek();
        if (next.indent > indent) {
            return parseNode(indent);
        }
        if (next.indent == indent && isSeqItem(next.text)) {
            return parseSequence(indent);
        }
        return null;
    }

    private Object parseSequence(int indent) {
        YamlArray array = new YamlArray();
        while (true) {
            skipBlank();
            if (idx >= lines.size()) {
                break;
            }
            Line line = peek();
            if (line.indent < indent || !isSeqItem(line.text)) {
                if (line.indent >= indent) {
                    throw new YamlParseException("序列缩进不一致（第 " + line.number + " 行）: " + line.text);
                }
                break;
            }
            String rest = line.text.equals("-") ? "" : line.text.substring(2).trim();
            if (rest.isEmpty()) {
                advance();
                array.add(parseNode(indent));
                continue;
            }
            // 序列项带内嵌块（"- - 1" / "- key: v"）：rest 拆成虚拟行插回，首键/首项与 - 同行
            int contentCol = indent + 2;
            if (isSeqItem(rest)) {
                replaceCurrentWith(contentCol, rest, line.number);
                array.add(parseSequence(contentCol));
                continue;
            }
            if (splitKey(rest) != null) {
                replaceCurrentWith(contentCol, rest, line.number);
                array.add(parseMapping(contentCol));
                continue;
            }
            advance();
            array.add(parseInlineValue(rest, indent, line.number));
        }
        return array;
    }

    private Object parseInlineValue(String rest, int parentIndent, int lineNo) {
        char c = rest.charAt(0);
        if (c == '|' || c == '>') {
            return parseBlockScalar(rest, parentIndent);
        }
        if (c == '{' || c == '[') {
            return parseFlow(rest, lineNo);
        }
        if (c == '&' || c == '*') {
            throw new YamlParseException("自研解析器暂不支持锚点/别名（第 " + lineNo + " 行）: " + rest);
        }
        return YamlScalar.parse(rest);
    }

    /**
     * 块标量（| / > + chomping + 可选显式缩进）。调用时 idx 已指向 header 的下一行。
     */
    private Object parseBlockScalar(String header, int parentIndent) {
        boolean folded = header.charAt(0) == '>';
        char chomp = ' ';
        Integer explicitIndent = null;
        for (int i = 1; i < header.length(); i++) {
            char h = header.charAt(i);
            if (h == '-' || h == '+') {
                chomp = h;
            } else if (Character.isDigit(h)) {
                explicitIndent = Character.getNumericValue(h);
            } else {
                throw new YamlParseException("块标量头不合法: " + header);
            }
        }
        int contentStart = idx;
        int blockIndent = explicitIndent != null ? parentIndent + explicitIndent : -1;
        if (blockIndent < 0) {
            for (int i = contentStart; i < lines.size(); i++) {
                Line line = lines.get(i);
                if (line.text == null) {
                    continue;
                }
                if (line.indent <= parentIndent) {
                    break;
                }
                blockIndent = line.indent;
                break;
            }
        }
        List<String> body = new ArrayList<>();
        int end = contentStart;
        if (blockIndent > parentIndent) {
            for (int i = contentStart; i < lines.size(); i++) {
                Line line = lines.get(i);
                if (line.text == null) {
                    // 空行属于块内容（保留为空行）；但若其后不再有块内容行则无妨
                    body.add("");
                    end = i + 1;
                    continue;
                }
                if (line.indent < blockIndent) {
                    break;
                }
                body.add(rawLines[line.number - 1].substring(Math.min(blockIndent, rawLines[line.number - 1].length())));
                end = i + 1;
            }
        }
        idx = end;
        return assembleBlockScalar(body, folded, chomp);
    }

    private static String assembleBlockScalar(List<String> body, boolean folded, char chomp) {
        while (!body.isEmpty() && body.get(body.size() - 1).isEmpty()) {
            body.remove(body.size() - 1);
        }
        if (body.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        if (folded) {
            for (String line : body) {
                if (line.isEmpty()) {
                    out.append('\n');
                } else {
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
                        out.append(' ');
                    }
                    out.append(line);
                }
            }
        } else {
            for (int i = 0; i < body.size(); i++) {
                if (i > 0) {
                    out.append('\n');
                }
                out.append(body.get(i));
            }
        }
        if (chomp != '-') {
            out.append('\n');
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- 行内流集合

    private Object parseFlow(String s, int lineNo) {
        FlowReader reader = new FlowReader(s, lineNo);
        Object value = reader.readValue();
        reader.skipWs();
        if (!reader.atEnd()) {
            throw new YamlParseException("行内集合后有剩余内容（第 " + lineNo + " 行）: " + reader.rest());
        }
        return value;
    }

    private static final class FlowReader {
        private final String s;
        private final int lineNo;
        private int pos;

        FlowReader(String s, int lineNo) {
            this.s = s;
            this.lineNo = lineNo;
        }

        Object readValue() {
            skipWs();
            if (atEnd()) {
                throw new YamlParseException("行内集合意外结束（第 " + lineNo + " 行）");
            }
            char c = s.charAt(pos);
            if (c == '{') {
                return readMap();
            }
            if (c == '[') {
                return readArray();
            }
            return YamlScalar.parse(readToken());
        }

        private YamlMap readMap() {
            YamlMap map = new YamlMap();
            pos++; // {
            skipWs();
            if (!atEnd() && s.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWs();
                Object key = quotedOrPlainToken();
                skipWs();
                if (atEnd() || s.charAt(pos) != ':') {
                    throw new YamlParseException("行内映射缺少冒号（第 " + lineNo + " 行）");
                }
                pos++;
                Object value = readValue();
                map.put(key == null ? "null" : key.toString(), value);
                skipWs();
                if (atEnd()) {
                    throw new YamlParseException("行内映射未闭合（第 " + lineNo + " 行）");
                }
                char c = s.charAt(pos);
                pos++;
                if (c == '}') {
                    return map;
                }
                if (c != ',') {
                    throw new YamlParseException("行内映射缺少逗号（第 " + lineNo + " 行）");
                }
            }
        }

        private YamlArray readArray() {
            YamlArray array = new YamlArray();
            pos++; // [
            skipWs();
            if (!atEnd() && s.charAt(pos) == ']') {
                pos++;
                return array;
            }
            while (true) {
                array.add(readValue());
                skipWs();
                if (atEnd()) {
                    throw new YamlParseException("行内序列未闭合（第 " + lineNo + " 行）");
                }
                char c = s.charAt(pos);
                pos++;
                if (c == ']') {
                    return array;
                }
                if (c != ',') {
                    throw new YamlParseException("行内序列缺少逗号（第 " + lineNo + " 行）");
                }
            }
        }

        private Object quotedOrPlainToken() {
            skipWs();
            char c = s.charAt(pos);
            if (c == '\'' || c == '"') {
                String quoted = readQuoted();
                skipWs();
                return YamlScalar.parse(quoted);
            }
            return YamlScalar.parse(readToken());
        }

        private String readToken() {
            int start = pos;
            while (!atEnd()) {
                char c = s.charAt(pos);
                if (c == ',' || c == '}' || c == ']' || c == ':') {
                    break;
                }
                if (c == '\'' || c == '"') {
                    readQuoted();
                    continue;
                }
                pos++;
            }
            return s.substring(start, pos).trim();
        }

        private String readQuoted() {
            char quote = s.charAt(pos);
            int start = pos;
            pos++;
            while (!atEnd()) {
                char c = s.charAt(pos);
                if (quote == '\'' && c == '\'' && pos + 1 < s.length() && s.charAt(pos + 1) == '\'') {
                    pos += 2;
                    continue;
                }
                if (c == '\\') {
                    pos += 2;
                    continue;
                }
                if (c == quote) {
                    pos++;
                    return s.substring(start, pos);
                }
                pos++;
            }
            throw new YamlParseException("行内引号字符串未闭合（第 " + lineNo + " 行）");
        }

        private void skipWs() {
            while (!atEnd() && (s.charAt(pos) == ' ' || s.charAt(pos) == '\t')) {
                pos++;
            }
        }

        private boolean atEnd() {
            return pos >= s.length();
        }

        private String rest() {
            return s.substring(pos);
        }
    }

    // ---------------------------------------------------------------- 行工具

    private void skipBlank() {
        if (pushback != null) {
            return;
        }
        while (idx < lines.size() && lines.get(idx).text == null) {
            idx++;
        }
    }

    /** 行内容按「引号感知」拆 key 与 value；无 key 返回 null */
    private static String[] splitKey(String text) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (quote == '\'' && c == '\'') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\'') {
                        i++;
                        continue;
                    }
                    quote = 0;
                } else if (quote == '"' && c == '\\') {
                    i++;
                } else if (quote == '"' && c == '"') {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
            } else if (c == ':' && depth == 0
                    && (i == text.length() - 1 || text.charAt(i + 1) == ' ')) {
                return new String[]{text.substring(0, i).trim(), text.substring(i + 1).trim()};
            }
        }
        return null;
    }

    private static boolean isSeqItem(String text) {
        return text != null && (text.equals("-") || text.startsWith("- "));
    }

    /** 引号感知地剥离行尾注释（# 前须有空白） */
    private static String stripComment(String s) {
        char quote = 0;
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (quote == '\'' && c == '\'') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '\'') {
                        i++;
                        continue;
                    }
                    quote = 0;
                } else if (quote == '"' && c == '\\') {
                    i++;
                } else if (quote == '"' && c == '"') {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
            } else if (c == '#' && i > 0 && (s.charAt(i - 1) == ' ' || s.charAt(i - 1) == '\t')) {
                return s.substring(0, i).trim();
            }
        }
        return s.trim();
    }
}
