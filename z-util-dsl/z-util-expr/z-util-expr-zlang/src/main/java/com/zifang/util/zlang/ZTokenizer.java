package com.zifang.util.zlang;

import com.zifang.util.zlang.token.ZToken;
import com.zifang.util.zlang.token.ZTokenType;

import java.util.ArrayList;
import java.util.List;

/**
 * ZScript 词法适配器：DynamicLexer（dsl-kernel）加载 ZlangLexer.g4 动态构建词法器，
 * 家族 G4 路线与 parser 家族一致。
 * <p>
 * 适配层职责：kernel Token → ZScript ZToken 映射、关键字判定（keywordOf）、
 * 字符串去引号与转义还原、花括号插值字符串片段化（lexer 只产原文整段）。
 * 块注释受 DynamicLexer 方言（无非贪婪）限制，由本适配器做引号感知预剥离。
 */
public class ZTokenizer {

    private static final String LEXER_G4 = "ZlangLexer.g4";
    private static volatile String cachedG4Text;

    private final String src;

    public ZTokenizer(String src) {
        this.src = src == null ? "" : src;
    }

    public java.util.List<ZToken> tokenize() {
        String clean = stripBlockComments(src);
        java.util.List<ZToken> tokens = new java.util.ArrayList<>();
        for (com.zifang.util.dsl.token.Token t : dynamicTokenize(clean)) {
            ZToken mapped = map(t);
            if (mapped != null) {
                tokens.add(mapped);
            }
        }
        tokens.add(new ZToken(ZTokenType.EOF, "", null, clean.isEmpty() ? 1 : clean.split("\n", -1).length));
        return tokens;
    }

    // ---------------------------------------------------------------- kernel 映射

    private static ZToken map(com.zifang.util.dsl.token.Token t) {
        switch (t.getTokenName()) {
            case "EQ":
                return sym(ZTokenType.EQ, t);
            case "NEQ":
                return sym(ZTokenType.NEQ, t);
            case "LTE":
                return sym(ZTokenType.LTE, t);
            case "GTE":
                return sym(ZTokenType.GTE, t);
            case "AND":
                return sym(ZTokenType.AND, t);
            case "OR":
                return sym(ZTokenType.OR, t);
            case "RANGE":
                return sym(ZTokenType.RANGE, t);
            case "ELVIS":
                return sym(ZTokenType.ELVIS, t);
            case "DOTQ":
                return sym(ZTokenType.DOTQ, t);
            case "ASSIGN":
                return sym(ZTokenType.ASSIGN, t);
            case "LT":
                return sym(ZTokenType.LT, t);
            case "GT":
                return sym(ZTokenType.GT, t);
            case "PLUS":
                return sym(ZTokenType.PLUS, t);
            case "MINUS":
                return sym(ZTokenType.MINUS, t);
            case "STAR":
                return sym(ZTokenType.STAR, t);
            case "SLASH":
                return sym(ZTokenType.SLASH, t);
            case "PERCENT":
                return sym(ZTokenType.PERCENT, t);
            case "NOT":
                return sym(ZTokenType.NOT, t);
            case "QUESTION":
                return sym(ZTokenType.QUESTION, t);
            case "COLON":
                return sym(ZTokenType.COLON, t);
            case "DOT":
                return sym(ZTokenType.DOT, t);
            case "COMMA":
                return sym(ZTokenType.COMMA, t);
            case "SEMICOLON":
                return sym(ZTokenType.SEMICOLON, t);
            case "LPAREN":
                return sym(ZTokenType.LPAREN, t);
            case "RPAREN":
                return sym(ZTokenType.RPAREN, t);
            case "LBRACKET":
                return sym(ZTokenType.LBRACKET, t);
            case "RBRACKET":
                return sym(ZTokenType.RBRACKET, t);
            case "LBRACE":
                return sym(ZTokenType.LBRACE, t);
            case "RBRACE":
                return sym(ZTokenType.RBRACE, t);
            case "NEWLINE":
                return new ZToken(ZTokenType.NEWLINE, "\\n", null, t.getLine());
            case "INT":
                return new ZToken(ZTokenType.INT, t.getText(), t.getText(), t.getLine());
            case "DOUBLE":
                return new ZToken(ZTokenType.DOUBLE, t.getText(), Double.valueOf(t.getText()), t.getLine());
            case "DqString":
                return mapDoubleQuoted(t);
            case "SqString":
                return new ZToken(ZTokenType.STRING, unquoteSq(t.getText()),
                        unquoteSq(t.getText()), t.getLine());
            case "IDENT": {
                String text = t.getText();
                ZTokenType keyword = keywordOf(text);
                return keyword != null
                        ? new ZToken(keyword, text, text, t.getLine())
                        : new ZToken(ZTokenType.IDENT, text, text, t.getLine());
            }
            default:
                // AnyChar（容错产物，如未配对符号）交由解析层报错语境；空白丢弃
                return null;
        }
    }

    private static ZToken sym(ZTokenType type, com.zifang.util.dsl.token.Token t) {
        return new ZToken(type, t.getText(), t.getText(), t.getLine());
    }

