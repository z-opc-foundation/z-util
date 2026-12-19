package com.zifang.util.core.lang;

import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;

/**
 * 字符串拼接器（对标 Guava Joiner）：不可变、线程安全。
 * <p>
 * 用法：{@code Joiner.on(',').skipNulls().join(list)}
 */
public final class Joiner {

    private final String separator;

    private final boolean skipNulls;

    private final String nullText;

    private final String keyValueSeparator;

    private Joiner(String separator, boolean skipNulls, String nullText, String keyValueSeparator) {
        this.separator = separator;
        this.skipNulls = skipNulls;
        this.nullText = nullText;
        this.keyValueSeparator = keyValueSeparator;
    }

    public static Joiner on(String separator) {
        Preconditions.checkNotNull(separator, "separator");
        return new Joiner(separator, false, null, null);
    }

    public static Joiner on(char separator) {
        return new Joiner(String.valueOf(separator), false, null, null);
    }

    public Joiner skipNulls() {
        if (nullText != null) {
            throw new UnsupportedOperationException("already configured with useForNull()");
        }
        return new Joiner(separator, true, null, keyValueSeparator);
    }

    public Joiner useForNull(String nullText) {
        Preconditions.checkNotNull(nullText, "nullText");
        if (skipNulls) {
            throw new UnsupportedOperationException("already configured with skipNulls()");
        }
        return new Joiner(separator, false, nullText, keyValueSeparator);
    }

    public Joiner withKeyValueSeparator(String keyValueSeparator) {
        Preconditions.checkNotNull(keyValueSeparator, "keyValueSeparator");
        return new Joiner(separator, skipNulls, nullText, keyValueSeparator);
    }

    public String join(Iterable<?> parts) {
        return join(parts == null ? null : parts.iterator());
    }

    public String join(Iterator<?> parts) {
        Preconditions.checkNotNull(parts, "parts");
        StringBuilder sb = new StringBuilder();
        appendTo(sb, parts);
        return sb.toString();
    }

    public String join(Object[] parts) {
        Preconditions.checkNotNull(parts, "parts");
        return join(Arrays.asList(parts));
    }

    public String join(Map<?, ?> map) {
        Preconditions.checkNotNull(map, "map");
        if (keyValueSeparator == null) {
            throw new UnsupportedOperationException("Map joining requires withKeyValueSeparator()");
        }
        StringBuilder sb = new StringBuilder();
        appendTo(sb, map.entrySet().iterator());
        return sb.toString();
    }

    public StringBuilder appendTo(StringBuilder builder, Iterable<?> parts) {
        Preconditions.checkNotNull(builder, "builder");
        Preconditions.checkNotNull(parts, "parts");
        return appendTo(builder, parts.iterator());
    }

    public StringBuilder appendTo(StringBuilder builder, Iterator<?> parts) {
        Preconditions.checkNotNull(builder, "builder");
        Preconditions.checkNotNull(parts, "parts");
        boolean first = true;
        while (parts.hasNext()) {
            Object part = parts.next();
            if (part == null) {
                if (skipNulls) {
                    continue;
                }
                if (nullText != null) {
                    part = nullText;
                }
            }
            if (!first) {
                builder.append(separator);
            }
            first = false;
            if (part instanceof Map.Entry && keyValueSeparator != null) {
                Map.Entry<?, ?> entry = (Map.Entry<?, ?>) part;
                builder.append(entry.getKey()).append(keyValueSeparator).append(entry.getValue());
            } else {
                builder.append(part);
            }
        }
        return builder;
    }

    public String join(Object first, Object second, Object... rest) {
        Preconditions.checkNotNull(first, "first");
        Preconditions.checkNotNull(second, "second");
        Preconditions.checkNotNull(rest, "rest");
        StringBuilder sb = new StringBuilder();
        sb.append(first).append(separator).append(second);
        for (Object o : rest) {
            sb.append(separator).append(o);
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return "Joiner{separator=" + separator + "}";
    }
}
