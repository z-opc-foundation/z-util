package com.zifang.util.zlang;

import com.zifang.util.zlang.token.ZToken;
import com.zifang.util.zlang.token.ZTokenType;

import java.util.ArrayList;
import java.util.List;

/**
 * ZScript 词法器
 * <p>
 * 产出带行号的 token 流；NEWLINE 与分号都作为语句终止符。
 * 字符串支持单双引号与转义；双引号串内的 {@code {expr}} 花括号插值
 * 产出 INTERP_STRING（片段列表），表达式源由解析层递归处理。
 * 注释支持 {@code //} 与 {@code /* *\/}。
 */
public class ZTokenizer {

    private final String src;
    private int pos;
    private int line = 1;

    public ZTokenizer(String src) {
        this.src = src == null ? "" : src;
    }

    public List<ZToken> tokenize() {
        List<ZToken> tokens = new ArrayList<>();
        while (true) {
            ZToken token = next();
            tokens.add(token);
            if (token.type == ZTokenType.EOF) {
                return tokens;
            }
        }
    }

    private ZToken next() {
        skipWhitespaceAndComments();
        if (pos >= src.length()) {
            return new ZToken(ZTokenType.EOF, "", null, line);
        }
        char c = src.charAt(pos);
        if (c == '\n') {
            pos++;
            int at = line;
            line++;
            return new ZToken(ZTokenType.NEWLINE, "\\n", null, at);
        }
        if (Character.isDigit(c) || (c == '.' && pos + 1 < src.length()
                && Character.isDigit(src.charAt(pos + 1)))) {
            return number();
        }
        if (Character.isJavaIdentifierStart(c)) {
            return identOrKeyword();
        }
        if (c == '"' || c == '\'') {
            return c == '"' && src.indexOf('{', pos) > -1 && interpolatableFrom(pos)
                    ? interpString() : string(c);
        }
        return symbol();
    }