    /** 双引号串：含 { 即走插值片段化，否则普通 STRING */
    private static ZToken mapDoubleQuoted(com.zifang.util.dsl.token.Token t) {
        String raw = t.getText();
        String body = raw.substring(1, raw.length() - 1);
        if (!body.contains("{")) {
            String unescaped = unquoteDq(body, t.getLine());
            return new ZToken(ZTokenType.STRING, unescaped, unescaped, t.getLine());
        }
        java.util.List<Object> parts = new java.util.ArrayList<>();
        StringBuilder literal = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\') {
                if (i + 1 >= body.length()) {
                    throw new ZLangException("转义符悬空", t.getLine());
                }
                literal.append(escapeOf(body.charAt(++i), t.getLine()));
                continue;
            }
            if (c == '{') {
                if (i + 1 < body.length() && body.charAt(i + 1) == '{') {
                    i++;
                    literal.append('{');
                    continue;
                }
                if (literal.length() > 0) {
                    parts.add(literal.toString());
                    literal = new StringBuilder();
                }
                int depth = 1;
                int start = ++i;
                while (i < body.length() && depth > 0) {
                    char d = body.charAt(i);
                    if (d == '{') {
                        depth++;
                    } else if (d == '}') {
                        depth--;
                        if (depth == 0) {
                            break;
                        }
                    }
                    i++;
                }
                if (depth != 0) {
                    throw new ZLangException("插值表达式未闭合", t.getLine());
                }
                parts.add(new ZToken.InterpExpr(body.substring(start, i)));
                continue;
            }
            if (c == '}' && i + 1 < body.length() && body.charAt(i + 1) == '}') {
                i++;
                literal.append('}');
                continue;
            }
            literal.append(c);
        }
        if (literal.length() > 0) {
            parts.add(literal.toString());
        }
        return new ZToken(ZTokenType.INTERP_STRING, "", parts, t.getLine());
    }

    private static String unquoteSq(String raw) {
        return raw.substring(1, raw.length() - 1).replace("''", "'");
    }

    private static String unquoteDq(String body, int line) {
        StringBuilder out = new StringBuilder(body.length());
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c != '\\') {
                out.append(c);
            } else {
                if (i + 1 >= body.length()) {
                    throw new ZLangException("转义符悬空", line);
                }
                out.append(escapeOf(body.charAt(++i), line));
            }
        }
        return out.toString();
    }

    private static String escapeOf(char c, int line) {
        switch (c) {
            case 'n':
                return "\n";
            case 't':
                return "\t";
            case 'r':
                return "\r";
            case '0':
                return "\0";
            case 'u':
                // u 转义（4 位十六进制）由调用方处理完整序列；此处按字面
                return "u";
            default:
                return String.valueOf(c);
        }
    }

    private static ZTokenType keywordOf(String word) {
        switch (word) {
            case "if":
                return ZTokenType.KW_IF;
            case "elif":
                return ZTokenType.KW_ELIF;
            case "else":
                return ZTokenType.KW_ELSE;
            case "while":
                return ZTokenType.KW_WHILE;
            case "for":
                return ZTokenType.KW_FOR;
            case "in":
                return ZTokenType.KW_IN;
            case "fn":
                return ZTokenType.KW_FN;
            case "return":
                return ZTokenType.KW_RETURN;
            case "break":
                return ZTokenType.KW_BREAK;
            case "continue":
                return ZTokenType.KW_CONTINUE;
            case "true":
                return ZTokenType.KW_TRUE;
            case "false":
                return ZTokenType.KW_FALSE;
            case "null":
                return ZTokenType.KW_NULL;
            default:
                return null;
        }
    }

    // ---------------------------------------------------------------- 动态词法

    private static java.util.List<com.zifang.util.dsl.token.Token> dynamicTokenize(String text) {
        try {
            com.zifang.util.dsl.g4.DynamicLexer lexer = new com.zifang.util.dsl.g4.DynamicLexer();
            lexer.loadG4(getOrLoadG4Text());
            lexer.setInput(text);
            return lexer.tokenize();
        } catch (ZLangException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ZLangException("ZScript 词法错误: " + e.getMessage(), e);
        }
    }

    private static String getOrLoadG4Text() {
        String g4 = cachedG4Text;
        if (g4 != null) {
            return g4;
        }
        synchronized (ZTokenizer.class) {
            g4 = cachedG4Text;
            if (g4 == null) {
                try (java.io.InputStream is = ZTokenizer.class.getClassLoader().getResourceAsStream(LEXER_G4)) {
                    if (is == null) {
                        throw new ZLangException("G4 词法定义未找到: " + LEXER_G4);
                    }
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                    }
                    g4 = new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    throw new ZLangException("读取 " + LEXER_G4 + " 失败", e);
                }
                cachedG4Text = g4;
            }
        }
        return g4;
    }

    /** 引号感知地剥离块注释（DynamicLexer 方言无非贪婪，/*..*&#47; 不能在 g4 内表达） */
    private static String stripBlockComments(String src) {
        if (!src.contains("/*")) {
            return src;
        }
        StringBuilder out = new StringBuilder(src.length());
        char quote = 0;
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            if (quote != 0) {
                out.append(c);
                if (quote == '"' && c == '\\') {
                    if (i + 1 < src.length()) {
                        out.append(src.charAt(++i));
                    }
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
                out.append(c);
                continue;
            }
            if (c == '/' && i + 1 < src.length() && src.charAt(i + 1) == '*') {
                int end = src.indexOf("*/", i + 2);
                if (end < 0) {
                    throw new ZLangException("块注释未闭合");
                }
                for (int j = i; j < end + 2; j++) {
                    if (src.charAt(j) == '\n') {
                        out.append('\n');
                    }
                }
                i = end + 1;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }
}
