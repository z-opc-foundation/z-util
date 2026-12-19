package com.zifang.util.core.lang;

/**
 * 字符串辅助方法（对标 Guava Strings），补充 {@link StringUtil} 未覆盖的判空/填充/公共前后缀/模板格式化能力。
 */
public final class Strings {

    private Strings() {
    }

    public static String nullToEmpty(String string) {
        return string == null ? "" : string;
    }

    public static String emptyToNull(String string) {
        return isNullOrEmpty(string) ? null : string;
    }

    public static boolean isNullOrEmpty(String string) {
        return string == null || string.isEmpty();
    }

    public static String padStart(String string, int minLength, char padChar) {
        Preconditions.checkNotNull(string);
        if (string.length() >= minLength) {
            return string;
        }
        StringBuilder sb = new StringBuilder(minLength);
        for (int i = string.length(); i < minLength; i++) {
            sb.append(padChar);
        }
        sb.append(string);
        return sb.toString();
    }

    public static String padEnd(String string, int minLength, char padChar) {
        Preconditions.checkNotNull(string);
        if (string.length() >= minLength) {
            return string;
        }
        StringBuilder sb = new StringBuilder(minLength);
        sb.append(string);
        for (int i = string.length(); i < minLength; i++) {
            sb.append(padChar);
        }
        return sb.toString();
    }

    public static String repeat(String string, int count) {
        Preconditions.checkNotNull(string);
        if (count <= 1) {
            Preconditions.checkArgument(count >= 0, "invalid count: %s", count);
            return count == 0 ? "" : string;
        }
        int len = string.length();
        long longSize = (long) len * count;
        Preconditions.checkArgument(longSize <= Integer.MAX_VALUE, "repeated string is too long: %s", longSize);
        int size = (int) longSize;
        StringBuilder sb = new StringBuilder(size);
        for (int i = 0; i < count; i++) {
            sb.append(string);
        }
        return sb.toString();
    }

    public static String commonPrefix(String a, String b) {
        Preconditions.checkNotNull(a);
        Preconditions.checkNotNull(b);
        int maxPrefixLength = Math.min(a.length(), b.length());
        int p = 0;
        while (p < maxPrefixLength && a.charAt(p) == b.charAt(p)) {
            p++;
        }
        if (validSurrogatePairAt(a, p - 1) || validSurrogatePairAt(b, p - 1)) {
            p--;
        }
        return a.substring(0, p);
    }

    public static String commonSuffix(String a, String b) {
        Preconditions.checkNotNull(a);
        Preconditions.checkNotNull(b);
        int maxSuffixLength = Math.min(a.length(), b.length());
        int s = 0;
        while (s < maxSuffixLength && a.charAt(a.length() - s - 1) == b.charAt(b.length() - s - 1)) {
            s++;
        }
        if (validSurrogatePairAt(a, a.length() - s - 1) || validSurrogatePairAt(b, b.length() - s - 1)) {
            s--;
        }
        return a.substring(a.length() - s);
    }

    private static boolean validSurrogatePairAt(CharSequence string, int index) {
        return index >= 0 && index <= string.length() - 2
                && Character.isHighSurrogate(string.charAt(index))
                && Character.isLowSurrogate(string.charAt(index + 1));
    }

    /**
     * 把模板中的 {@code %s} 依次替换为参数；参数不足的占位符保持原样，多余参数以 {@code [a, b]} 追加。
     */
    public static String lenientFormat(String template, Object... args) {
        if (template == null) {
            return "null";
        }
        if (args == null || args.length == 0) {
            return template;
        }
        int len = template.length();
        StringBuilder sb = new StringBuilder(len + 16 * (args.length + 1));
        int placeholderStart = 0;
        int argIndex = 0;
        while (argIndex < args.length) {
            int idx = template.indexOf("%s", placeholderStart);
            if (idx == -1) {
                break;
            }
            sb.append(template, placeholderStart, idx).append(args[argIndex++]);
            placeholderStart = idx + 2;
        }
        sb.append(template, placeholderStart, len);
        if (argIndex < args.length) {
            sb.append(" [").append(args[argIndex++]);
            while (argIndex < args.length) {
                sb.append(", ").append(args[argIndex++]);
            }
            sb.append(']');
        }
        return sb.toString();
    }
}
