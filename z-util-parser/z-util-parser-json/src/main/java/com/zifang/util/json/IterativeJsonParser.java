package com.zifang.util.json;

import com.zifang.util.json.exception.JsonParseException;
import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 栈安全的 JSON 解析器：单遍字符扫描 + 显式栈，不走 Java 递归，也不走 G4 动态文法解释。
 * <p>
 * 解决两类大响应问题：
 * <ul>
 *   <li><b>深嵌套爆栈</b>：递归下降解析器/旧 G4 动态文法在嵌套过深（约千层）时抛
 *       {@code StackOverflowError}；本解析器的嵌套只占堆上的显式帧栈，不受线程栈大小限制。</li>
 *   <li><b>大报文超线性开销</b>：旧 G4 动态文法按文法解释 + 正则切词，数百 KB 报文就要数十秒；
 *       本解析器是 O(n) 单遍扫描，百 KB~MB 级响应毫秒级完成。</li>
 * </ul>
 * <p>
 * 输出契约与 {@link JsonUtil} 既有模型一致：对象→{@link JsonObject}（保序）、数组→{@link JsonArray}、
 * 整数优先 int/long（超出 long 保精度回落 {@link java.math.BigDecimal}，不再退化为字符串——
 * 数字变字符串会让消费方拿到错误类型）、小数/指数→Double（上溢/下溢同样回落 BigDecimal，
 * 保证 Infinity/失真 0 不进模型）、字符串按 JSON 转义规则反转义（含 {@code \\uXXXX} 与 UTF-16 代理对；
 * 非法或截断的 {@code \\u} 转义响亮报错，不再静默透传）。
 * 非法输入抛 {@link JsonParseException}；null/空白输入返回空 {@link JsonObject}；开头 UTF-8 BOM 自动剥离。
 */
public final class IterativeJsonParser {

    private final String src;
    private final int len;
    private int pos;

    private IterativeJsonParser(String src) {
        this.src = src;
        this.len = src.length();
    }