    private void skipWhitespaceAndComments() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\r') {
                pos++;
                continue;
            }
            if (c == '/' && pos + 1 < src.length()) {
                char d = src.charAt(pos + 1);
                if (d == '/') {
                    while (pos < src.length() && src.charAt(pos) != '\n') {
                        pos++;
                    }
                    continue;
                }
                if (d == '*') {
                    int end = src.indexOf("*/", pos + 2);
                    if (end < 0) {
                        throw new ZLangException("块注释未闭合", line);
                    }
                    for (int i = pos; i < end + 2; i++) {
                        if (src.charAt(i) == '\n') {
                            line++;
                        }
                    }
                    pos = end + 2;
                    continue;
                }
            }
            return;
        }
    }

    private ZToken number() {
        int start = pos;
        while (pos < src.length() && (Character.isDigit(src.charAt(pos)) || src.charAt(pos) == '_')) {
            pos++;
        }
        boolean isDouble = false;
        if (pos < src.length() && src.charAt(pos) == '.' && pos + 1 < src.length()
                && Character.isDigit(src.charAt(pos + 1))) {
            isDouble = true;
            pos++;
            while (pos < src.length() && (Character.isDigit(src.charAt(pos)) || src.charAt(pos) == '_')) {
                pos++;
            }
        }
        if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
            int save = pos;
            pos++;
            if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                pos++;
            }
            if (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                isDouble = true;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            } else {
                pos = save;
            }
        }
        String text = src.substring(start, pos).replace("_", "");
        return new ZToken(isDouble ? ZTokenType.DOUBLE : ZTokenType.INT, text,
                isDouble ? (Object) Double.valueOf(text) : (Object) text, line);
    }

    private ZToken identOrKeyword() {
        int start = pos;
        while (pos < src.length() && Character.isJavaIdentifierPart(src.charAt(pos))) {
            pos++;
        }
        String text = src.substring(start, pos);
        ZTokenType type = keywordOf(text);
        return new ZToken(type != null ? type : ZTokenType.IDENT, text, text, line);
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

    /** 普通字符串（无插值） */
    private ZToken string(char quote) {
        pos++; // 开引号
        StringBuilder out = new StringBuilder();
        int at = line;
        while (true) {
            if (pos >= src.length()) {
                throw new ZLangException("字符串未闭合", at);
            }
            char c = src.charAt(pos);
            if (c == quote) {
                pos++;
                return new ZToken(ZTokenType.STRING, out.toString(), out.toString(), at);
            }
            if (c == '\n') {
                throw new ZLangException("字符串内不允许裸换行（用 \\n 转义）", at);
            }
            pos++;
            if (c == '\\') {
                out.append(readEscape());
            } else {
                out.append(c);
            }
        }
    }

    /** 双引号插值字符串："a={x} b={y}" → 片段列表 [String, 表达式源, String, ...] */
    private ZToken interpString() {
        pos++; // 开引号
        List<Object> parts = new ArrayList<>();
        StringBuilder literal = new StringBuilder();
        int at = line;
        while (true) {
            if (pos >= src.length()) {
                throw new ZLangException("字符串未闭合", at);
            }
            char c = src.charAt(pos);
            if (c == '"') {
                pos++;
                break;
            }
            if (c == '\n') {
                throw new ZLangException("字符串内不允许裸换行（用 \\n 转义）", at);
            }
            if (c == '\\') {
                pos++;
                literal.append(readEscape());
                continue;
            }
            if (c == '{' && !(pos + 1 < src.length() && src.charAt(pos + 1) == '{')) {
                if (literal.length() > 0) {
                    parts.add(literal.toString());
                    literal = new StringBuilder();
                }
                parts.add(new ZToken.InterpExpr(readInterpExpr()));
                continue;
            }
            if (c == '{' && pos + 1 < src.length() && src.charAt(pos + 1) == '{') {
                // {{ 转义为字面 {
                pos += 2;
                literal.append('{');
                continue;
            }
            if (c == '}' && pos + 1 < src.length() && src.charAt(pos + 1) == '}') {
                // }} 转义为字面 }
                pos += 2;
                literal.append('}');
                continue;
            }
            pos++;
            literal.append(c);
        }
        if (literal.length() > 0) {
            parts.add(literal.toString());
        }
        return new ZToken(ZTokenType.INTERP_STRING, "", parts, at);
    }

    /** 读花括号插值内的表达式源（含嵌套花括号配平） */
    private String readInterpExpr() {
        pos++; // {
        int depth = 1;
        int start = pos;
        while (true) {
            if (pos >= src.length()) {
                throw new ZLangException("插值表达式未闭合", line);
            }
            char c = src.charAt(pos);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    String expr = src.substring(start, pos);
                    pos++;
                    return expr;
                }
            }
            pos++;
        }
    }

    private String readEscape() {
        if (pos >= src.length()) {
            throw new ZLangException("转义符悬空", line);
        }
        char c = src.charAt(pos++);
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
                if (pos + 4 > src.length()) {
                    throw new ZLangException("\\u 转义不完整", line);
                }
                String hex = src.substring(pos, pos + 4);
                pos += 4;
                return String.valueOf((char) Integer.parseInt(hex, 16));
            default:
                return String.valueOf(c);
        }
    }

    /** 双引号串里是否真的有插值（排除引号前无 { 的情况，避免逐串indexOf误判） */
    private boolean interpolatableFrom(int start) {
        for (int i = start + 1; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '"') {
                return false;
            }
            if (c == '\\') {
                i++;
                continue;
            }
            if (c == '{') {
                return true;
            }
        }
        return false;
    }

    private ZToken symbol() {
        int at = line;
        char c = src.charAt(pos++);
        switch (c) {
            case '+':
                return tok(ZTokenType.PLUS, c, at);
            case '-':
                return tok(ZTokenType.MINUS, c, at);
            case '*':
                return tok(ZTokenType.STAR, c, at);
            case '/':
                return tok(ZTokenType.SLASH, c, at);
            case '%':
                return tok(ZTokenType.PERCENT, c, at);
            case '=':
                if (match('=')) {
                    return tok(ZTokenType.EQ, "==", at);
                }
                return tok(ZTokenType.ASSIGN, c, at);
            case '!':
                if (match('=')) {
                    return tok(ZTokenType.NEQ, "!=", at);
                }
                return tok(ZTokenType.NOT, c, at);
            case '<':
                if (match('=')) {
                    return tok(ZTokenType.LTE, "<=", at);
                }
                return tok(ZTokenType.LT, c, at);
            case '>':
                if (match('=')) {
                    return tok(ZTokenType.GTE, ">=", at);
                }
                return tok(ZTokenType.GT, c, at);
            case '&':
                if (match('&')) {
                    return tok(ZTokenType.AND, "&&", at);
                }
                break;
            case '|':
                if (match('|')) {
                    return tok(ZTokenType.OR, "||", at);
                }
                break;
            case '?':
                return tok(ZTokenType.QUESTION, c, at);
            case ':':
                return tok(ZTokenType.COLON, c, at);
            case '.':
                if (match('.')) {
                    return tok(ZTokenType.RANGE, "..", at);
                }
                return tok(ZTokenType.DOT, c, at);
            case ',':
                return tok(ZTokenType.COMMA, c, at);
            case ';':
                return tok(ZTokenType.SEMICOLON, c, at);
            case '(':
                return tok(ZTokenType.LPAREN, c, at);
            case ')':
                return tok(ZTokenType.RPAREN, c, at);
            case '[':
                return tok(ZTokenType.LBRACKET, c, at);
            case ']':
                return tok(ZTokenType.RBRACKET, c, at);
            case '{':
                return tok(ZTokenType.LBRACE, c, at);
            case '}':
                return tok(ZTokenType.RBRACE, c, at);
            default:
                throw new ZLangException("无法识别的字符: '" + c + "'", at);
        }
        throw new ZLangException("& 与 | 须成对使用（&& / ||）", at);
    }

    private boolean match(char expected) {
        if (pos < src.length() && src.charAt(pos) == expected) {
            pos++;
            return true;
        }
        return false;
    }

    private static ZToken tok(ZTokenType type, Object text, int line) {
        return new ZToken(type, String.valueOf(text), text, line);
    }
}
