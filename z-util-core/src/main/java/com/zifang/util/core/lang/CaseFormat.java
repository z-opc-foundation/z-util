package com.zifang.util.core.lang;

import java.util.ArrayList;
import java.util.List;

/**
 * 命名风格转换（对标 Guava CaseFormat）。
 * <p>
 * 支持 {@code foo-bar} / {@code foo_bar} / {@code FOO_BAR} / {@code fooBar} / {@code FooBar} 互转。
 */
public enum CaseFormat {

    LOWER_HYPHEN('-') {
        @Override
        String normalizeWord(String word) {
            return toLowerCaseAscii(word);
        }

        @Override
        List<String> words(String s) {
            return splitOn(s, '-');
        }
    },

    LOWER_UNDERSCORE('_') {
        @Override
        String normalizeWord(String word) {
            return toLowerCaseAscii(word);
        }

        @Override
        List<String> words(String s) {
            return splitOn(s, '_');
        }
    },

    UPPER_UNDERSCORE('_') {
        @Override
        String normalizeWord(String word) {
            return toUpperCaseAscii(word);
        }

        @Override
        List<String> words(String s) {
            return splitOn(s, '_');
        }
    },

    LOWER_CAMEL('-') {
        @Override
        String normalizeWord(String word) {
            return toLowerCaseAscii(word);
        }

        @Override
        List<String> words(String s) {
            return splitCamel(s);
        }
    },

    UPPER_CAMEL('-') {
        @Override
        String normalizeWord(String word) {
            return toUpperCaseAscii(word);
        }

        @Override
        List<String> words(String s) {
            return splitCamel(s);
        }
    };

    private final char wordBoundary;

    CaseFormat(char wordBoundary) {
        this.wordBoundary = wordBoundary;
    }

    abstract String normalizeWord(String word);

    abstract List<String> words(String s);

    public String to(CaseFormat format, String str) {
        Preconditions.checkNotNull(format, "format");
        Preconditions.checkNotNull(str, "str");
        if (format == this) {
            return str;
        }
        List<String> parts = words(str);
        StringBuilder sb = new StringBuilder(str.length() + 4 * parts.size());
        boolean first = true;
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            String normalized = format.normalizeWord(part);
            if (!first && format == LOWER_CAMEL) {
                sb.append(Character.toUpperCase(normalized.charAt(0))).append(normalized.substring(1));
            } else if (!first && format == UPPER_CAMEL) {
                sb.append(Character.toUpperCase(normalized.charAt(0))).append(normalized.substring(1).toLowerCase());
            } else if (!first && (format == LOWER_HYPHEN || format == LOWER_UNDERSCORE || format == UPPER_UNDERSCORE)) {
                sb.append(format.wordBoundary).append(normalized);
            } else {
                if (format == LOWER_CAMEL || format == UPPER_CAMEL) {
                    if (format == LOWER_CAMEL) {
                        sb.append(normalized);
                    } else {
                        sb.append(Character.toUpperCase(normalized.charAt(0))).append(normalized.substring(1).toLowerCase());
                    }
                } else {
                    sb.append(normalized);
                }
            }
            first = false;
        }
        return sb.toString();
    }

    private static List<String> splitOn(String s, char delimiter) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == delimiter) {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        out.add(s.substring(start));
        return out;
    }

    private static List<String> splitCamel(String s) {
        List<String> out = new ArrayList<>();
        if (s.isEmpty()) {
            out.add("");
            return out;
        }
        int start = 0;
        for (int i = 1; i < s.length(); i++) {
            char prev = s.charAt(i - 1);
            char cur = s.charAt(i);
            boolean boundary = (Character.isLowerCase(prev) && Character.isUpperCase(cur))
                    || (Character.isUpperCase(prev) && Character.isUpperCase(cur)
                    && i + 1 < s.length() && Character.isLowerCase(s.charAt(i + 1)))
                    || (!Character.isLetterOrDigit(prev) && Character.isLetterOrDigit(cur));
            if (boundary) {
                out.add(s.substring(start, i));
                start = i;
            }
        }
        out.add(s.substring(start));
        return out;
    }

    private static String toLowerCaseAscii(String s) {
        return s.toLowerCase(java.util.Locale.ROOT);
    }

    private static String toUpperCaseAscii(String s) {
        return s.toUpperCase(java.util.Locale.ROOT);
    }
}
