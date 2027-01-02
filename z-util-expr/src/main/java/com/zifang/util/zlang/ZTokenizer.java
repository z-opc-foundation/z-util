package com.zifang.util.zlang;

import com.zifang.util.zlang.token.ZToken;
import com.zifang.util.zlang.token.ZTokenType;

import java.util.ArrayList;
import java.util.List;

/**
 * ZScript 词法适配器：DynamicLexer（z-util-dsl）加载 ZlangLexer.g4 动态构建词法器，
 * 家族 G4 路线与 parser 家族一致。
 * <p>
 * 适配层职责：kernel Token → ZScript ZToken 映射、关键字判定（keywordOf）、
 * 字符串去引号与转义还原、花括号插值字符串片段化（lexer 只产原文整段）。
 * 块注释受 DynamicLexer 方言（无非贪婪）限制，由本适配器做引号感知预剥离。
 */
public class ZTokenizer {

    private static final String LEXER_G4 = "ZlangLexer.g4";
    private static volatile String cachedG4Text;
    /**
     * 每线程复用一份已加载 ZlangLexer.g4 的 DynamicLexer：
     * G4 文本解析与正则编译只在首次使用时做一次，后续 tokenize 仅 setInput/tokenize；
     * DynamicLexer 实例非线程安全，故用 ThreadLocal 隔离。
     */
    private static final ThreadLocal<com.zifang.util.dsl.g4.DynamicLexer> LEXER =
            ThreadLocal.withInitial(() -> {
                com.zifang.util.dsl.g4.DynamicLexer lexer = new com.zifang.util.dsl.g4.DynamicLexer();
                lexer.loadG4(getOrLoadG4Text());
                return lexer;
            });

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
        // 不发射 EOF token：G4TreeParser 在输入耗尽处合成 EOF 终结符节点，
        // 这样同一套 token 流既可用于 program（content EOF）也可用于 expression 子表达式解析
        return tokens;
    }

    // ---------------------------------------------------------------- kernel 映射

    private static ZToken map(com.zifang.util.dsl.token.Token t) {
        String name = t.getTokenName();
        switch (name) {
            // 多字符运算符
            case "EQ":
                return sym(ZTokenType.EQ, t);
            case "NEQ":
                return sym(ZTokenType.NEQ, t);
            case "NEQ2":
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
            case "COALESCE":
                return sym(ZTokenType.COALESCE, t);
            case "POW":
                return sym(ZTokenType.POW, t);
            case "PLUS_ASSIGN":
                return sym(ZTokenType.PLUS_ASSIGN, t);
            case "MINUS_ASSIGN":
                return sym(ZTokenType.MINUS_ASSIGN, t);
            case "STAR_ASSIGN":
                return sym(ZTokenType.STAR_ASSIGN, t);
            case "SLASH_ASSIGN":
                return sym(ZTokenType.SLASH_ASSIGN, t);
            case "PERCENT_ASSIGN":
                return sym(ZTokenType.PERCENT_ASSIGN, t);
            case "ARROW":
                return sym(ZTokenType.ARROW, t);
            // 关键字（词法层直接产出，终结符名即 KW_*）
            case "KW_IF":
                return sym(ZTokenType.KW_IF, t);
            case "KW_ELIF":
                return sym(ZTokenType.KW_ELIF, t);
            case "KW_ELSE":
                return sym(ZTokenType.KW_ELSE, t);
            case "KW_WHILE":
                return sym(ZTokenType.KW_WHILE, t);
            case "KW_FOR":
                return sym(ZTokenType.KW_FOR, t);
            case "KW_IN":
                return sym(ZTokenType.KW_IN, t);
            case "KW_FN":
                return sym(ZTokenType.KW_FN, t);
            case "KW_RETURN":
                return sym(ZTokenType.KW_RETURN, t);
            case "KW_BREAK":
                return sym(ZTokenType.KW_BREAK, t);
            case "KW_CONTINUE":
                return sym(ZTokenType.KW_CONTINUE, t);
            case "KW_TRUE":
                return sym(ZTokenType.KW_TRUE, t);
            case "KW_FALSE":
                return sym(ZTokenType.KW_FALSE, t);
            case "KW_NULL":
                return sym(ZTokenType.KW_NULL, t);
            case "KW_AND":
                return sym(ZTokenType.KW_AND, t);
            case "KW_OR":
                return sym(ZTokenType.KW_OR, t);
            case "KW_NOT":
                return sym(ZTokenType.KW_NOT, t);
            case "KW_CHECK":
                return sym(ZTokenType.KW_CHECK, t);
            case "KW_REQUIRE":
                return sym(ZTokenType.KW_REQUIRE, t);
            case "KW_ENSURE":
                return sym(ZTokenType.KW_ENSURE, t);
            case "KW_CAPS":
                return sym(ZTokenType.KW_CAPS, t);
            case "KW_INTENT":
                return sym(ZTokenType.KW_INTENT, t);
            case "KW_TRY":
                return sym(ZTokenType.KW_TRY, t);
            case "KW_CATCH":
                return sym(ZTokenType.KW_CATCH, t);
            case "KW_FINALLY":
                return sym(ZTokenType.KW_FINALLY, t);
            case "KW_THROW":
                return sym(ZTokenType.KW_THROW, t);
            case "KW_SWITCH":
                return sym(ZTokenType.KW_SWITCH, t);
            case "KW_CASE":
                return sym(ZTokenType.KW_CASE, t);
            case "KW_DEFAULT":
                return sym(ZTokenType.KW_DEFAULT, t);
            case "KW_IMPORT":
                return sym(ZTokenType.KW_IMPORT, t);
            case "KW_EXPORT":
                return sym(ZTokenType.KW_EXPORT, t);
            case "KW_AS":
                return sym(ZTokenType.KW_AS, t);
            case "KW_FROM":
                return sym(ZTokenType.KW_FROM, t);
            // 单字符符号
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
                return new ZToken(ZTokenType.NEWLINE, "\n", null, t.getLine(), t.getColumn(), name);
            case "INT":
                return new ZToken(ZTokenType.INT, t.getText(), t.getText(), t.getLine(), t.getColumn(), name);
            case "DOUBLE":
                return new ZToken(ZTokenType.DOUBLE, t.getText(), Double.valueOf(t.getText()), t.getLine(),
                        t.getColumn(), name);
            case "DqString":
                return mapDoubleQuoted(t);
            case "SqString":
                return new ZToken(ZTokenType.STRING, unquoteSq(t.getText()),
                        unquoteSq(t.getText()), t.getLine(), t.getColumn(), name);
            case "IDENT": {
                String text = t.getText();
                // 词法层已按 KW_* 规则优先切出关键字；此处 keywordOf 仅兜底
                ZTokenType keyword = keywordOf(text);
                return keyword != null
                        ? new ZToken(keyword, text, text, t.getLine(), t.getColumn(), keyword.name())
                        : new ZToken(ZTokenType.IDENT, text, text, t.getLine(), t.getColumn(), name);
            }
            default:
                if (name.startsWith("SQL_")) {
                    return new ZToken(ZTokenType.SQL_KEYWORD, t.getText(), t.getText(),
                            t.getLine(), t.getColumn(), name);
                }
                // AnyChar（容错产物，如未配对符号）交由解析层报错语境；空白丢弃
                return null;
        }
    }

    private static ZToken sym(ZTokenType type, com.zifang.util.dsl.token.Token t) {
        return new ZToken(type, t.getText(), t.getText(), t.getLine(), t.getColumn(), t.getTokenName());
    }

    /** 双引号串：含 { 即走插值片段化，否则普通 STRING */
    private static ZToken mapDoubleQuoted(com.zifang.util.dsl.token.Token t) {
        String raw = t.getText();
        String body = raw.substring(1, raw.length() - 1);
        if (!body.contains("{")) {
            String unescaped = unquoteDq(body, t.getLine());
            return new ZToken(ZTokenType.STRING, unescaped, unescaped, t.getLine(), t.getColumn(), "DqString");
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
            boolean dollarInterp = c == '$' && i + 1 < body.length() && body.charAt(i + 1) == '{';
            if (dollarInterp) {
                i++;
                c = '{';
            }
            if (c == '{') {
                if (!dollarInterp && i + 1 < body.length() && body.charAt(i + 1) == '{') {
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
        return new ZToken(ZTokenType.INTERP_STRING, "", parts, t.getLine(), t.getColumn(), "DqString");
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
            case "check":
                return ZTokenType.KW_CHECK;
            case "require":
                return ZTokenType.KW_REQUIRE;
            case "ensure":
                return ZTokenType.KW_ENSURE;
            case "caps":
                return ZTokenType.KW_CAPS;
            case "intent":
                return ZTokenType.KW_INTENT;
            case "try":
                return ZTokenType.KW_TRY;
            case "catch":
                return ZTokenType.KW_CATCH;
            case "finally":
                return ZTokenType.KW_FINALLY;
            case "throw":
                return ZTokenType.KW_THROW;
            case "switch":
                return ZTokenType.KW_SWITCH;
            case "case":
                return ZTokenType.KW_CASE;
            case "default":
                return ZTokenType.KW_DEFAULT;
            case "import":
                return ZTokenType.KW_IMPORT;
            case "export":
                return ZTokenType.KW_EXPORT;
            case "as":
                return ZTokenType.KW_AS;
            case "from":
                return ZTokenType.KW_FROM;
            default:
                return null;
        }
    }

    // ---------------------------------------------------------------- 动态词法

    private static java.util.List<com.zifang.util.dsl.token.Token> dynamicTokenize(String text) {
        try {
            com.zifang.util.dsl.g4.DynamicLexer lexer = LEXER.get();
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
