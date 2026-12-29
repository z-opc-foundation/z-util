package com.zifang.util.yaml.core;

import com.zifang.util.dsl.g4.DynamicLexer;
import com.zifang.util.dsl.token.Token;
import com.zifang.util.yaml.exception.YamlParseException;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * YAML 动态词法适配层（家族 G4 路线：DynamicLexer 加载 YamlLexer.g4 运行时构建）
 * <p>
 * 把 token 流组装成「逻辑行视图」：Indent token（换行+行首空白）开行并给出
 * 缩进列，行内保留结构 token（Colon/Dash/引号串/花括号等），行文本与值区域
 * 由原文切片还原。缩进块语法仍由 {@link YamlBlockParser} 的递归下降处理——
 * 与 z-util-parser-xml 同款分工：词法动态、语法手写。
 */
public final class YamlG4Lexer {

    private static final String LEXER_G4 = "YamlLexer.g4";
    private static volatile String cachedG4Text;

    /** 逻辑行视图 */
    public static final class YamlLineView {
        public final int indent;
        public final int number;
        public final String raw;
        /** 去缩进、按原文定界剥注释后的内容 */
        public final String text;
        /** 行内结构 token（不含 Indent/空白 AnyChar/隐藏通道） */
        public final List<Token> tokens;

        YamlLineView(int indent, int number, String raw, String text, List<Token> tokens) {
            this.indent = indent;
            this.number = number;
            this.raw = raw;
            this.text = text;
            this.tokens = tokens;
        }
    }

    public static final class YamlTokenStream {
        final List<YamlLineView> lines;
        final String[] rawLines;

        YamlTokenStream(List<YamlLineView> lines, String[] rawLines) {
            this.lines = lines;
            this.rawLines = rawLines;
        }
    }

    private YamlG4Lexer() {
    }

    /**
     * 动态词法 + 行视图构建
     *
     * @param text YAML 原文
     * @return YamlTokenStream类型返回值
     */
    public static YamlTokenStream lex(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] rawLines = normalized.split("\n", -1);
        List<Token> tokens = tokenize(normalized);

        List<YamlLineView> lines = new ArrayList<>();
        int currentLine = 0;
        int currentIndent = 0;
        List<Token> row = null;
        for (Token token : tokens) {
            if ("Indent".equals(token.getTokenName())) {
                if (row != null) {
                    lines.add(finishRow(currentLine, currentIndent, rawLines, row));
                }
                currentLine = token.getLine() + 1;
                currentIndent = token.getText().length() - 1; // 去掉换行符
                row = new ArrayList<>();
                continue;
            }
            String name = token.getTokenName();
            if ("EOF".equals(name)) {
                break;
            }
            if ("AnyChar".equals(name) && token.getText().trim().isEmpty()) {
                continue;
            }
            if (row == null) {
                // 文档首行（无 Indent 前驱）
                row = new ArrayList<>();
                currentLine = token.getLine();
                currentIndent = token.getColumn() - 1;
            }
            row.add(token);
        }
        if (row != null) {
            lines.add(finishRow(currentLine, currentIndent, rawLines, row));
        }
        return new YamlTokenStream(lines, rawLines);
    }

    /** 由行内 token 定出注释边界，产出该行去缩进内容 */
    private static YamlLineView finishRow(int lineNo, int indent, String[] rawLines, List<Token> row) {
        String raw = lineNo >= 1 && lineNo <= rawLines.length ? rawLines[lineNo - 1] : "";
        String content = indent < raw.length() ? raw.substring(indent) : "";
        // 注释定界：优先用 Comment token 的原文位置（HIDDEN 不进 row，用其独占行语义）；
        // 行内引号串之外的 # 才是注释——沿用引号感知剥离
        String text = stripCommentQuoteAware(content);
        List<Token> meaningful = new ArrayList<>();
        for (Token token : row) {
            meaningful.add(token);
        }
        return new YamlLineView(indent, lineNo, raw, text, meaningful);
    }

    private static String stripCommentQuoteAware(String s) {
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

    private static List<Token> tokenize(String text) {
        try {
            DynamicLexer lexer = new DynamicLexer();
            lexer.setPreserveWhitespace(true);
            lexer.loadG4(getOrLoadG4Text());
            lexer.setInput(text);
            return lexer.tokenize();
        } catch (YamlParseException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new YamlParseException("YAML 词法错误: " + e.getMessage(), e);
        }
    }

    private static String getOrLoadG4Text() {
        String g4 = cachedG4Text;
        if (g4 != null) {
            return g4;
        }
        synchronized (YamlG4Lexer.class) {
            g4 = cachedG4Text;
            if (g4 == null) {
                try (InputStream is = YamlG4Lexer.class.getClassLoader().getResourceAsStream(LEXER_G4)) {
                    if (is == null) {
                        throw new YamlParseException("G4 词法定义未找到: " + LEXER_G4);
                    }
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                    }
                    g4 = new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    throw new YamlParseException("读取 " + LEXER_G4 + " 失败", e);
                }
                cachedG4Text = g4;
            }
        }
        return g4;
    }
}
