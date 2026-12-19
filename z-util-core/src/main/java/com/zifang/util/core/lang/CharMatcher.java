package com.zifang.util.core.lang;

import java.util.BitSet;

/**
 * 字符匹配器（对标 Guava CharMatcher）：常见字符类别判定与 trim / collapse / remove / retain 变换。
 */
public abstract class CharMatcher {

    public static final CharMatcher WHITESPACE = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return Character.isWhitespace(c);
        }
    };

    public static final CharMatcher DIGIT = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return c >= '0' && c <= '9';
        }
    };

    public static final CharMatcher JAVA_DIGIT = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return Character.isDigit(c);
        }
    };

    public static final CharMatcher JAVA_LETTER = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return Character.isLetter(c);
        }
    };

    public static final CharMatcher JAVA_LETTER_OR_DIGIT = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return Character.isLetterOrDigit(c);
        }
    };

    public static final CharMatcher JAVA_UPPER_CASE = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return Character.isUpperCase(c);
        }
    };

    public static final CharMatcher JAVA_LOWER_CASE = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return Character.isLowerCase(c);
        }
    };

    public static final CharMatcher ASCII = inRange('\u0000', '\u007f');

    public static final CharMatcher ANY = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return true;
        }
    };

    public static final CharMatcher NONE = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return false;
        }
    };

    public static final CharMatcher INVISIBLE = new CharMatcher() {
        @Override
        public boolean matches(char c) {
            return Character.isWhitespace(c) || c == '\u0000' || c == '\u00ad' || c == '\u200b';
        }
    };

    protected CharMatcher() {
    }

    public static CharMatcher is(char match) {
        return new CharMatcher() {
            @Override
            public boolean matches(char c) {
                return c == match;
            }
        };
    }

    public static CharMatcher isNot(char match) {
        return new CharMatcher() {
            @Override
            public boolean matches(char c) {
                return c != match;
            }
        };
    }

    public static CharMatcher anyOf(CharSequence sequence) {
        Preconditions.checkNotNull(sequence, "sequence");
        final char[] chars = sequence.toString().toCharArray();
        return new CharMatcher() {
            @Override
            public boolean matches(char c) {
                for (char candidate : chars) {
                    if (c == candidate) {
                        return true;
                    }
                }
                return false;
            }
        };
    }

    public static CharMatcher noneOf(CharSequence sequence) {
        return anyOf(sequence).negate();
    }

    public static CharMatcher inRange(char startInclusive, char endInclusive) {
        Preconditions.checkArgument(endInclusive >= startInclusive, "Invalid range: %s..%s", startInclusive, endInclusive);
        return new CharMatcher() {
            @Override
            public boolean matches(char c) {
                return c >= startInclusive && c <= endInclusive;
            }
        };
    }

    public abstract boolean matches(char c);

    public CharMatcher negate() {
        final CharMatcher self = this;
        return new CharMatcher() {
            @Override
            public boolean matches(char c) {
                return !self.matches(c);
            }
        };
    }

    public CharMatcher and(CharMatcher other) {
        Preconditions.checkNotNull(other, "other");
        final CharMatcher self = this;
        return new CharMatcher() {
            @Override
            public boolean matches(char c) {
                return self.matches(c) && other.matches(c);
            }
        };
    }

    public CharMatcher or(CharMatcher other) {
        Preconditions.checkNotNull(other, "other");
        final CharMatcher self = this;
        return new CharMatcher() {
            @Override
            public boolean matches(char c) {
                return self.matches(c) || other.matches(c);
            }
        };
    }

    public boolean matchesAllOf(CharSequence sequence) {
        for (int i = 0; i < sequence.length(); i++) {
            if (!matches(sequence.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public boolean matchesAnyOf(CharSequence sequence) {
        return !matchesNoneOf(sequence);
    }

    public boolean matchesNoneOf(CharSequence sequence) {
        return indexIn(sequence) == -1;
    }

    public int indexIn(CharSequence sequence) {
        return indexIn(sequence, 0);
    }

    public int indexIn(CharSequence sequence, int start) {
        Preconditions.checkPositionIndex(start, sequence.length(), "start");
        for (int i = start; i < sequence.length(); i++) {
            if (matches(sequence.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    public int lastIndexIn(CharSequence sequence) {
        for (int i = sequence.length() - 1; i >= 0; i--) {
            if (matches(sequence.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    public String removeFrom(CharSequence sequence) {
        String string = sequence.toString();
        int pos = indexIn(string);
        if (pos == -1) {
            return string;
        }
        StringBuilder result = new StringBuilder(string.length());
        result.append(string, 0, pos);
        for (int i = pos + 1; i < string.length(); i++) {
            char c = string.charAt(i);
            if (!matches(c)) {
                result.append(c);
            }
        }
        return result.toString();
    }

    public String retainFrom(CharSequence sequence) {
        return negate().removeFrom(sequence);
    }

    public String replaceFrom(CharSequence sequence, char replacement) {
        String string = sequence.toString();
        StringBuilder result = new StringBuilder(string.length());
        for (int i = 0; i < string.length(); i++) {
            char c = string.charAt(i);
            result.append(matches(c) ? replacement : c);
        }
        return result.toString();
    }

    public String replaceFrom(CharSequence sequence, CharSequence replacement) {
        String string = sequence.toString();
        StringBuilder result = new StringBuilder(string.length());
        for (int i = 0; i < string.length(); i++) {
            char c = string.charAt(i);
            if (matches(c)) {
                result.append(replacement);
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }

    public String trimFrom(CharSequence sequence) {
        int first = 0;
        int last = sequence.length();
        while (first < last && matches(sequence.charAt(first))) {
            first++;
        }
        while (first < last && matches(sequence.charAt(last - 1))) {
            last--;
        }
        return sequence.subSequence(first, last).toString();
    }

    public String trimLeadingFrom(CharSequence sequence) {
        int first = 0;
        int last = sequence.length();
        while (first < last && matches(sequence.charAt(first))) {
            first++;
        }
        return sequence.subSequence(first, last).toString();
    }

    public String trimTrailingFrom(CharSequence sequence) {
        int first = 0;
        int last = sequence.length();
        while (first < last && matches(sequence.charAt(last - 1))) {
            last--;
        }
        return sequence.subSequence(first, last).toString();
    }

    public String collapseFrom(CharSequence sequence, char replacement) {
        StringBuilder result = new StringBuilder(sequence.length());
        boolean lastWasMatch = false;
        for (int i = 0; i < sequence.length(); i++) {
            char c = sequence.charAt(i);
            if (matches(c)) {
                if (!lastWasMatch) {
                    result.append(replacement);
                }
                lastWasMatch = true;
            } else {
                result.append(c);
                lastWasMatch = false;
            }
        }
        return result.toString();
    }

    public int countIn(CharSequence sequence) {
        int count = 0;
        for (int i = 0; i < sequence.length(); i++) {
            if (matches(sequence.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    public BitSet matchesToBitSet(CharSequence sequence) {
        BitSet bits = new BitSet(sequence.length());
        for (int i = 0; i < sequence.length(); i++) {
            if (matches(sequence.charAt(i))) {
                bits.set(i);
            }
        }
        return bits;
    }
}
