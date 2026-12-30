package com.zifang.util.parser.proto;

import com.zifang.util.dsl.g4.DynamicLexer;
import com.zifang.util.dsl.token.Token;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 基于 G4 DSL 的 Proto3 解析器。
 * <p>
 * 使用 DynamicLexer 加载 ProtoLexer.g4 做词法分析，
 * 词法层完全由 G4 grammar 动态驱动，token 流由 Java 代码组装为 ProtoDocument。
 * <p>
 * 支持 proto3 常见语法：syntax、package、import（含 public/weak）、顶层/消息内 option、
 * message（含 nested message/enum）、字段（repeated/optional/required、标量与限定类型、
 * map&lt;k,v&gt;、字段选项）、oneof（内部字段归入所属 message）、reserved/extensions（跳过）、
 * enum（含枚举 option/reserved 与字段选项）、service、rpc（含 stream 与限定类型、
 * 方法选项块）。顶层 enum 沿用 {@link ProtoParser} 的模型约定，包装为名为
 * {@code <EnumName>_enum_wrapper} 的 message 放入 {@link ProtoDocument#getMessages()}。
 */
public class ProtoG4Parser {

    public static final String LEXER_G4 = "ProtoLexer.g4";

    /**
     * 解析 Proto 字符串。
     */
    public ProtoDocument parse(String content) {
        return parse(new StringReader(content == null ? "" : content));
    }

    /**
     * 解析 Proto Reader。
     */
    public ProtoDocument parse(Reader reader) {
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) != -1) {
                sb.append(buf, 0, n);
            }
            return parseString(sb.toString());
        } catch (IOException e) {
            throw new ProtoException("读取 Proto 失败", e);
        }
    }

    private ProtoDocument parseString(String content) {
        ProtoDocument doc = new ProtoDocument();
        if (content == null || content.trim().isEmpty()) return doc;

        try {
            String lexerG4 = loadG4(LEXER_G4);
            DynamicLexer lexer = new DynamicLexer();
            lexer.loadG4(lexerG4);
            lexer.setInput(content);
            List<Token> tokens = lexer.tokenize();
            Cursor cursor = new Cursor(tokens);
            parseTopLevel(cursor, doc);
            return doc;
        } catch (ProtoException e) {
            throw e;
        } catch (Exception e) {
            throw new ProtoException("G4 Proto解析失败: " + e.getMessage(), e);
        }
    }

    // ==================== G4 加载 ====================

    private String loadG4(String name) {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(name)) {
            if (is == null) throw new ProtoException("G4文件未找到: " + name);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = is.read(chunk)) != -1) {
                buffer.write(chunk, 0, n);
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } catch (ProtoException e) {
            throw e;
        } catch (Exception e) {
            throw new ProtoException("读取G4文件失败: " + name, e);
        }
    }

    // ==================== Token 游标 ====================

    private static final class Cursor {
        private final List<Token> tokens;
        private int pos;

        Cursor(List<Token> tokens) {
            this.tokens = tokens;
        }

        boolean eof() {
            return pos >= tokens.size() || "EOF".equals(tokens.get(pos).getTokenName());
        }

        Token peek() {
            return peek(0);
        }

        Token peek(int offset) {
            int i = pos + offset;
            return i >= 0 && i < tokens.size() ? tokens.get(i) : null;
        }

        String name() {
            Token t = peek();
            return t == null ? "EOF" : t.getTokenName();
        }

        String text() {
            Token t = peek();
            return t == null ? "" : t.getText();
        }

        Token next() {
            if (pos >= tokens.size()) return null;
            return tokens.get(pos++);
        }

        boolean is(String tokenName) {
            return tokenName.equals(name());
        }

        boolean match(String tokenName) {
            if (is(tokenName)) {
                pos++;
                return true;
            }
            return false;
        }

        boolean isWord(String word) {
            return is("IDENTIFIER") && word.equals(text());
        }

        boolean matchWord(String word) {
            if (isWord(word)) {
                pos++;
                return true;
            }
            return false;
        }

        boolean nextIs(String tokenName) {
            Token t = peek(1);
            return t != null && tokenName.equals(t.getTokenName());
        }
    }

    // ==================== 顶层声明 ====================

    private void parseTopLevel(Cursor c, ProtoDocument doc) {
        while (!c.eof()) {
            int start = c.pos;
            String name = c.name();
            if ("SYNTAX".equals(name)) {
                parseSyntax(c, doc);
            } else if ("PACKAGE".equals(name)) {
                parsePackage(c, doc);
            } else if ("IMPORT".equals(name)) {
                parseImport(c, doc);
            } else if ("MESSAGE".equals(name)) {
                ProtoMessage message = parseMessage(c);
                if (message != null) doc.addMessage(message);
            } else if ("ENUM".equals(name)) {
                ProtoEnum protoEnum = parseEnum(c);
                if (protoEnum != null) {
                    ProtoMessage wrapper = new ProtoMessage(protoEnum.getName() + "_enum_wrapper");
                    wrapper.addEnum(protoEnum);
                    doc.addMessage(wrapper);
                }
            } else if ("SERVICE".equals(name)) {
                ProtoService service = parseService(c);
                if (service != null) doc.addService(service);
            } else if ("SEMI".equals(name)) {
                c.next();
            } else if (c.isWord("option") || c.isWord("edition") || c.isWord("reserved")) {
                skipStatement(c);
            } else {
                skipStatement(c);
            }
            if (c.pos == start) c.next();
        }
    }

    private void parseSyntax(Cursor c, ProtoDocument doc) {
        c.match("SYNTAX");
        c.match("EQUALS");
        if (c.is("STRING_LITERAL")) {
            doc.setSyntax(unquote(c.next().getText()));
        }
        if (!c.match("SEMI")) skipStatement(c);
    }

    private void parsePackage(Cursor c, ProtoDocument doc) {
        c.match("PACKAGE");
        StringBuilder sb = new StringBuilder();
        while (!c.eof() && !c.is("SEMI")) {
            String tn = c.name();
            if ("IDENTIFIER".equals(tn)) {
                sb.append(c.next().getText());
            } else if ("DOT".equals(tn)) {
                sb.append('.');
                c.next();
            } else {
                c.next();
            }
        }
        if (sb.length() > 0) doc.setPackageName(sb.toString());
        if (!c.match("SEMI")) {
            // 容错：已到 EOF 或遇到其他 token 时直接返回
        }
    }

    private void parseImport(Cursor c, ProtoDocument doc) {
        c.match("IMPORT");
        if (c.is("PUBLIC") || c.is("WEAK")) c.next();
        while (!c.eof() && !c.is("SEMI")) {
            if (c.is("STRING_LITERAL")) {
                doc.addImport(unquote(c.next().getText()));
            } else {
                c.next();
            }
        }
        c.match("SEMI");
    }

    private ProtoMessage parseMessage(Cursor c) {
        if (!c.match("MESSAGE")) return null;
        if (!c.is("IDENTIFIER")) return null;
        ProtoMessage message = new ProtoMessage(c.next().getText());
        if (!c.match("LBRACE")) return message;
        parseMessageBody(c, message);
        c.match("RBRACE");
        return message;
    }

    private void parseMessageBody(Cursor c, ProtoMessage message) {
        while (!c.eof() && !c.is("RBRACE")) {
            int start = c.pos;
            String tn = c.name();
            if ("SEMI".equals(tn)) {
                c.next();
            } else if ("MESSAGE".equals(tn)) {
                ProtoMessage nested = parseMessage(c);
                if (nested != null) message.addMessage(nested);
            } else if ("ENUM".equals(tn)) {
                ProtoEnum nestedEnum = parseEnum(c);
                if (nestedEnum != null) message.addEnum(nestedEnum);
            } else if (c.isWord("option") || c.isWord("reserved") || c.isWord("extensions")) {
                skipStatement(c);
            } else if (c.isWord("oneof")) {
                parseOneof(c, message);
            } else if (isFieldStart(c)) {
                parseField(c, message);
            } else {
                // 未知声明（如 proto2 group 头部等）按语句跳过
                if ("RBRACE".equals(tn)) break;
                if ("LBRACE".equals(tn)) skipBlock(c);
                else skipStatement(c);
            }
            if (c.pos == start) c.next();
        }
    }

    private void parseOneof(Cursor c, ProtoMessage message) {
        c.matchWord("oneof");
        if (c.is("IDENTIFIER")) c.next(); // oneof 名称
        if (!c.match("LBRACE")) {
            skipStatement(c);
            return;
        }
        while (!c.eof() && !c.is("RBRACE")) {
            int start = c.pos;
            if (c.is("SEMI")) {
                c.next();
            } else if (c.isWord("option")) {
                skipStatement(c);
            } else if (isFieldStart(c)) {
                parseField(c, message);
            } else if (c.is("LBRACE")) {
                skipBlock(c);
            } else {
                skipStatement(c);
            }
            if (c.pos == start) c.next();
        }
        c.match("RBRACE");
    }

    private boolean isFieldStart(Cursor c) {
        String tn = c.name();
        return "REPEATED".equals(tn) || "OPTIONAL".equals(tn) || "REQUIRED".equals(tn)
                || "IDENTIFIER".equals(tn) || "DOT".equals(tn);
    }

    private void parseField(Cursor c, ProtoMessage message) {
        boolean repeated = false;
        if (c.match("REPEATED")) {
            repeated = true;
        } else if (c.is("OPTIONAL") || c.is("REQUIRED")) {
            c.next();
        }

        String type;
        if (c.isWord("map") && c.nextIs("LT")) {
            type = parseMapType(c);
        } else {
            type = parseTypeName(c);
        }
        if (type == null || type.isEmpty() || !c.is("IDENTIFIER")) {
            skipStatement(c);
            return;
        }
        String fieldName = c.next().getText();
        if (!c.match("EQUALS")) {
            skipStatement(c);
            return;
        }
        if (!c.is("INT_LITERAL")) {
            skipStatement(c);
            return;
        }
        int tag;
        try {
            tag = Integer.parseInt(c.next().getText());
        } catch (NumberFormatException e) {
            skipStatement(c);
            return;
        }
        if (c.is("LBRACKET")) {
            skipBalanced(c, "LBRACKET", "RBRACKET");
        }
        if (!c.match("SEMI")) {
            skipStatement(c);
        }
        message.addField(new ProtoField(type, fieldName, tag, repeated));
    }

    private String parseMapType(Cursor c) {
        c.matchWord("map");
        if (!c.match("LT")) {
            return "map";
        }
        String keyType = parseTypeName(c);
        if (!c.match("COMMA")) {
            skipUntil(c, "GT");
            c.match("GT");
            return "map";
        }
        String valueType = parseTypeName(c);
        if (!c.match("GT")) {
            skipUntil(c, "GT");
            c.match("GT");
        }
        if (keyType == null || valueType == null) {
            return "map";
        }
        return "map<" + keyType + ", " + valueType + ">";
    }

    /** 解析类型名：可选前导点 + 标识符（.标识符）*。 */
    private String parseTypeName(Cursor c) {
        StringBuilder sb = new StringBuilder();
        if (c.match("DOT")) {
            sb.append('.');
        }
        if (!c.is("IDENTIFIER")) {
            return sb.length() == 0 ? null : sb.toString();
        }
        sb.append(c.next().getText());
        while (c.is("DOT") && c.peek(1) != null && "IDENTIFIER".equals(c.peek(1).getTokenName())) {
            c.next(); // dot
            sb.append('.').append(c.next().getText());
        }
        return sb.toString();
    }

    private ProtoEnum parseEnum(Cursor c) {
        if (!c.match("ENUM")) return null;
        if (!c.is("IDENTIFIER")) return null;
        ProtoEnum protoEnum = new ProtoEnum(c.next().getText());
        if (!c.match("LBRACE")) return protoEnum;
        while (!c.eof() && !c.is("RBRACE")) {
            int start = c.pos;
            String tn = c.name();
            if ("SEMI".equals(tn)) {
                c.next();
            } else if (c.isWord("option") || c.isWord("reserved")) {
                skipStatement(c);
            } else if ("IDENTIFIER".equals(tn)) {
                String valueName = c.next().getText();
                if (c.match("EQUALS") && c.is("INT_LITERAL")) {
                    int value;
                    try {
                        value = Integer.parseInt(c.next().getText());
                    } catch (NumberFormatException e) {
                        skipStatement(c);
                        continue;
                    }
                    if (c.is("LBRACKET")) {
                        skipBalanced(c, "LBRACKET", "RBRACKET");
                    }
                    if (!c.match("SEMI")) {
                        skipStatement(c);
                    }
                    protoEnum.addValue(valueName, value);
                } else {
                    skipStatement(c);
                }
            } else if ("LBRACE".equals(tn)) {
                skipBlock(c);
            } else {
                skipStatement(c);
            }
            if (c.pos == start) c.next();
        }
        c.match("RBRACE");
        return protoEnum;
    }

    private ProtoService parseService(Cursor c) {
        if (!c.match("SERVICE")) return null;
        if (!c.is("IDENTIFIER")) return null;
        ProtoService service = new ProtoService(c.next().getText());
        if (!c.match("LBRACE")) return service;
        while (!c.eof() && !c.is("RBRACE")) {
            int start = c.pos;
            if ("SEMI".equals(c.name())) {
                c.next();
            } else if (c.is("RPC")) {
                parseRpc(c, service);
            } else if (c.isWord("option")) {
                skipStatement(c);
            } else if (c.is("LBRACE")) {
                skipBlock(c);
            } else {
                skipStatement(c);
            }
            if (c.pos == start) c.next();
        }
        c.match("RBRACE");
        return service;
    }

    private void parseRpc(Cursor c, ProtoService service) {
        c.match("RPC");
        if (!c.is("IDENTIFIER")) {
            skipStatement(c);
            return;
        }
        String rpcName = c.next().getText();
        if (!c.match("LPAREN")) {
            skipStatement(c);
            return;
        }
        if (c.is("STREAM")) c.next();
        String inputType = parseTypeName(c);
        if (!c.match("RPAREN")) {
            skipStatement(c);
            return;
        }
        if (!c.match("RETURNS")) {
            skipStatement(c);
            return;
        }
        if (!c.match("LPAREN")) {
            skipStatement(c);
            return;
        }
        if (c.is("STREAM")) c.next();
        String outputType = parseTypeName(c);
        if (!c.match("RPAREN")) {
            skipStatement(c);
            return;
        }
        if (inputType == null || outputType == null || inputType.isEmpty() || outputType.isEmpty()) {
            skipStatement(c);
            return;
        }
        service.addRpc(new ProtoRpc(rpcName, inputType, outputType));
        if (c.is("LBRACE")) {
            skipBlock(c);
        } else {
            c.match("SEMI");
        }
    }

    // ==================== 跳读工具 ====================

    /** 跳过一个顶层/块内声明直到同层分号；遇到块结束符时不消费。 */
    private void skipStatement(Cursor c) {
        int paren = 0;
        int bracket = 0;
        int brace = 0;
        while (!c.eof()) {
            String n = c.name();
            if ("SEMI".equals(n) && paren == 0 && bracket == 0 && brace == 0) {
                c.next();
                return;
            }
            if ("RBRACE".equals(n) && brace == 0) {
                return;
            }
            if ("LPAREN".equals(n)) {
                paren++;
            } else if ("RPAREN".equals(n) && paren > 0) {
                paren--;
            } else if ("LBRACKET".equals(n)) {
                bracket++;
            } else if ("RBRACKET".equals(n) && bracket > 0) {
                bracket--;
            } else if ("LBRACE".equals(n)) {
                brace++;
            } else if ("RBRACE".equals(n) && brace > 0) {
                brace--;
            }
            c.next();
        }
    }

    /** 跳过平衡括号对（含嵌套与内部任意 token）。 */
    private void skipBalanced(Cursor c, String open, String close) {
        if (!c.match(open)) return;
        int depth = 1;
        while (!c.eof() && depth > 0) {
            if (c.match(open)) {
                depth++;
            } else if (c.match(close)) {
                depth--;
            } else {
                c.next();
            }
        }
    }

    /** 跳过整个 { ... } 块（当前位于 LBRACE）。 */
    private void skipBlock(Cursor c) {
        skipBalanced(c, "LBRACE", "RBRACE");
    }

    /** 一直消费到指定 token 之前（不消费目标 token）。 */
    private void skipUntil(Cursor c, String tokenName) {
        while (!c.eof() && !c.is(tokenName) && !c.is("RBRACE") && !c.is("SEMI")) {
            c.next();
        }
    }

    private String unquote(String s) {
        if (s == null || s.length() < 2) return s;
        return s.substring(1, s.length() - 1);
    }
}
