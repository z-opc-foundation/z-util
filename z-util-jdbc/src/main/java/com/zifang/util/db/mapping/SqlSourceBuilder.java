package com.zifang.util.db.mapping;

import com.zifang.util.db.type.TypeHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * 把含 {@code #{}} / {@code ${}} 的 SQL 文本解析成带 {@code ?} 的 {@link BoundSql}。
 * 字符串字面量与注释内的占位符不解析。
 */
public final class SqlSourceBuilder {

    private SqlSourceBuilder() {
    }

    public static BoundSql parse(String sql, Object parameterObject, java.util.Map<String, Object> variables) {
        StringBuilder out = new StringBuilder();
        List<ParameterMapping> mappings = new ArrayList<>();
        int i = 0, n = sql.length();
        char quote = 0;
        while (i < n) {
            char c = sql.charAt(i);
            if (quote != 0) {
                out.append(c);
                if (c == quote) {
                    // 处理 SQL 转义 '' / \'
                    if (i + 1 < n && sql.charAt(i + 1) == quote) {
                        out.append(quote);
                        i += 2;
                        continue;
                    }
                    if (quote == '\'' && i > 0 && sql.charAt(i - 1) == '\\') {
                        i++;
                        continue;
                    }
                    quote = 0;
                }
                i++;
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
                out.append(c);
                i++;
                continue;
            }
            if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                int end = sql.indexOf('\n', i);
                if (end < 0) end = n;
                out.append(sql, i, end);
                i = end;
                continue;
            }
            if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                out.append(sql, i, end);
                i = end;
                continue;
            }
            if (c == '#' && i + 1 < n && sql.charAt(i + 1) == '{') {
                int end = findClose(sql, i + 2, '}');
                if (end < 0) {
                    out.append(c);
                    i++;
                    continue;
                }
                String content = sql.substring(i + 2, end).trim();
                mappings.add(parseMapping(content));
                out.append('?');
                i = end + 1;
                continue;
            }
            if (c == '$' && i + 1 < n && sql.charAt(i + 1) == '{') {
                int end = findClose(sql, i + 2, '}');
                if (end < 0) {
                    out.append(c);
                    i++;
                    continue;
                }
                String expr = sql.substring(i + 2, end).trim();
                Object v = com.zifang.util.db.scripting.ExpressionEvaluator.evalObject(expr, parameterObject, variables);
                out.append(v == null ? "" : String.valueOf(v));
                i = end + 1;
                continue;
            }
            out.append(c);
            i++;
        }
        BoundSql boundSql = new BoundSql(out.toString());
        boundSql.getParameterMappings().addAll(mappings);
        boundSql.setParameterObject(parameterObject);
        boundSql.setVariables(variables);
        return boundSql;
    }

    private static int findClose(String s, int from, char close) {
        int i = from;
        while (i < s.length()) {
            if (s.charAt(i) == close) return i;
            i++;
        }
        return -1;
    }

    private static ParameterMapping parseMapping(String content) {
        String[] parts = content.split(",");
        String property = parts[0].trim();
        Integer jdbcType = null;
        TypeHandler<?> handler = null;
        for (int i = 1; i < parts.length; i++) {
            String kv = parts[i].trim();
            int eq = kv.indexOf('=');
            if (eq < 0) continue;
            String key = kv.substring(0, eq).trim();
            String val = kv.substring(eq + 1).trim();
            if ("jdbcType".equalsIgnoreCase(key)) {
                jdbcType = com.zifang.util.db.type.TypeHandlerRegistry.jdbcType(val);
            } else if ("typeHandler".equalsIgnoreCase(key)) {
                try {
                    Class<?> c = Class.forName(val);
                    handler = (TypeHandler<?>) c.getDeclaredConstructor().newInstance();
                } catch (Exception ignored) {
                    // 忽略无法实例化的 handler，回退默认
                }
            }
        }
        return new ParameterMapping(property, jdbcType, handler);
    }
}
