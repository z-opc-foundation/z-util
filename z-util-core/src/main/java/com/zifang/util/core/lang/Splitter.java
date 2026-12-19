package com.zifang.util.core.lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 字符串拆分器（对标 Guava Splitter）：不可变、线程安全，支持 trim / 忽略空串 / 限制段数。
 */
public final class Splitter {

    private final Pattern pattern;

    private final boolean trimResults;

    private final boolean omitEmptyStrings;

    private final int limit;

    private Splitter(Pattern pattern, boolean trimResults, boolean omitEmptyStrings, int limit) {
        this.pattern = pattern;
        this.trimResults = trimResults;
        this.omitEmptyStrings = omitEmptyStrings;
        this.limit = limit;
    }

    public static Splitter on(char separator) {
        return on(Pattern.compile(Pattern.quote(String.valueOf(separator))));
    }

    public static Splitter on(String separator) {
        Preconditions.checkNotNull(separator, "separator");
        Preconditions.checkArgument(separator.length() != 0, "separator cannot be empty");
        return on(Pattern.compile(Pattern.quote(separator)));
    }

    public static Splitter on(Pattern separatorPattern) {
        Preconditions.checkNotNull(separatorPattern, "separatorPattern");
        return new Splitter(separatorPattern, false, false, Integer.MAX_VALUE);
    }

    public static Splitter onPattern(String separatorPattern) {
        Preconditions.checkNotNull(separatorPattern, "separatorPattern");
        return on(Pattern.compile(separatorPattern));
    }

    public Splitter trimResults() {
        return new Splitter(pattern, true, omitEmptyStrings, limit);
    }

    public Splitter omitEmptyStrings() {
        return new Splitter(pattern, trimResults, true, limit);
    }

    public Splitter limit(int limit) {
        Preconditions.checkArgument(limit > 0, "limit must be > 0: %s", limit);
        return new Splitter(pattern, trimResults, omitEmptyStrings, limit);
    }

    public Iterable<String> split(CharSequence sequence) {
        return splitToList(sequence);
    }

    public List<String> splitToList(CharSequence sequence) {
        Preconditions.checkNotNull(sequence, "sequence");
        String input = sequence.toString();
        String[] raw = pattern.split(input, limit);
        List<String> result = new ArrayList<>(raw.length);
        for (String part : raw) {
            addPart(result, part);
        }
        return Collections.unmodifiableList(result);
    }

    private void addPart(List<String> result, String part) {
        String value = trimResults ? part.trim() : part;
        if (!omitEmptyStrings || !value.isEmpty()) {
            result.add(value);
        }
    }

    @Override
    public String toString() {
        return "Splitter{pattern=" + pattern + "}";
    }
}
