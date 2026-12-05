package com.zifang.util.core.path;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ant 风格路径匹配（收编 z-gw {@code PathPredicateFactory} + z-util 自家 http-server 的
 * {@code matchPath}/{@code matchPathWithParams}）。
 * <p>
 * 语法：
 * <ul>
 *   <li>精确匹配：{@code /api/users}</li>
 *   <li>{@code {name}}：匹配一段（不含 {@code /}），并可按名字提取</li>
 *   <li>{@code *}：匹配一段内的任意字符（不含 {@code /}）</li>
 *   <li>{@code **}：匹配零段或多段 —— {@code /api/**} 同时命中 {@code /api}、{@code /api/a}、{@code /api/a/b}</li>
 * </ul>
 * <p>
 * 被收编两处的差异在这里统一：z-gw 支持 {@code *}/{@code **} 但不提取变量，
 * http-server 提取变量但不支持通配 —— 现在两者都有。
 * <p>
 * 线程安全：无状态，线程安全（编译出的正则每次调用局部创建，不缓存，模式串通常很短）。
 */
public final class AntPathMatcher {

    private AntPathMatcher() {
    }

    /**
     * 模式是否命中路径。
     */
    public static boolean matches(String pattern, String path) {
        return extractPathVariables(pattern, path) != null;
    }

    /**
     * 命中则返回路径变量表（无变量时返回空 Map），不命中返回 {@code null}。
     */
    public static Map<String, String> extractPathVariables(String pattern, String path) {
        if (pattern == null || path == null) {
            return null;
        }
        if (pattern.equals(path)) {
            return Collections.emptyMap();
        }
        List<String> varNames = new ArrayList<>();
        String regex = toRegex(pattern, varNames);
        Matcher matcher = Pattern.compile("^" + regex + "$").matcher(path);
        if (!matcher.matches()) {
            return null;
        }
        if (varNames.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> variables = new HashMap<>();
        for (int i = 0; i < varNames.size(); i++) {
            variables.put(varNames.get(i), matcher.group(i + 1));
        }
        return variables;
    }

    private static String toRegex(String pattern, List<String> varNames) {
        StringBuilder regex = new StringBuilder();
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '{') {
                int end = pattern.indexOf('}', i);
                if (end < 0) {
                    regex.append("\\{");
                    i++;
                    continue;
                }
                varNames.add(pattern.substring(i + 1, end));
                regex.append("([^/]+)");
                i = end + 1;
                continue;
            }
            if (c == '*') {
                boolean doubleStar = i + 1 < pattern.length() && pattern.charAt(i + 1) == '*';
                if (doubleStar) {
                    // ** 匹配零段或多段：把前导的 / 一并吃掉，/api/** 才能命中 /api
                    if (regex.length() > 0 && regex.charAt(regex.length() - 1) == '/') {
                        regex.setLength(regex.length() - 1);
                        regex.append("(?:/.*)?");
                    } else {
                        regex.append(".*");
                    }
                    i += 2;
                    continue;
                }
                regex.append("[^/]*");
                i++;
                continue;
            }
            if ("\\.[]{}()+-^$|?".indexOf(c) >= 0) {
                regex.append('\\');
            }
            regex.append(c);
            i++;
        }
        return regex.toString();
    }
}
