package com.zifang.util.yaml.core;

import com.zifang.util.yaml.exception.YamlParseException;

/**
 * YAML 标量判定与格式化（YAML 1.2 core schema 简化口径）
 * <p>
 * 负责三件事：plain 文本到标量对象的判型（int/long/hex/double/bool/null/字符串）、
 * 单双引号字符串的剥离与转义还原、序列化时字符串是否需要加引号的判定。
 */
public final class YamlScalar {

    private YamlScalar() {
    }

    /**
     * 解析一个标量 token（已去行尾注释、未去引号）
     *
     * @param raw 标量原文
     * @return Object类型返回值
     */
    public static Object parse(String raw) {
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        char first = s.charAt(0);
        if (first == '\'') {
            return unquoteSingle(s);
        }
        if (first == '"') {
            return unquoteDouble(s);
        }
        if (isNull(s)) {
            return null;
        }
        Boolean bool = tryBool(s);
        if (bool != null) {
            return bool;
        }
        Number number = tryNumber(s);
        if (number != null) {
            return number;
        }
        return s;
    }

    /**
     * 判断 plain 文本是否会被解析成非字符串标量（序列化加引号判定用）
     *
     * @param s 文本
     * @return boolean类型返回值
     */
    public static boolean looksTyped(String s) {
        if (s.isEmpty() || isNull(s) || tryBool(s) != null || tryNumber(s) != null) {
            return true;
        }
        // 以流程指示符或块标量头开头的 plain 会被误读
        char c = s.charAt(0);
        return c == '{' || c == '[' || c == ']' || c == '}' || c == ',' || c == '&' || c == '*'
                || c == '!' || c == '|' || c == '>' || c == '%' || c == '@' || c == '`';
    }

    /**
     * 映射 key 序列化为 YAML 文本；含 :、#、换行或 typed 文本时强制加引号，
     * 避免键被重新解析成嵌套结构、注释或非字符串标量。
     *
     * @param key 映射键
     * @return String类型返回值
     */
    public static String formatKey(String key) {
        if (key == null) {
            return "null";
        }
        if (needsQuote(key) || key.indexOf(':') >= 0 || key.indexOf('#') >= 0
                || key.startsWith("- ") || key.startsWith("? ")) {
            return quoteDouble(key);
        }
        return key;
    }

    /**
     * 标量对象序列化为 YAML 文本；字符串按需加引号
     *
     * @param value 标量值
     * @return String类型返回值
     */
    public static String format(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String) {
            String s = (String) value;
            return needsQuote(s) ? quoteDouble(s) : s;
        }
        return String.valueOf(value);
    }

    static boolean isNull(String s) {
        return "null".equals(s) || "Null".equals(s) || "NULL".equals(s) || "~".equals(s);
    }

    private static Boolean tryBool(String s) {
        if ("true".equals(s) || "True".equals(s) || "TRUE".equals(s)) {
            return Boolean.TRUE;
        }
        if ("false".equals(s) || "False".equals(s) || "FALSE".equals(s)) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static Number tryNumber(String s) {
        if (s.startsWith("0x") || s.startsWith("0X")) {
            try {
                return Integer.decode(s);
            } catch (NumberFormatException ignored) {
                try {
                    return Long.decode(s);
                } catch (NumberFormatException ignored2) {
                    return null;
                }
            }
        }
        if (s.matches("[+-]?\\d+")) {
            try {
                return Integer.valueOf(s);
            } catch (NumberFormatException e) {
                try {
                    return Long.valueOf(s);
                } catch (NumberFormatException e2) {
                    return null;
                }
            }
        }
        if (s.matches("[+-]?(\\d+\\.\\d*|\\.\\d+)([eE][+-]?\\d+)?")
                || s.matches("[+-]?\\d+[eE][+-]?\\d+")) {
            try {
                return Double.valueOf(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /**
     * 单引号字符串：'' 还原为 '
     */
    private static String unquoteSingle(String s) {
        if (s.length() < 2 || s.charAt(s.length() - 1) != '\'') {
            throw new YamlParseException("单引号字符串未闭合: " + s);
        }
        return s.substring(1, s.length() - 1).replace("''", "'");
    }

    /**
     * 双引号字符串：支持反斜杠转义（n t r 引号 反斜杠 u+4 位十六进制）
     */
    private static String unquoteDouble(String s) {
        if (s.length() < 2 || s.charAt(s.length() - 1) != '"') {
            throw new YamlParseException("双引号字符串未闭合: " + s);
        }
        String body = s.substring(1, s.length() - 1);
        StringBuilder out = new StringBuilder(body.length());
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (++i >= body.length()) {
                throw new YamlParseException("双引号字符串转义符悬空: " + s);
            }
            char esc = body.charAt(i);
            switch (esc) {
                case 'n':
                    out.append('\n');
                    break;
                case 't':
                    out.append('\t');
                    break;
                case 'r':
                    out.append('\r');
                    break;
                case '0':
                    out.append('\0');
                    break;
                case 'u':
                    if (i + 4 >= body.length()) {
                        throw new YamlParseException("\\u 转义不完整: " + s);
                    }
                    String hex = body.substring(i + 1, i + 5);
                    try {
                        out.append((char) Integer.parseInt(hex, 16));
                    } catch (NumberFormatException e) {
                        // 非法转义静默透传 = 数据腐蚀进模型；裸 NumberFormatException 又违反错误契约
                        throw new YamlParseException("非法 \\uXXXX 转义: \\u" + hex + " (in " + s + ")");
                    }
                    i += 4;
                    break;
                default:
                    // \" \\ 等直接取字符本身
                    out.append(esc);
            }
        }
        return out.toString();
    }

    private static boolean needsQuote(String s) {
        if (s.isEmpty() || looksTyped(s)) {
            return true;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ':' && (i == s.length() - 1 || s.charAt(i + 1) == ' ')) {
                return true;
            }
            if (c == '#' && i > 0 && s.charAt(i - 1) == ' ') {
                return true;
            }
            if (c == '\n' || c == '\t' || c < 0x20) {
                return true;
            }
            if (c == ' ' && (i == 0 || i == s.length() - 1)) {
                return true;
            }
        }
        return "true".equals(s) || "false".equals(s);
    }

    private static String quoteDouble(String s) {
        StringBuilder out = new StringBuilder(s.length() + 2);
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                default:
                    out.append(c);
            }
        }
        out.append('"');
        return out.toString();
    }
}
