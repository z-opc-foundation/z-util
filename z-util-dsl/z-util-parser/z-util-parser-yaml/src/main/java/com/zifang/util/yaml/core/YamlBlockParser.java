package com.zifang.util.yaml.core;

import com.zifang.util.yaml.exception.YamlParseException;
import com.zifang.util.yaml.model.YamlArray;
import com.zifang.util.yaml.model.YamlMap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 自研 YAML 块解析器：缩进驱动的递归下降
 * <p>
 * 覆盖日常配置面：块映射/块序列（含序列项内嵌映射）、行内集合 {@code {…}/[…] }
 *（含跨行）、单双引号字符串、字面/折叠块标量（| |− |+ > 及 chomping，保留块内空行与 # 行）、
 * 行尾注释、文档分隔（{@link #parseDocument} 取第一个文档，{@link #parseAllDocuments} 取全部文档）、
 * 纯标量文档、多行 plain 标量折叠、锚点 {@code &name}/别名 {@code *name}
 * 与合并键 {@code <<}（支持映射及映射列表，显式键优先、先列出的合并源优先）、
 * 类型标签（{@code !!str/!!int/!!float/!!bool/!!null/!!seq/!!map} 强类型转换，
 * 自定义 {@code !tag} 透传底层值）。
 */
public final class YamlBlockParser {

    private final String[] rawLines;
    private final List<YamlG4Lexer.YamlLineView> lines;
    private int idx;
    /** 序列项内嵌块时插回的虚拟行（如 "- - 1" 拆出内层首行） */
    private YamlG4Lexer.YamlLineView pushback;
    /** 当前文档内已定义的锚点（名称 → 解析结果） */
    private final Map<String, Object> anchors = new LinkedHashMap<>();

    /** 取当前行：优先虚拟行 */
    private YamlG4Lexer.YamlLineView peek() {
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
        pushback = new YamlG4Lexer.YamlLineView(newIndent, number, "", newText, null);
    }

    private YamlBlockParser(String text) {
        // 家族 G4 路线：DynamicLexer 加载 YamlLexer.g4 动态词法，缩进块语法手写
        YamlG4Lexer.YamlTokenStream stream = YamlG4Lexer.lex(text);
        this.rawLines = stream.rawLines;
        this.lines = new ArrayList<>(stream.lines.size());
        boolean inDocument = false;
        boolean documentSeen = false;
        for (YamlG4Lexer.YamlLineView view : stream.lines) {
            String trimmed = view.text == null ? "" : view.text.trim();
            if (!inDocument) {
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                if (view.indent == 0 && trimmed.equals("---")) {
                    inDocument = true;
                    documentSeen = true;
                    continue;
                }
                if (trimmed.startsWith("%")) {
                    continue;
                }
                inDocument = true;
                documentSeen = true;
            } else {
                if (view.indent == 0 && trimmed.equals("---")) {
                    // 单文档 parse 的多文档输入静默丢第二篇 = 数据丢失；响亮报错并指路 parseAll
                    throw new YamlParseException("输入包含多个 YAML 文档（第 " + view.number + " 行 ---）。"
                            + "单文档入口请先拆分，或改用 parseAll() 解析全部文档");
                }
                if (view.indent == 0 && trimmed.equals("...")) {
                    // "..." 文档结束标记，合法单文档收尾
                    break;
                }
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
            }
            this.lines.add(view);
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

    /**
     * 解析 YAML 文本中的全部文档（{@code ---} 分隔、{@code ...} 结束；无标记时视为单文档）。
     * 空文档 / 纯注释文档不产生元素。
     *
     * @param text YAML 文本
     * @return 每个文档的解析结果（YamlMap / YamlArray / 标量），顺序与原文一致
     */
    public static List<Object> parseAllDocuments(String text) {
        if (text == null) {
            return new ArrayList<>();
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] raws = normalized.split("\n", -1);
        List<String> docs = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean hasContent = false;
        for (String line : raws) {
            String trimmed = line.trim();
            boolean unindented = line.equals(trimmed);
            if (unindented && trimmed.equals("---")) {
                if (hasContent) {
                    docs.add(cur.toString());
                    cur.setLength(0);
                    hasContent = false;
                }
                continue;
            }
            if (unindented && trimmed.equals("...")) {
                if (hasContent) {
                    docs.add(cur.toString());
                    cur.setLength(0);
                    hasContent = false;
                }
                continue;
            }
            cur.append(line).append('\n');
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                hasContent = true;
            }
        }
        if (hasContent) {
            docs.add(cur.toString());
        }
        List<Object> result = new ArrayList<>(docs.size());
        for (String doc : docs) {
            result.add(parseDocument(doc));
        }
        return result;
    }

    private Object parseRoot() {
        skipBlank();
        if (idx >= lines.size()) {
            return null;
        }
        YamlG4Lexer.YamlLineView first = peek();
        if (first.indent > 0) {
            throw new YamlParseException("首行不应有缩进（第 " + first.number + " 行）");
        }
        if (isSeqItem(first.text)) {
            return parseSequence(0);
        }
        if (splitKey(first) != null) {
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
        YamlG4Lexer.YamlLineView line = peek();
        if (line.indent <= parentIndent) {
            return null;
        }
        if (isSeqItem(line.text)) {
            return parseSequence(line.indent);
        }
        if (splitKey(line) != null) {
            return parseMapping(line.indent);
        }
        advance();
        return parseInlineValueWithContinuation(line.text, line.indent, line.number);
    }

    private Object parseMapping(int indent) {
        YamlMap map = new YamlMap();
        while (true) {
            skipBlank();
            if (idx >= lines.size()) {
                break;
            }
            YamlG4Lexer.YamlLineView line = peek();
            if (line.indent < indent) {
                break;
            }
            if (line.indent > indent) {
                throw new YamlParseException("映射缩进不一致（第 " + line.number + " 行）：期望 "
                        + indent + " 列，实际 " + line.indent + " 列");
            }
            String[] kv = splitKey(line);
            if (kv == null) {
                throw new YamlParseException("映射行缺少 key（第 " + line.number + " 行）: " + line.text);
            }
            advance();
            Object key = parseKey(kv[0], line.number);
            if (key == null) {
                throw new YamlParseException("映射 key 不能为 null（第 " + line.number + " 行）");
            }
            String keyText = key.toString();
            Object value;
            if (kv[1].isEmpty()) {
                value = parseChildOrAfterKey(indent, line.number);
            } else if (isAnchorOnly(kv[1])) {
                String anchorName = anchorName(kv[1], line.number);
                value = parseChildOrAfterKey(indent, line.number);
                anchors.put(anchorName, value);
            } else {
                value = parseInlineValueWithContinuation(kv[1], indent, line.number);
            }
            if ("<<".equals(keyText)) {
                mergeInto(map, value, line.number);
            } else {
                map.put(keyText, value);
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
        YamlG4Lexer.YamlLineView next = peek();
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
            YamlG4Lexer.YamlLineView line = peek();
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
            if (hasKVSplit(rest)) {
                replaceCurrentWith(contentCol, rest, line.number);
                array.add(parseMapping(contentCol));
                continue;
            }
            if (isAnchorOnly(rest)) {
                advance();
                String anchorName = anchorName(rest, line.number);
                Object value = parseNode(indent);
                anchors.put(anchorName, value);
                array.add(value);
                continue;
            }
            advance();
            array.add(parseInlineValueWithContinuation(rest, indent, line.number));
        }
        return array;
    }

    /**
     * 解析行内值，并支持多行 plain 标量折叠 / 多行流式集合跨行拼接。
     * 调用前当前行已 advance，idx 指向下一行。
     */
    private Object parseInlineValueWithContinuation(String rest, int parentIndent, int lineNo) {
        if (!rest.isEmpty()) {
            char c = rest.charAt(0);
            if (c == '{' || c == '[') {
                return parseFlowMultiline(rest, parentIndent, lineNo);
            }
            if (isPlainScalarStart(c)) {
                return parsePlainScalar(rest, parentIndent);
            }
        }
        return parseInlineValue(rest, parentIndent, lineNo);
    }

    private static boolean isPlainScalarStart(char c) {
        return c != '\'' && c != '"' && c != '|' && c != '>' && c != '{' && c != '['
                && c != '&' && c != '*' && c != '!';
    }

    /** 多行 plain 标量：后续缩进更深、非结构项的文本行按空格折叠。 */
    private Object parsePlainScalar(String first, int parentIndent) {
        StringBuilder sb = new StringBuilder(first);
        while (idx < lines.size()) {
            YamlG4Lexer.YamlLineView next = lines.get(idx);
            if (next.indent <= parentIndent) {
                break;
            }
            if (next.text == null || next.text.isEmpty() || isSeqItem(next.text) || splitKey(next) != null) {
                break;
            }
            sb.append(' ').append(next.text);
            idx++;
        }
        return YamlScalar.parse(sb.toString());
    }

    /** 多行流式集合：括号未闭合时把后续更深缩进行的文本拼进来再整体解析。 */
    private Object parseFlowMultiline(String first, int parentIndent, int lineNo) {
        StringBuilder sb = new StringBuilder(first);
        while (!flowBalanced(sb)) {
            if (idx >= lines.size()) {
                throw new YamlParseException("行内集合未闭合（第 " + lineNo + " 行）: " + first);
            }
            YamlG4Lexer.YamlLineView next = lines.get(idx);
            if (next.indent < parentIndent) {
                throw new YamlParseException("行内集合未闭合（第 " + lineNo + " 行）: " + first);
            }
            sb.append(' ').append(next.text);
            idx++;
        }
        return parseFlow(sb.toString(), lineNo);
    }

    private static boolean flowBalanced(CharSequence s) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (quote == '\'' && c == '\'') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '\'') {
                        i++;
                    } else {
                        quote = 0;
                    }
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
            }
        }
        return depth <= 0 && quote == 0;
    }

    private Object parseInlineValue(String rest, int parentIndent, int lineNo) {
        char c = rest.charAt(0);
        if (c == '!') {
            return parseTagged(rest, parentIndent, lineNo);
        }
        if (c == '|' || c == '>') {
            return parseBlockScalar(rest, parentIndent, lineNo);
        }
        if (c == '{' || c == '[') {
            return parseFlow(rest, lineNo);
        }
        if (c == '&') {
            int end = anchorNameEnd(rest, 1);
            if (end == 1) {
                throw new YamlParseException("锚点缺少名称（第 " + lineNo + " 行）: " + rest);
            }
            String name = rest.substring(1, end);
            String remainder = rest.substring(end).trim();
            Object value = remainder.isEmpty()
                    ? parseNode(parentIndent)
                    : parseInlineValue(remainder, parentIndent, lineNo);
            anchors.put(name, value);
            return value;
        }
        if (c == '*') {
            int end = anchorNameEnd(rest, 1);
            if (end == 1) {
                throw new YamlParseException("别名缺少名称（第 " + lineNo + " 行）: " + rest);
            }
            String name = rest.substring(1, end);
            if (!rest.substring(end).trim().isEmpty()) {
                throw new YamlParseException("别名后存在多余内容（第 " + lineNo + " 行）: " + rest);
            }
            if (!anchors.containsKey(name)) {
                throw new YamlParseException("未定义的 YAML 别名（第 " + lineNo + " 行）: *" + name);
            }
            return anchors.get(name);
        }
        return YamlScalar.parse(rest);
    }

    /** 解析类型标签：!!str/!!int/!!float/!!bool/!!null/!!seq/!!map 强转，自定义 !tag 透传底层值。 */
    private Object parseTagged(String rest, int parentIndent, int lineNo) {
        int end = tagNameEnd(rest);
        String tag = rest.substring(0, end);
        String remainder = rest.substring(end).trim();
        Object value;
        if (remainder.isEmpty()) {
            value = parseNode(parentIndent);
        } else if (remainder.charAt(0) == '&' || remainder.charAt(0) == '*') {
            value = parseInlineValue(remainder, parentIndent, lineNo);
        } else {
            value = parseInlineValueWithContinuation(remainder, parentIndent, lineNo);
        }
        return applyTag(tag, value, lineNo);
    }

    private static int tagNameEnd(String s) {
        int i = 1;
        if (s.startsWith("!<")) {
            int close = s.indexOf('>', 2);
            return close < 0 ? s.length() : close + 1;
        }
        while (i < s.length()) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == ',' || c == '[' || c == ']' || c == '{' || c == '}') {
                break;
            }
            i++;
        }
        return i;
    }

    private static Object parseKey(String raw, int lineNo) {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("!")) {
            int end = tagNameEnd(text);
            if (end < text.length()) {
                String tag = text.substring(0, end);
                Object value = YamlScalar.parse(text.substring(end).trim());
                return applyTag(tag, value, lineNo);
            }
        }
        return YamlScalar.parse(text);
    }

    @SuppressWarnings("unchecked")
    private static Object applyTag(String tag, Object value, int lineNo) {
        String norm = normalizeTag(tag);
        switch (norm) {
            case "str":
                return value == null ? "" : String.valueOf(value);
            case "int":
                if (value instanceof Integer || value instanceof Long) {
                    return value;
                }
                Number i = parseTaggedInt(String.valueOf(value));
                if (i == null) {
                    throw new YamlParseException("!!int 标量不合法（第 " + lineNo + " 行）: " + value);
                }
                return i;
            case "float":
                if (value instanceof Number n && !(value instanceof Double)) {
                    return n.doubleValue();
                }
                if (value instanceof Double) {
                    return value;
                }
                Double d = parseTaggedFloat(String.valueOf(value));
                if (d == null) {
                    throw new YamlParseException("!!float 标量不合法（第 " + lineNo + " 行）: " + value);
                }
                return d;
            case "bool":
                if (value instanceof Boolean) {
                    return value;
                }
                String b = String.valueOf(value);
                if ("true".equals(b) || "True".equals(b) || "TRUE".equals(b)) {
                    return Boolean.TRUE;
                }
                if ("false".equals(b) || "False".equals(b) || "FALSE".equals(b)) {
                    return Boolean.FALSE;
                }
                throw new YamlParseException("!!bool 标量不合法（第 " + lineNo + " 行）: " + value);
            case "null":
                return null;
            case "seq":
                if (value instanceof List) {
                    return value;
                }
                throw new YamlParseException("!!seq 需要序列（第 " + lineNo + " 行）: " + value);
            case "map":
                if (value instanceof Map) {
                    return value;
                }
                throw new YamlParseException("!!map 需要映射（第 " + lineNo + " 行）: " + value);
            default:
                return value;
        }
    }

    private static String normalizeTag(String tag) {
        String t = tag;
        if (t.startsWith("!<") && t.endsWith(">")) {
            t = t.substring(2, t.length() - 1);
            int idx = t.lastIndexOf(':');
            if (t.startsWith("tag:yaml.org,2002:")) {
                return t.substring("tag:yaml.org,2002:".length());
            }
            return idx >= 0 ? t.substring(idx + 1) : t;
        }
        if (t.startsWith("!!")) {
            return t.substring(2);
        }
        if (t.startsWith("!")) {
            return t.substring(1);
        }
        return t;
    }

    private static Number parseTaggedInt(String s) {
        String t = s.trim();
        if (t.startsWith("0x") || t.startsWith("0X")) {
            try {
                return Integer.decode(t);
            } catch (NumberFormatException e) {
                try {
                    return Long.decode(t);
                } catch (NumberFormatException e2) {
                    return null;
                }
            }
        }
        if (t.matches("[+-]?\\d+")) {
            try {
                return Integer.valueOf(t);
            } catch (NumberFormatException e) {
                try {
                    return Long.valueOf(t);
                } catch (NumberFormatException e2) {
                    return null;
                }
            }
        }
        return null;
    }

    private static Double parseTaggedFloat(String s) {
        String t = s.trim();
        if (".inf".equals(t) || ".Inf".equals(t) || ".INF".equals(t)) {
            return Double.POSITIVE_INFINITY;
        }
        if ("-.inf".equals(t) || "-.Inf".equals(t) || "-.INF".equals(t)) {
            return Double.NEGATIVE_INFINITY;
        }
        if (".nan".equals(t) || ".NaN".equals(t) || ".NAN".equals(t)) {
            return Double.NaN;
        }
        try {
            return Double.valueOf(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 块标量（| / > + chomping + 可选显式缩进）。原始行扫描以保留空行与 # 内容。
     * 调用时 idx 已指向 header 的下一逻辑行，lineNo 为 header 所在物理行号（1 基）。
     */
    private Object parseBlockScalar(String header, int parentIndent, int lineNo) {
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
        int startRaw = lineNo; // 0-based index of next physical line
        int blockIndent = explicitIndent != null ? parentIndent + explicitIndent : -1;
        if (blockIndent < 0) {
            for (int r = startRaw; r < rawLines.length; r++) {
                String raw = rawLines[r];
                if (raw.trim().isEmpty()) {
                    continue;
                }
                int ind = leadingIndent(raw);
                if (ind <= parentIndent) {
                    break;
                }
                blockIndent = ind;
                break;
            }
        }
        List<String> body = new ArrayList<>();
        int lastConsumed = lineNo - 1;
        if (blockIndent > parentIndent) {
            for (int r = startRaw; r < rawLines.length; r++) {
                String raw = rawLines[r];
                if (raw.trim().isEmpty()) {
                    body.add("");
                    lastConsumed = r;
                    continue;
                }
                int ind = leadingIndent(raw);
                if (ind < blockIndent) {
                    break;
                }
                body.add(raw.length() > blockIndent ? raw.substring(blockIndent) : "");
                lastConsumed = r;
            }
        }
        int lastLineNo = lastConsumed + 1;
        while (pushback == null && idx < lines.size() && lines.get(idx).number <= lastLineNo) {
            idx++;
        }
        return assembleBlockScalar(body, folded, chomp);
    }

    private static int leadingIndent(String raw) {
        int i = 0;
        while (i < raw.length() && (raw.charAt(i) == ' ' || raw.charAt(i) == '\t')) {
            i++;
        }
        return i;
    }

    private static String assembleBlockScalar(List<String> body, boolean folded, char chomp) {
        int trailingBlanks = 0;
        while (!body.isEmpty() && body.get(body.size() - 1).isEmpty()) {
            body.remove(body.size() - 1);
            trailingBlanks++;
        }
        if (body.isEmpty()) {
            if (chomp == '+' && trailingBlanks > 0) {
                StringBuilder only = new StringBuilder();
                for (int i = 0; i < trailingBlanks; i++) {
                    only.append('\n');
                }
                return only.toString();
            }
            return "";
        }
        StringBuilder out = new StringBuilder();
        if (folded) {
            for (int i = 0; i < body.size(); i++) {
                String line = body.get(i);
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
        if (chomp == '+') {
            for (int i = 0; i < trailingBlanks; i++) {
                out.append('\n');
            }
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- 行内流集合

    private Object parseFlow(String s, int lineNo) {
        FlowReader reader = new FlowReader(s, lineNo, anchors);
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
        private final Map<String, Object> anchors;
        private int pos;

        FlowReader(String s, int lineNo, Map<String, Object> anchors) {
            this.s = s;
            this.lineNo = lineNo;
            this.anchors = anchors;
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
            if (c == '*') {
                pos++;
                String name = readAnchorName();
                if (name.isEmpty()) {
                    throw new YamlParseException("别名缺少名称（第 " + lineNo + " 行）");
                }
                if (!anchors.containsKey(name)) {
                    throw new YamlParseException("未定义的 YAML 别名（第 " + lineNo + " 行）: *" + name);
                }
                return anchors.get(name);
            }
            if (c == '!') {
                int tagStart = pos;
                pos++;
                while (!atEnd()) {
                    char ch = s.charAt(pos);
                    if (Character.isWhitespace(ch) || ch == ',' || ch == ']' || ch == '}'
                            || ch == '[' || ch == '{') {
                        break;
                    }
                    pos++;
                }
                String tag = s.substring(tagStart, pos);
                skipWs();
                if (atEnd() || s.charAt(pos) == ',' || s.charAt(pos) == ']' || s.charAt(pos) == '}') {
                    return applyTag(tag, null, lineNo);
                }
                return applyTag(tag, readValue(), lineNo);
            }
            if (c == '&') {
                pos++;
                String name = readAnchorName();
                if (name.isEmpty()) {
                    throw new YamlParseException("锚点缺少名称（第 " + lineNo + " 行）");
                }
                skipWs();
                if (atEnd() || s.charAt(pos) == ',' || s.charAt(pos) == '}' || s.charAt(pos) == ']') {
                    throw new YamlParseException("锚点缺少值（第 " + lineNo + " 行）: &" + name);
                }
                Object value = readValue();
                anchors.put(name, value);
                return value;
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
                String keyText = key == null ? "null" : key.toString();
                if ("<<".equals(keyText)) {
                    mergeInto(map, value, lineNo);
                } else {
                    map.put(keyText, value);
                }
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

        private String readAnchorName() {
            int start = pos;
            while (!atEnd()) {
                char ch = s.charAt(pos);
                if (Character.isWhitespace(ch) || ch == ',' || ch == '[' || ch == ']'
                        || ch == '{' || ch == '}' || ch == ':') {
                    break;
                }
                pos++;
            }
            return s.substring(start, pos);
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

    /** 锚点/别名名称终止位置：空白或行内集合指示符 */
    private static int anchorNameEnd(String s, int from) {
        int i = from;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == ',' || c == '[' || c == ']'
                    || c == '{' || c == '}' || c == ':') {
                break;
            }
            i++;
        }
        return i;
    }

    private static boolean isAnchorOnly(String rest) {
        return rest.startsWith("&") && anchorNameEnd(rest, 1) == rest.length();
    }

    private static String anchorName(String rest, int lineNo) {
        int end = anchorNameEnd(rest, 1);
        if (end == 1) {
            throw new YamlParseException("锚点缺少名称（第 " + lineNo + " 行）: " + rest);
        }
        return rest.substring(1, end);
    }

    /** 合并键 <<：源可为映射或映射列表；不覆盖目标中已存在的显式键，先列出的源优先。 */
    private static void mergeInto(YamlMap target, Object value, int lineNo) {
        if (value instanceof Map<?, ?> source) {
            for (Map.Entry<?, ?> entry : source.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (!target.containsKey(key)) {
                    target.put(key, entry.getValue());
                }
            }
            return;
        }
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?>)) {
                    throw new YamlParseException("合并键 << 的列表元素必须为映射（第 " + lineNo + " 行）");
                }
                mergeInto(target, item, lineNo);
            }
            return;
        }
        throw new YamlParseException("合并键 << 的值必须为映射或映射列表（第 " + lineNo + " 行）: " + value);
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

    /** 行内容按「首个 KV 分隔冒号 token」拆 key 与 value（冒号后须空白/行尾）；无 key 返回 null */
    private static String[] splitKey(YamlG4Lexer.YamlLineView line) {
        if (line.tokens == null || line.tokens.isEmpty()) {
            // 虚拟行（序列项内嵌映射首行）无 token：字符级判定
            return splitKeyText(line.text);
        }
        for (com.zifang.util.dsl.token.Token token : line.tokens) {
            if (!"Colon".equals(token.getTokenName())) {
                continue;
            }
            int at = token.getColumn() - 1 - line.indent;
            if (at < 0 || at >= line.text.length() || line.text.charAt(at) != ':') {
                continue;
            }
            boolean terminator = at == line.text.length() - 1
                    || line.text.charAt(at + 1) == ' ' || line.text.charAt(at + 1) == '\t';
            if (!terminator) {
                continue;
            }
            return new String[]{line.text.substring(0, at).trim(), line.text.substring(at + 1).trim()};
        }
        return null;
    }

    /** 字符级 KV 拆分（引号感知），虚拟行兜底 */
    private static String[] splitKeyText(String text) {
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (quote == '\'' && c == '\'') {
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
            } else if (c == ':' && (i == text.length() - 1 || text.charAt(i + 1) == ' ')) {
                return new String[]{text.substring(0, i).trim(), text.substring(i + 1).trim()};
            }
        }
        return null;
    }

    /** 虚拟行（无 token）的 KV 判定：存在「: 后空白/行尾」分隔 */
    private static boolean hasKVSplit(String text) {
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (quote == '\'' && c == '\'') {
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
            } else if (c == ':' && (i == text.length() - 1 || text.charAt(i + 1) == ' ')) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSeqItem(String text) {
        return text != null && (text.equals("-") || text.startsWith("- "));
    }

}
