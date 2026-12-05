package com.zifang.util.monitor.exporter.prometheus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Prometheus 文本格式（text format 0.0.4）读侧（收编 z-observer 同名实现）。
 * <p>
 * <b>解析失败不抛异常，而是逐行记账。</b> 一个 target 的 exposition 里混进一行坏数据，
 * 整份丢掉等于把另外几十条好时序一起扔了（一次抖动 ⇒ 一批 absent 告警）；
 * 全盘接受又等于把坏数据当真的。折中是「好数据照收、坏数据记账」——
 * 调用方拿到 {@link ParseResult#errors()} 就能说清这一轮有几行没读进来。
 * <p>
 * 支持：{@code # HELP} / {@code # TYPE} 元信息行、样本行
 * {@code name{label="value",...} value [timestamp]}、标签值转义 {@code \\ \" \n}、
 * 特殊值 {@code NaN} / {@code +Inf} / {@code -Inf}、可选毫秒时间戳。
 * 不支持也不打算支持：OpenMetrics 的 {@code _created} / exemplars。
 * <p>
 * 线程安全：无状态，线程安全。
 */
public final class PrometheusTextParser {

    /** 一次解析的结果：好样本 + 坏行。 */
    public static final class ParseResult {

        private final List<PrometheusSample> samples;
        private final List<ParseError> errors;

        ParseResult(List<PrometheusSample> samples, List<ParseError> errors) {
            this.samples = Collections.unmodifiableList(samples);
            this.errors = Collections.unmodifiableList(errors);
        }

        public List<PrometheusSample> samples() {
            return samples;
        }

        public List<ParseError> errors() {
            return errors;
        }

        public boolean hasErrors() {
            return !errors.isEmpty();
        }

        public int sampleCount() {
            return samples.size();
        }

        public int errorCount() {
            return errors.size();
        }

        @Override
        public String toString() {
            return "样本 " + samples.size() + " 条，坏行 " + errors.size() + " 行";
        }
    }

    /** 一行没读进来的记录。 */
    public static final class ParseError {

        private final int lineNumber;
        private final String line;
        private final String reason;

        ParseError(int lineNumber, String line, String reason) {
            this.lineNumber = lineNumber;
            this.line = line;
            this.reason = reason;
        }

        public int lineNumber() {
            return lineNumber;
        }

        public String line() {
            return line;
        }

        public String reason() {
            return reason;
        }

        @Override
        public String toString() {
            return "第 " + lineNumber + " 行解析失败（" + reason + "）: " + line;
        }
    }

    /**
     * 解析一段 exposition。
     *
     * @param text exposition 文本；null 当作空文本
     * @return 解析结果（永不抛异常）
     */
    public ParseResult parse(String text) {
        List<PrometheusSample> samples = new ArrayList<>();
        List<ParseError> errors = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return new ParseResult(samples, errors);
        }
        Map<String, String> types = new LinkedHashMap<>();
        Map<String, String> helps = new LinkedHashMap<>();

        String[] lines = text.split("\r\n|\n|\r", -1);
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.charAt(0) == '#') {
                readMeta(line, types, helps);
                continue;
            }
            try {
                samples.add(readSample(line, types, helps));
            } catch (RuntimeException e) {
                errors.add(new ParseError(i + 1, raw, String.valueOf(e.getMessage())));
            }
        }
        return new ParseResult(samples, errors);
    }

    /** 读 {@code # HELP} / {@code # TYPE}；不认识的注释直接忽略。 */
    private static void readMeta(String line, Map<String, String> types, Map<String, String> helps) {
        if (line.startsWith("# HELP ")) {
            String rest = line.substring("# HELP ".length()).trim();
            int sp = rest.indexOf(' ');
            if (sp > 0) {
                helps.put(rest.substring(0, sp), unescapeHelp(rest.substring(sp + 1)));
            }
        } else if (line.startsWith("# TYPE ")) {
            String rest = line.substring("# TYPE ".length()).trim();
            int sp = rest.indexOf(' ');
            if (sp > 0) {
                types.put(rest.substring(0, sp), rest.substring(sp + 1).trim());
            }
        }
    }

    /** HELP 的反转义（写侧只转义 {@code \\} 与 {@code \n}）；未知序列原样保留，不抛错。 */
    private static String unescapeHelp(String text) {
        if (text == null || text.indexOf('\\') < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char next = text.charAt(i + 1);
                if (next == '\\') {
                    out.append('\\');
                    i++;
                    continue;
                }
                if (next == 'n') {
                    out.append('\n');
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private static PrometheusSample readSample(String line, Map<String, String> types, Map<String, String> helps) {
        int brace = line.indexOf('{');
        String name;
        Map<String, String> labels = new LinkedHashMap<>();
        String rest;
        if (brace < 0) {
            int sp = indexOfWhitespace(line);
            if (sp <= 0) {
                throw new IllegalArgumentException("样本行没有指标名或取值");
            }
            name = line.substring(0, sp);
            rest = line.substring(sp + 1);
        } else {
            if (brace == 0) {
                throw new IllegalArgumentException("样本行缺指标名");
            }
            name = line.substring(0, brace).trim();
            int close = readLabels(line, brace + 1, labels);
            rest = line.substring(close + 1);
        }
        String tail = rest.trim();
        if (tail.isEmpty()) {
            throw new IllegalArgumentException("样本行缺取值");
        }
        String[] tokens = tail.split("\\s+");
        if (tokens.length > 2) {
            throw new IllegalArgumentException("样本行取值后多余内容: " + tokens[2]);
        }
        double value = parseValue(tokens[0]);
        Long timestamp = null;
        if (tokens.length == 2) {
            try {
                timestamp = Long.parseLong(tokens[1]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("时间戳不是整数: " + tokens[1]);
            }
        }
        return new PrometheusSample(name, labels, value, timestamp, types.get(name), helps.get(name));
    }

    /** 从 {@code start}（'{' 之后）读标签，返回 '}' 的下标。 */
    private static int readLabels(String line, int start, Map<String, String> labels) {
        int i = start;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c == '}') {
                return i;
            }
            if (c == ',' || c == ' ' || c == '\t') {
                i++;
                continue;
            }
            int eq = line.indexOf('=', i);
            if (eq < 0) {
                throw new IllegalArgumentException("标签缺 '='");
            }
            String key = line.substring(i, eq).trim();
            if (key.isEmpty()) {
                throw new IllegalArgumentException("标签名为空");
            }
            if (eq + 1 >= line.length() || line.charAt(eq + 1) != '"') {
                throw new IllegalArgumentException("标签值必须用双引号: " + key);
            }
            StringBuilder value = new StringBuilder();
            int j = eq + 2;
            boolean closed = false;
            while (j < line.length()) {
                char ch = line.charAt(j);
                if (ch == '\\') {
                    if (j + 1 >= line.length()) {
                        throw new IllegalArgumentException("标签值转义不完整");
                    }
                    char next = line.charAt(j + 1);
                    if (next == '\\') {
                        value.append('\\');
                    } else if (next == '"') {
                        value.append('"');
                    } else if (next == 'n') {
                        value.append('\n');
                    } else {
                        throw new IllegalArgumentException("未知转义序列: \\" + next);
                    }
                    j += 2;
                    continue;
                }
                if (ch == '"') {
                    closed = true;
                    j++;
                    break;
                }
                value.append(ch);
                j++;
            }
            if (!closed) {
                throw new IllegalArgumentException("标签值未闭合: " + key);
            }
            labels.put(key, value.toString());
            i = j;
        }
        throw new IllegalArgumentException("标签块未闭合");
    }

    private static double parseValue(String token) {
        if ("NaN".equals(token)) {
            return Double.NaN;
        }
        if ("+Inf".equals(token)) {
            return Double.POSITIVE_INFINITY;
        }
        if ("-Inf".equals(token)) {
            return Double.NEGATIVE_INFINITY;
        }
        try {
            return Double.parseDouble(token);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("取值不是数字: " + token);
        }
    }

    private static int indexOfWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                return i;
            }
        }
        return -1;
    }
}
