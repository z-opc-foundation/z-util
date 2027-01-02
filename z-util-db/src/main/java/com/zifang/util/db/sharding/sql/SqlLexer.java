package com.zifang.util.db.sharding.sql;

import com.zifang.util.db.sharding.ShardingException;

import java.util.ArrayList;
import java.util.List;

/**
 * 轻量 SQL 词法分析器：跳过注释与空白，保留每个 token 的原文起止偏移，
 * 用于分片路由前的 SQL 解析与按 token 改写（不依赖第三方 SQL 解析库）。
 */
public final class SqlLexer {

    private SqlLexer() {
    }

    public static List<SqlToken> tokenize(String sql) {
        if (sql == null) {
            throw new ShardingException("SQL 不能为空");
        }
        List<SqlToken> tokens = new ArrayList<SqlToken>();
        int n = sql.length();
        int i = 0;
        while (i < n) {
            char c = sql.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                while (i < n && sql.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                if (end < 0) {
                    throw new ShardingException("SQL 块注释未闭合");
                }
                i = end + 2;
                continue;
            }
            if (c == '\'') {
                int start = i;
                i++;
                while (i < n) {
                    if (sql.charAt(i) == '\'') {
                        if (i + 1 < n && sql.charAt(i + 1) == '\'') {
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    if (sql.charAt(i) == '\\' && i + 1 < n) {
                        i += 2;
                        continue;
                    }
                    i++;
                }
                tokens.add(new SqlToken(SqlToken.Type.STRING, sql.substring(start, i), start, i));
                continue;
            }
            if (c == '`' || c == '"') {
                int start = i;
                char quote = c;
                i++;
                while (i < n && sql.charAt(i) != quote) {
                    i++;
                }
                if (i >= n) {
                    throw new ShardingException("SQL 标识符引号未闭合: " + start);
                }
                i++;
                tokens.add(new SqlToken(SqlToken.Type.WORD, sql.substring(start, i), start, i));
                continue;
            }
            if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(sql.charAt(i + 1)))) {
                int start = i;
                while (i < n && (Character.isDigit(sql.charAt(i)) || sql.charAt(i) == '.')) {
                    i++;
                }
                if (i < n && (sql.charAt(i) == 'e' || sql.charAt(i) == 'E')) {
                    int j = i + 1;
                    if (j < n && (sql.charAt(j) == '+' || sql.charAt(j) == '-')) {
                        j++;
                    }
                    if (j < n && Character.isDigit(sql.charAt(j))) {
                        i = j;
                        while (i < n && Character.isDigit(sql.charAt(i))) {
                            i++;
                        }
                    }
                }
                tokens.add(new SqlToken(SqlToken.Type.NUMBER, sql.substring(start, i), start, i));
                continue;
            }
            if (Character.isLetter(c) || c == '_') {
                int start = i;
                while (i < n && (Character.isLetterOrDigit(sql.charAt(i)) || sql.charAt(i) == '_'
                        || sql.charAt(i) == '$')) {
                    i++;
                }
                tokens.add(new SqlToken(SqlToken.Type.WORD, sql.substring(start, i), start, i));
                continue;
            }
            if (c == '?') {
                tokens.add(new SqlToken(SqlToken.Type.PARAM, "?", i, i + 1));
                i++;
                continue;
            }
            if (c == ':' && i + 1 < n && (Character.isLetter(sql.charAt(i + 1)) || sql.charAt(i + 1) == '_')) {
                int start = i;
                i++;
                while (i < n && (Character.isLetterOrDigit(sql.charAt(i)) || sql.charAt(i) == '_')) {
                    i++;
                }
                tokens.add(new SqlToken(SqlToken.Type.PARAM, sql.substring(start, i), start, i));
                continue;
            }
            if (c == '<' || c == '>' || c == '=' || c == '!') {
                int start = i;
                if (i + 1 < n) {
                    char next = sql.charAt(i + 1);
                    if ((c == '<' && (next == '=' || next == '>'))
                            || (c == '>' && next == '=')
                            || (c == '=' && next == '=')
                            || (c == '!' && next == '=')) {
                        i += 2;
                        tokens.add(new SqlToken(SqlToken.Type.OPERATOR, sql.substring(start, i), start, i));
                        continue;
                    }
                }
                if (c == '!') {
                    throw new ShardingException("非法 SQL 操作符 '!'");
                }
                i++;
                tokens.add(new SqlToken(SqlToken.Type.OPERATOR, sql.substring(start, i), start, i));
                continue;
            }
            if (c == '+' || c == '-' || c == '*' || c == '/' || c == '%') {
                tokens.add(new SqlToken(SqlToken.Type.OPERATOR, String.valueOf(c), i, i + 1));
                i++;
                continue;
            }
            if (c == '(' || c == ')' || c == ',' || c == '.' || c == ';') {
                tokens.add(new SqlToken(SqlToken.Type.PUNCT, String.valueOf(c), i, i + 1));
                i++;
                continue;
            }
            throw new ShardingException("SQL 中出现无法识别的字符 '" + c + "' 于偏移 " + i);
        }
        return tokens;
    }
}