    /**
     * 解析 JSON 文本为 {@link JsonObject}/{@link JsonArray}/标量。
     *
     * @param json JSON 文本；null 或空白返回空 {@link JsonObject}
     * @return 解析结果
     * @throws JsonParseException 格式非法
     */
    public static Object parse(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new JsonObject();
        }
        // Windows 编辑器常见的 UTF-8 BOM 剥掉，别让它变成 position 0 的费解报错
        if (json.charAt(0) == '\uFEFF') {
            json = json.substring(1);
            if (json.trim().isEmpty()) {
                return new JsonObject();
            }
        }
        return new IterativeJsonParser(json).parseRoot();
    }

    /** 显式栈上的容器帧：对象帧与数组帧二选一。 */
    private static final class Frame {
        final JsonObject object;
        final JsonArray array;
        String key;

        Frame(JsonObject object) {
            this.object = object;
            this.array = null;
        }

        Frame(JsonArray array) {
            this.object = null;
            this.array = array;
        }

        boolean isObject() {
            return object != null;
        }
    }

    private Object parseRoot() {
        List<Frame> stack = new ArrayList<>();
        Object root = null;
        boolean done = false;

        while (!done) {
            Object value;
            skipWs();
            if (pos >= len) {
                throw error("Unexpected end of JSON input");
            }
            char c = src.charAt(pos);
            if (c == '{') {
                pos++;
                JsonObject object = new JsonObject();
                skipWs();
                if (pos < len && src.charAt(pos) == '}') {
                    pos++;
                    value = object;
                } else {
                    Frame frame = new Frame(object);
                    stack.add(frame);
                    readObjectKey(frame);
                    continue;
                }
            } else if (c == '[') {
                pos++;
                JsonArray array = new JsonArray();
                skipWs();
                if (pos < len && src.charAt(pos) == ']') {
                    pos++;
                    value = array;
                } else {
                    stack.add(new Frame(array));
                    continue;
                }
            } else if (c == '"') {
                value = readString();
            } else if (c == 't') {
                expectLiteral("true");
                value = Boolean.TRUE;
            } else if (c == 'f') {
                expectLiteral("false");
                value = Boolean.FALSE;
            } else if (c == 'n') {
                expectLiteral("null");
                value = null;
            } else if (c == '-' || (c >= '0' && c <= '9')) {
                value = readNumber();
            } else {
                throw error("Unexpected character '" + c + "'");
            }

            // 把刚得到的值挂到最近的容器上；容器闭合时向上冒泡，直到落到根或需要解析下一个值
            boolean needNextValue = false;
            while (!stack.isEmpty()) {
                Frame top = stack.get(stack.size() - 1);
                if (top.isObject()) {
                    top.object.put(top.key, value);
                    top.key = null;
                    skipWs();
                    if (pos >= len) {
                        throw error("Unexpected end of JSON input");
                    }
                    char t = src.charAt(pos);
                    if (t == ',') {
                        pos++;
                        readObjectKey(top);
                        needNextValue = true;
                        break;
                    } else if (t == '}') {
                        pos++;
                        stack.remove(stack.size() - 1);
                        value = top.object;
                    } else {
                        throw error("Expected ',' or '}' in object but found '" + t + "'");
                    }
                } else {
                    top.array.add(value);
                    skipWs();
                    if (pos >= len) {
                        throw error("Unexpected end of JSON input");
                    }
                    char t = src.charAt(pos);
                    if (t == ',') {
                        pos++;
                        needNextValue = true;
                        break;
                    } else if (t == ']') {
                        pos++;
                        stack.remove(stack.size() - 1);
                        value = top.array;
                    } else {
                        throw error("Expected ',' or ']' in array but found '" + t + "'");
                    }
                }
            }
            if (!needNextValue && stack.isEmpty()) {
                root = value;
                done = true;
            }
        }

        skipWs();
        if (pos < len) {
            throw error("Unexpected trailing content at position " + pos);
        }
        return root;
    }

    private void readObjectKey(Frame frame) {
        skipWs();
        if (pos >= len) {
            throw error("Unexpected end of JSON input in object");
        }
        if (src.charAt(pos) != '"') {
            throw error("Expected object key string but found '" + src.charAt(pos) + "'");
        }
        frame.key = readString();
        skipWs();
        if (pos >= len || src.charAt(pos) != ':') {
            throw error("Expected ':' after object key");
        }
        pos++;
    }

    private String readString() {
        int start = pos + 1;
        int i = start;
        while (i < len) {
            char c = src.charAt(i);
            if (c == '"') {
                pos = i + 1;
                return unescape(src.substring(start, i));
            }
            if (c == '\\') {
                if (i + 1 >= len) {
                    pos = i;
                    throw error("Unterminated escape sequence in string literal");
                }
                char escaped = src.charAt(i + 1);
                if (escaped == '\r' || escaped == '\n') {
                    pos = i;
                    throw error("Unescaped line break in string literal");
                }
                i += 2;
                continue;
            }
            if (c == '\r' || c == '\n') {
                pos = i;
                throw error("Unescaped line break in string literal");
            }
            i++;
        }
        pos = len;
        throw error("Unterminated string literal");
    }

    private Object readNumber() {
        int start = pos;
        int i = pos;
        if (src.charAt(i) == '-') {
            i++;
        }
        int digitStart = i;
        while (i < len && isDigit(src.charAt(i))) {
            i++;
        }
        if (i == digitStart) {
            pos = start;
            throw error("Invalid number literal");
        }
        boolean floating = false;
        if (i < len && src.charAt(i) == '.') {
            floating = true;
            i++;
            int fracStart = i;
            while (i < len && isDigit(src.charAt(i))) {
                i++;
            }
            if (i == fracStart) {
                pos = start;
                throw error("Invalid number literal: missing fraction digits");
            }
        }
        if (i < len && (src.charAt(i) == 'e' || src.charAt(i) == 'E')) {
            floating = true;
            i++;
            if (i < len && (src.charAt(i) == '+' || src.charAt(i) == '-')) {
                i++;
            }
            int expStart = i;
            while (i < len && isDigit(src.charAt(i))) {
                i++;
            }
            if (i == expStart) {
                pos = start;
                throw error("Invalid number literal: missing exponent digits");
            }
        }
        String text = src.substring(start, i);
        pos = i;
        if (floating) {
            double d = Double.parseDouble(text);
            if (Double.isFinite(d) && (d != 0.0d || isZeroLiteral(text))) {
                return d;
            }
            // 上溢（1e400→Infinity 是非法 JSON 值）或下溢（1e-400→0.0 丢精度）：保精度回落 BigDecimal
            return new BigDecimal(text);
        }
        try {
            long value = Long.parseLong(text);
            if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
                return (int) value;
            }
            return value;
        } catch (NumberFormatException ignored) {
            // 超出 long：RFC 允许任意精度，回落 BigDecimal 保住数字类型（字符串会让消费方拿错类型）
            return new BigDecimal(text);
        }
    }

    /** 字面量是否为全零（防下溢误判：非零字面量被 Double 抹成 0.0 时必须走 BigDecimal） */
    private static boolean isZeroLiteral(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '1' && c <= '9') {
                return false;
            }
        }
        return true;
    }

    private void expectLiteral(String literal) {
        if (!src.startsWith(literal, pos)) {
            throw error("Invalid literal at position " + pos);
        }
        pos += literal.length();
    }

    private void skipWs() {
        while (pos < len) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos++;
            } else {
                break;
            }
        }
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private JsonParseException error(String message) {
        return new JsonParseException(message + " (position " + pos + ")");
    }

    /**
     * 反转义 JSON 字符串内容：支持标准转义 + {@code \\uXXXX}（含 UTF-16 代理对合并）；
     * 无法识别/截断的 {@code \\u} 转义抛 {@link JsonParseException}（静默透传会把损坏数据带进模型）。
     */
    private static String unescape(String s) {
        if (s == null || s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                sb.append(c);
                i++;
                continue;
            }
            char next = s.charAt(i + 1);
            switch (next) {
                case '"':  sb.append('"');  i += 2; break;
                case '\\': sb.append('\\'); i += 2; break;
                case '/':  sb.append('/');  i += 2; break;
                case 'b':  sb.append('\b'); i += 2; break;
                case 'f':  sb.append('\f'); i += 2; break;
                case 'n':  sb.append('\n'); i += 2; break;
                case 'r':  sb.append('\r'); i += 2; break;
                case 't':  sb.append('\t'); i += 2; break;
                case 'u':
                    if (i + 5 < s.length()) {
                        String hex = s.substring(i + 2, i + 6);
                        int cp;
                        try {
                            cp = Integer.parseInt(hex, 16);
                        } catch (NumberFormatException ex) {
                            // 非法 backslash-u 转义静默透传 = 数据腐蚀进模型，响亮报错
                            throw new JsonParseException(
                                    "Invalid \\uXXXX escape in string literal: \\u" + hex);
                        }
                        if (Character.isHighSurrogate((char) cp)
                                && i + 11 < s.length()
                                && s.charAt(i + 6) == '\\' && s.charAt(i + 7) == 'u') {
                            String lowHex = s.substring(i + 8, i + 12);
                            try {
                                int low = Integer.parseInt(lowHex, 16);
                                if (Character.isLowSurrogate((char) low)) {
                                    sb.appendCodePoint(Character.toCodePoint((char) cp, (char) low));
                                    i += 12;
                                    break;
                                }
                            } catch (NumberFormatException ignored) {
                                // 非代理对，按单个码点处理
                            }
                        }
                        sb.append((char) cp);
                        i += 6;
                    } else {
                        throw new JsonParseException("Truncated \\uXXXX escape in string literal");
                    }
                    break;
                default:
                    sb.append(c).append(next);
                    i += 2;
            }
        }
        return sb.toString();
    }
}
