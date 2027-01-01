package com.zifang.util.expression.instruction;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 命令解析器
 * 负责将表达式字符串解析为指令列表
 *
 * @author zifang
 * @version 1.0
 */
public class CommandParser {

    private enum TokenType { NUMBER, STRING, IDENT, OP, LPAREN, RPAREN, COMMA, SEMI, EOF }

    private static final class Token {
        final TokenType type;
        final String text;

        Token(TokenType type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    /**
     * 解析表达式字符串，生成指令列表
     *
     * @param express 表达式字符串，如 "2+3*5"
     * @return 指令列表，如果解析失败返回null
     */
    public static List<Instruction> parser(String express) {
        if (express == null) {
            return null;
        }
        String trimmed = express.trim();
        if (trimmed.isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<Token> tokens = tokenize(trimmed);
            List<Instruction> out = new ArrayList<>();
            ParserState state = new ParserState(tokens, out);
            state.parseProgram();
            return out;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 解析单个表达式（不拆分分号语句）
     */
    public static List<Instruction> parseExpression(String express) {
        if (express == null) {
            return null;
        }
        String trimmed = express.trim();
        if (trimmed.isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<Token> tokens = tokenize(trimmed);
            List<Instruction> out = new ArrayList<>();
            ParserState state = new ParserState(tokens, out);
            state.parseExpr(0);
            if (state.peek().type != TokenType.EOF) {
                throw new IllegalArgumentException("多余的 token: " + state.peek().text);
            }
            return out;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static List<Token> tokenize(String src) {
        List<Token> list = new ArrayList<>();
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(src.charAt(i + 1)))) {
                int start = i;
                boolean dot = false;
                while (i < n) {
                    char ch = src.charAt(i);
                    if (Character.isDigit(ch)) {
                        i++;
                    } else if (ch == '.' && !dot && i + 1 < n && Character.isDigit(src.charAt(i + 1))) {
                        dot = true;
                        i++;
                    } else {
                        break;
                    }
                }
                if (i < n && (src.charAt(i) == 'e' || src.charAt(i) == 'E')) {
                    int save = i;
                    i++;
                    if (i < n && (src.charAt(i) == '+' || src.charAt(i) == '-')) {
                        i++;
                    }
                    if (i < n && Character.isDigit(src.charAt(i))) {
                        while (i < n && Character.isDigit(src.charAt(i))) {
                            i++;
                        }
                    } else {
                        i = save;
                    }
                }
                list.add(new Token(TokenType.NUMBER, src.substring(start, i)));
                continue;
            }
            if (c == '"' || c == '\'') {
                char quote = c;
                StringBuilder sb = new StringBuilder();
                i++;
                boolean closed = false;
                while (i < n) {
                    char ch = src.charAt(i++);
                    if (ch == '\\' && i < n) {
                        char esc = src.charAt(i++);
                        switch (esc) {
                            case 'n': sb.append('\n'); break;
                            case 't': sb.append('\t'); break;
                            case 'r': sb.append('\r'); break;
                            case '\\': sb.append('\\'); break;
                            case '"': sb.append('"'); break;
                            case '\'': sb.append('\''); break;
                            default: sb.append(esc);
                        }
                    } else if (ch == quote) {
                        closed = true;
                        break;
                    } else {
                        sb.append(ch);
                    }
                }
                if (!closed) {
                    throw new IllegalArgumentException("字符串未闭合");
                }
                list.add(new Token(TokenType.STRING, sb.toString()));
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                int start = i++;
                while (i < n && Character.isJavaIdentifierPart(src.charAt(i))) {
                    i++;
                }
                list.add(new Token(TokenType.IDENT, src.substring(start, i)));
                continue;
            }
            if (c == '(') { list.add(new Token(TokenType.LPAREN, "(")); i++; continue; }
            if (c == ')') { list.add(new Token(TokenType.RPAREN, ")")); i++; continue; }
            if (c == ',') { list.add(new Token(TokenType.COMMA, ",")); i++; continue; }
            if (c == ';') { list.add(new Token(TokenType.SEMI, ";")); i++; continue; }
            String two = i + 1 < n ? src.substring(i, i + 2) : "";
            if (two.equals("==") || two.equals("!=") || two.equals("<=") || two.equals(">=")
                    || two.equals("&&") || two.equals("||")) {
                list.add(new Token(TokenType.OP, two));
                i += 2;
                continue;
            }
            if ("+-*/%<>!=".indexOf(c) >= 0) {
                list.add(new Token(TokenType.OP, String.valueOf(c)));
                i++;
                continue;
            }
            throw new IllegalArgumentException("非法字符: " + c);
        }
        list.add(new Token(TokenType.EOF, ""));
        return list;
    }

    private static final class ParserState {
        final List<Token> tokens;
        final List<Instruction> out;
        final Deque<String> ops = new ArrayDeque<>();
        int pos;

        ParserState(List<Token> tokens, List<Instruction> out) {
            this.tokens = tokens;
            this.out = out;
        }

        Token peek() {
            return tokens.get(pos);
        }

        Token next() {
            return tokens.get(pos++);
        }

        boolean match(TokenType type, String text) {
            Token t = peek();
            if (t.type == type && (text == null || t.text.equals(text))) {
                pos++;
                return true;
            }
            return false;
        }

        void parseProgram() {
            if (peek().type == TokenType.EOF) {
                return;
            }
            int before = out.size();
            parseStatement();
            while (match(TokenType.SEMI, null)) {
                if (peek().type == TokenType.EOF) {
                    return;
                }
                parseStatement();
            }
            if (peek().type != TokenType.EOF) {
                throw new IllegalArgumentException("无法解析: " + peek().text);
            }
        }

        void parseStatement() {
            // 支持 let/var/const 声明与赋值：ident = expr
            int save = pos;
            Token first = peek();
            if (first.type == TokenType.IDENT && ("let".equals(first.text) || "var".equals(first.text)
                    || "const".equals(first.text))) {
                Token name = tokens.get(pos + 1);
                Token eq = tokens.get(pos + 2);
                if (name.type == TokenType.IDENT && eq.type == TokenType.OP && "=".equals(eq.text)) {
                    pos += 3;
                    parseExpr(0);
                    out.add(Instruction.of("STORE", new Object[]{name.text}));
                    return;
                }
                pos = save;
            }
            if (first.type == TokenType.IDENT && pos + 1 < tokens.size()
                    && tokens.get(pos + 1).type == TokenType.OP && "=".equals(tokens.get(pos + 1).text)) {
                pos += 2;
                parseExpr(0);
                out.add(Instruction.of("STORE", new Object[]{first.text}));
                return;
            }
            parseExpr(0);
        }

        void parseExpr(int minPrec) {
            parseUnary();
            while (true) {
                Token t = peek();
                if (t.type != TokenType.OP) {
                    return;
                }
                int prec = precedence(t.text);
                if (prec < minPrec) {
                    return;
                }
                next();
                parseExpr(prec + 1);
                out.add(Instruction.of(opCode(t.text), new Object[0]));
            }
        }

        void parseUnary() {
            Token t = peek();
            if (t.type == TokenType.OP && ("-".equals(t.text) || "!".equals(t.text) || "+".equals(t.text))) {
                next();
                parseUnary();
                if ("-".equals(t.text)) {
                    out.add(Instruction.of("NEG", new Object[0]));
                } else if ("!".equals(t.text)) {
                    out.add(Instruction.of("NOT", new Object[0]));
                }
                return;
            }
            parsePrimary();
        }

        void parsePrimary() {
            Token t = peek();
            if (t.type == TokenType.NUMBER) {
                next();
                Object value;
                if (t.text.indexOf('.') >= 0 || t.text.indexOf('e') >= 0 || t.text.indexOf('E') >= 0) {
                    value = Double.parseDouble(t.text);
                } else {
                    try {
                        value = Integer.parseInt(t.text);
                    } catch (NumberFormatException ex) {
                        value = Long.parseLong(t.text);
                    }
                }
                out.add(Instruction.of("PUSH", new Object[]{value}));
                return;
            }
            if (t.type == TokenType.STRING) {
                next();
                out.add(Instruction.of("PUSH", new Object[]{t.text}));
                return;
            }
            if (t.type == TokenType.IDENT) {
                next();
                if ("true".equals(t.text)) {
                    out.add(Instruction.of("PUSH", new Object[]{Boolean.TRUE}));
                    return;
                }
                if ("false".equals(t.text)) {
                    out.add(Instruction.of("PUSH", new Object[]{Boolean.FALSE}));
                    return;
                }
                if ("null".equals(t.text)) {
                    out.add(Instruction.of("PUSH", new Object[]{null}));
                    return;
                }
                if (match(TokenType.LPAREN, null)) {
                    int argc = 0;
                    if (!match(TokenType.RPAREN, null)) {
                        parseExpr(0);
                        argc++;
                        while (match(TokenType.COMMA, null)) {
                            parseExpr(0);
                            argc++;
                        }
                        if (!match(TokenType.RPAREN, null)) {
                            throw new IllegalArgumentException("缺少 )");
                        }
                    }
                    out.add(Instruction.of("CALL", new Object[]{t.text, argc}));
                    return;
                }
                out.add(Instruction.of("LOAD", new Object[]{t.text}));
                return;
            }
            if (t.type == TokenType.LPAREN) {
                next();
                parseExpr(0);
                if (!match(TokenType.RPAREN, null)) {
                    throw new IllegalArgumentException("缺少 )");
                }
                return;
            }
            throw new IllegalArgumentException("意外 token: " + t.text);
        }

        private static int precedence(String op) {
            switch (op) {
                case "||": return 1;
                case "&&": return 2;
                case "==": case "!=": return 3;
                case "<": case "<=": case ">": case ">=": return 4;
                case "+": case "-": return 5;
                case "*": case "/": case "%": return 6;
                default: throw new IllegalArgumentException("未知运算符: " + op);
            }
        }

        private static String opCode(String op) {
            switch (op) {
                case "+": return "ADD";
                case "-": return "SUB";
                case "*": return "MUL";
                case "/": return "DIV";
                case "%": return "MOD";
                case "==": return "EQ";
                case "!=": return "NE";
                case "<": return "LT";
                case "<=": return "LE";
                case ">": return "GT";
                case ">=": return "GE";
                case "&&": return "AND";
                case "||": return "OR";
                default: throw new IllegalArgumentException("未知运算符: " + op);
            }
        }
    }
}
