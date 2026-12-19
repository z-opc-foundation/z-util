package com.zifang.util.wf.kernel.engine.runtime;

/**
 * 表达式词法状态机。
 * <p>
 * 用显式状态（TEXT / IDENTIFIER / STRING / ESCAPE）替代原先按字符扫描 + 回看前一字符的
 * 手写逻辑，负责把条件表达式里的变量标识符改写为 EL 引擎的 {@code #var} 形式。
 * <p>
 * 规则：
 * <ul>
 *   <li>字符串字面量（单/双引号，支持反斜杠转义）整体原样透传</li>
 *   <li>标识符前一个有效字符是 {@code #} 或 {@code .} 时不重复加前缀（避免 {@code ##x} / {@code #user.#name}）</li>
 *   <li>标识符后紧跟 {@code (} 视为方法调用，不作为变量加前缀</li>
 *   <li>EL 关键字（true/false/null/and/or/not/div/mod/instanceof/matches/between）保持原样</li>
 * </ul>
 */
public final class ExpressionLexer {

    public enum State {
        TEXT,
        IDENTIFIER,
        STRING,
        ESCAPE
    }

    private ExpressionLexer() {
    }

    public static String prefixVariables(String expression) {
        if (expression == null || expression.isEmpty()) {
            return expression;
        }
        StringBuilder result = new StringBuilder(expression.length() + 16);
        State state = State.TEXT;
        char quote = 0;
        StringBuilder identifier = new StringBuilder();
        char lastSignificant = 0;
        int len = expression.length();

        for (int i = 0; i < len; i++) {
            char ch = expression.charAt(i);
            switch (state) {
                case TEXT:
                    if (isIdentifierStart(ch)) {
                        identifier.setLength(0);
                        identifier.append(ch);
                        state = State.IDENTIFIER;
                    } else if (ch == '\'' || ch == '"') {
                        quote = ch;
                        result.append(ch);
                        state = State.STRING;
                    } else {
                        result.append(ch);
                        if (!Character.isWhitespace(ch)) {
                            lastSignificant = ch;
                        }
                    }
                    break;

                case IDENTIFIER:
                    if (isIdentifierPart(ch)) {
                        identifier.append(ch);
                    } else {
                        flushIdentifier(result, identifier, lastSignificant, expression, i);
                        i--; // 当前字符重新交给 TEXT 状态处理
                        state = State.TEXT;
                    }
                    break;

                case STRING:
                    result.append(ch);
                    if (ch == '\\') {
                        state = State.ESCAPE;
                    } else if (ch == quote) {
                        state = State.TEXT;
                        lastSignificant = ch;
                    }
                    break;

                case ESCAPE:
                    result.append(ch);
                    state = State.STRING;
                    break;

                default:
                    throw new IllegalStateException("Unknown lexer state: " + state);
            }
        }

        if (state == State.IDENTIFIER) {
            flushIdentifier(result, identifier, lastSignificant, expression, len);
        } else if (state == State.STRING || state == State.ESCAPE) {
            // 未闭合字符串原样保留，交给 EL 解析器报错
        }
        return result.toString();
    }

    private static void flushIdentifier(StringBuilder result, StringBuilder identifier,
                                        char lastSignificant, String source, int nextIndex) {
        String ident = identifier.toString();
        boolean prefixed = lastSignificant == '#' || lastSignificant == '.';
        boolean methodCall = nextIndex < source.length() && source.charAt(nextIndex) == '(';
        boolean keyword = isElKeyword(ident);
        if (!prefixed && !methodCall && !keyword) {
            result.append('#');
        }
        result.append(ident);
    }

    private static boolean isIdentifierStart(char ch) {
        return Character.isLetter(ch) || ch == '_' || ch == '$';
    }

    private static boolean isIdentifierPart(char ch) {
        return Character.isLetterOrDigit(ch) || ch == '_' || ch == '$';
    }

    private static boolean isElKeyword(String word) {
        return "true".equals(word) || "false".equals(word) || "null".equals(word)
                || "and".equals(word) || "or".equals(word) || "not".equals(word)
                || "div".equals(word) || "mod".equals(word)
                || "instanceof".equals(word) || "matches".equals(word)
                || "between".equals(word);
    }
}
