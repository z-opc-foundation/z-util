package com.zifang.util.core.lang;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuavaLangUtilTest {

    @Test
    void 前置条件校验与消息格式化() {
        assertEquals(1, Preconditions.checkNotNull(1));
        assertEquals(5, Preconditions.checkElementIndex(5, 6));
        assertEquals(6, Preconditions.checkPositionIndex(6, 6));
        Preconditions.checkPositionIndexes(0, 6, 6);
        IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
                () -> Preconditions.checkArgument(false, "x=%s y=%s", 1, 2));
        assertEquals("x=1 y=2", e1.getMessage());
        IllegalStateException e2 = assertThrows(IllegalStateException.class,
                () -> Preconditions.checkState(false, () -> "state bad"));
        assertEquals("state bad", e2.getMessage());
        assertThrows(NullPointerException.class, () -> Preconditions.checkNotNull(null, "npe %s", "msg"));
        assertThrows(IndexOutOfBoundsException.class, () -> Preconditions.checkElementIndex(6, 6));
        assertThrows(IndexOutOfBoundsException.class, () -> Preconditions.checkPositionIndex(-1, 6));
        assertThrows(IndexOutOfBoundsException.class, () -> Preconditions.checkPositionIndexes(3, 2, 6));
    }

    @Test
    void 字符串辅助与宽松格式化() {
        assertEquals("", Strings.nullToEmpty(null));
        assertEquals("a", Strings.nullToEmpty("a"));
        assertNull(Strings.emptyToNull(""));
        assertNull(Strings.emptyToNull(null));
        assertEquals("a", Strings.emptyToNull("a"));
        assertTrue(Strings.isNullOrEmpty(null));
        assertTrue(Strings.isNullOrEmpty(""));
        assertFalse(Strings.isNullOrEmpty(" "));
        assertEquals("0012", Strings.padStart("12", 4, '0'));
        assertEquals("12  ", Strings.padEnd("12", 4, ' '));
        assertEquals("12", Strings.padStart("12", 2, '0'));
        assertEquals("", Strings.repeat("a", 0));
        assertEquals("aaa", Strings.repeat("a", 3));
        assertEquals("abc", Strings.repeat("abc", 1));
        assertThrows(IllegalArgumentException.class, () -> Strings.repeat("a", -1));
        assertEquals("pre", Strings.commonPrefix("prefix", "prelude"));
        assertEquals("fix", Strings.commonSuffix("prefix", "suffix"));
        assertEquals("", Strings.commonPrefix("a", "b"));
        assertEquals(" 1 arg1 [2, 3]", Strings.lenientFormat(" %s arg1", 1, 2, 3));
        assertEquals("x=1 y=%s", Strings.lenientFormat("x=%s y=%s", 1));
        assertEquals("no placeholders [a, b]", Strings.lenientFormat("no placeholders", "a", "b"));
        assertEquals("plain", Strings.lenientFormat("plain"));
        assertEquals("null", Strings.lenientFormat(null));
    }

    @Test
    void 拼接器支持跳过空值与空值替换() {
        List<String> parts = Arrays.asList("a", null, "b");
        assertEquals("a,b", Joiner.on(',').skipNulls().join(parts));
        assertEquals("a,null,b", Joiner.on(",").useForNull("null").join(parts));
        assertEquals("a b", Joiner.on(' ').join(Arrays.asList("a", "b")));
        assertEquals("a", Joiner.on(',').join(Collections.singletonList("a")));
        assertEquals("", Joiner.on(',').join(Collections.emptyList()));
        assertEquals("1,2,3", Joiner.on(',').join(Arrays.asList(1, 2, 3)));
        assertEquals("x-1;y-2", Joiner.on(';').withKeyValueSeparator("-").join(new java.util.LinkedHashMap<String, Integer>() {{
            put("x", 1);
            put("y", 2);
        }}));
        assertThrows(UnsupportedOperationException.class, () -> Joiner.on(',').join(Collections.singletonMap("a", 1)));
        assertThrows(UnsupportedOperationException.class, () -> Joiner.on(',').skipNulls().useForNull("x"));
        assertThrows(UnsupportedOperationException.class, () -> Joiner.on(',').useForNull("x").skipNulls());
        assertEquals("a-b-c", Joiner.on('-').join("a", "b", "c"));
        StringBuilder sb = new StringBuilder("pre: ");
        Joiner.on(',').skipNulls().appendTo(sb, Arrays.asList("a", null, "b"));
        assertEquals("pre: a,b", sb.toString());
        assertEquals("a,b", Joiner.on(',').join(Arrays.asList("a", "b").iterator()));
    }

    @Test
    void 拆分器支持裁剪忽略空串与限制段数() {
        assertEquals(Arrays.asList("a", "b", "c"), Splitter.on(',').splitToList("a,b,c"));
        assertEquals(Arrays.asList("a", "b", "c"), Splitter.on(",").trimResults().splitToList(" a , b , c "));
        assertEquals(Arrays.asList("a", "b"), Splitter.on(',').omitEmptyStrings().splitToList("a,,b,"));
        assertEquals(Arrays.asList("a", "b,c,d"), Splitter.on(',').limit(2).splitToList("a,b,c,d"));
        assertEquals(Arrays.asList("a", "b", "c"), Splitter.onPattern("\\s+").splitToList("a  b   c"));
        assertEquals(Arrays.asList(), Splitter.on(',').omitEmptyStrings().splitToList(""));
        assertEquals(Arrays.asList(""), Splitter.on(',').splitToList(""));
        assertThrows(IllegalArgumentException.class, () -> Splitter.on(""));
        assertThrows(IllegalArgumentException.class, () -> Splitter.on(',').limit(0));
        List<String> out = new ArrayList<>();
        for (String s : Splitter.on(';').split("1;2")) {
            out.add(s);
        }
        assertEquals(Arrays.asList("1", "2"), out);
    }

    @Test
    void 命名风格互转() {
        assertEquals("foo_bar", CaseFormat.LOWER_HYPHEN.to(CaseFormat.LOWER_UNDERSCORE, "foo-bar"));
        assertEquals("fooBar", CaseFormat.LOWER_UNDERSCORE.to(CaseFormat.LOWER_CAMEL, "foo_bar"));
        assertEquals("FooBar", CaseFormat.LOWER_HYPHEN.to(CaseFormat.UPPER_CAMEL, "foo-bar"));
        assertEquals("FOO_BAR", CaseFormat.LOWER_CAMEL.to(CaseFormat.UPPER_UNDERSCORE, "fooBar"));
        assertEquals("foo-bar", CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_HYPHEN, "FooBar"));
        assertEquals("foo_bar", CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_UNDERSCORE, "FooBar"));
        assertEquals("XmlHttp", CaseFormat.UPPER_UNDERSCORE.to(CaseFormat.UPPER_CAMEL, "XML_HTTP"));
        assertEquals("foo-bar", CaseFormat.LOWER_HYPHEN.to(CaseFormat.LOWER_HYPHEN, "foo-bar"));
    }

    @Test
    void 供应器记忆化与过期() throws Exception {
        AtomicInteger counter = new AtomicInteger();
        java.util.function.Supplier<Integer> memo = Suppliers.memoize(counter::incrementAndGet);
        assertEquals(1, memo.get().intValue());
        assertEquals(1, memo.get().intValue());
        assertEquals(1, counter.get());
        assertEquals("x", Suppliers.ofInstance("x").get());
        String composed = Suppliers.compose((String s) -> s + "!", () -> "hi").get();
        assertEquals("hi!", composed);
        AtomicInteger expCounter = new AtomicInteger();
        java.util.function.Supplier<Integer> exp = Suppliers.memoizeWithExpiration(expCounter::incrementAndGet, 30, TimeUnit.MILLISECONDS);
        assertEquals(1, exp.get().intValue());
        assertEquals(1, exp.get().intValue());
        Thread.sleep(45);
        assertEquals(2, exp.get().intValue());
        assertEquals("v", Suppliers.synchronizedSupplier(() -> "v").get());
    }

    @Test
    void 对象辅助与toStringHelper() {
        assertEquals("b", MoreObjects.firstNonNull(null, "b"));
        assertEquals("a", MoreObjects.firstNonNull("a", "b"));
        String s = MoreObjects.toStringHelper("Cfg").add("host", "h").add("port", 80).toString();
        assertEquals("Cfg{host=h, port=80}", s);
        String omitted = MoreObjects.toStringHelper("Cfg").omitNullValues().add("host", "h").add("ext", null).add("port", 80).toString();
        assertEquals("Cfg{host=h, port=80}", omitted);
        String withNull = MoreObjects.toStringHelper(GuavaLangUtilTest.class).add("ext", (Object) null).toString();
        assertEquals("GuavaLangUtilTest{ext=null}", withNull);
    }

    @Test
    void 字符匹配器各类变换() {
        assertTrue(CharMatcher.WHITESPACE.matches(' '));
        assertTrue(CharMatcher.DIGIT.matches('9'));
        assertFalse(CharMatcher.DIGIT.matches('a'));
        assertEquals("abc", CharMatcher.WHITESPACE.removeFrom(" a b c "));
        assertEquals("abc", CharMatcher.WHITESPACE.trimFrom("  abc  "));
        assertEquals("abc  ", CharMatcher.WHITESPACE.trimLeadingFrom("  abc  "));
        assertEquals("  abc", CharMatcher.WHITESPACE.trimTrailingFrom("  abc  "));
        assertEquals("a b", CharMatcher.WHITESPACE.collapseFrom("a   b", ' '));
        assertEquals("123", CharMatcher.DIGIT.retainFrom("a1b2c3"));
        assertEquals("a-b-c-", CharMatcher.DIGIT.replaceFrom("a1b2c3", '-'));
        assertEquals("a*b*c*", CharMatcher.DIGIT.replaceFrom("a1b2c3", "*"));
        assertEquals(3, CharMatcher.DIGIT.countIn("a1b2c3"));
        assertEquals(2, CharMatcher.DIGIT.indexIn("ab3"));
        assertEquals(-1, CharMatcher.DIGIT.indexIn("abc"));
        assertEquals(3, CharMatcher.DIGIT.lastIndexIn("a1b2c"));
        assertTrue(CharMatcher.anyOf("xyz").matchesAllOf("xxyyzz"));
        assertTrue(CharMatcher.anyOf("xyz").matchesAnyOf("abcx"));
        assertTrue(CharMatcher.anyOf("xyz").matchesNoneOf("abc"));
        assertTrue(CharMatcher.inRange('a', 'c').matches('b'));
        assertTrue(CharMatcher.is('a').matches('a'));
        assertTrue(CharMatcher.isNot('a').matches('b'));
        assertTrue(CharMatcher.ASCII.negate().matches('\u00e9'));
        assertTrue(CharMatcher.JAVA_LETTER.and(CharMatcher.JAVA_LOWER_CASE).matches('a'));
        assertTrue(CharMatcher.JAVA_LETTER.or(CharMatcher.DIGIT).matches('3'));
        assertTrue(CharMatcher.NONE.negate().matches('a'));
        assertEquals(2, CharMatcher.DIGIT.matchesToBitSet("a1b2").cardinality());
        assertThrows(IllegalArgumentException.class, () -> CharMatcher.inRange('z', 'a'));
    }

    @Test
    void 链式比较器首次差异即短路() {
        int r = ComparisonChain.start()
                .compare(1, 2)
                .compare("a", "b")
                .compare(100, 1)
                .result();
        assertTrue(r < 0);
        assertEquals(0, ComparisonChain.start().compare(1, 1).compare("a", "a").compare(1L, 1L).compare(1.0, 1.0).result());
        assertEquals(-1, ComparisonChain.start().compare(1, 2).compare("b", "a").result());
        assertEquals(1, ComparisonChain.start().compareFalseFirst(true, false).result());
        assertEquals(0, ComparisonChain.start().compare(null, null).result());
        assertEquals(-1, ComparisonChain.start().compare(null, "a").result());
        assertEquals(1, ComparisonChain.start().compare("a", null).result());
        assertEquals(0, ComparisonChain.start().compare("A", "a", String::compareToIgnoreCase).result());
        assertEquals(-1, ComparisonChain.start().compare("A", "b", String::compareToIgnoreCase).result());
        assertEquals(1, ComparisonChain.start().compare(2, 1).result());
        assertEquals(-1, ComparisonChain.start().compareFalseFirst(false, true).result());
    }

    @Test
    void 整数饱和运算与除法舍入() {
        assertEquals(Integer.MAX_VALUE, IntMath.saturatedAdd(Integer.MAX_VALUE, 1));
        assertEquals(Integer.MIN_VALUE, IntMath.saturatedSubtract(Integer.MIN_VALUE, 1));
        assertEquals(Integer.MAX_VALUE, IntMath.saturatedMultiply(Integer.MAX_VALUE, 2));
        assertEquals(1024, IntMath.saturatedPow(2, 10));
        assertEquals(Integer.MAX_VALUE, IntMath.saturatedPow(2, 31));
        assertEquals(Integer.MIN_VALUE, IntMath.saturatedPow(-2, 31));
        assertEquals(1, IntMath.saturatedPow(2, 0));
        assertEquals(-8, IntMath.saturatedPow(-2, 3));
        assertEquals(4, IntMath.saturatedPow(-2, 2));
        assertEquals(1, IntMath.saturatedPow(-1, 2));
        assertEquals(-1, IntMath.saturatedPow(-1, 3));
        assertEquals(2, IntMath.divide(5, 2, java.math.RoundingMode.DOWN));
        assertEquals(3, IntMath.divide(5, 2, java.math.RoundingMode.UP));
        assertEquals(3, IntMath.divide(5, 2, java.math.RoundingMode.CEILING));
        assertEquals(-3, IntMath.divide(-5, 2, java.math.RoundingMode.FLOOR));
        assertEquals(3, IntMath.divide(5, 2, java.math.RoundingMode.HALF_UP));
        assertEquals(2, IntMath.divide(5, 2, java.math.RoundingMode.HALF_DOWN));
        assertEquals(2, IntMath.divide(5, 2, java.math.RoundingMode.HALF_EVEN));
        assertEquals(4, IntMath.divide(7, 2, java.math.RoundingMode.HALF_EVEN));
        assertEquals(-3, IntMath.divide(-5, 2, java.math.RoundingMode.HALF_UP));
        assertEquals(2, IntMath.divide(4, 2, java.math.RoundingMode.UNNECESSARY));
        assertThrows(IllegalArgumentException.class, () -> IntMath.divide(5, 0, java.math.RoundingMode.DOWN));
        assertThrows(IllegalArgumentException.class, () -> IntMath.divide(5, 2, java.math.RoundingMode.UNNECESSARY));
        assertThrows(IllegalArgumentException.class, () -> IntMath.saturatedPow(2, -1));
    }

    @Test
    void 长整数饱和运算与除法舍入() {
        assertEquals(Long.MAX_VALUE, LongMath.saturatedAdd(Long.MAX_VALUE, 1));
        assertEquals(Long.MIN_VALUE, LongMath.saturatedSubtract(Long.MIN_VALUE, 1));
        assertEquals(Long.MAX_VALUE, LongMath.saturatedMultiply(Long.MAX_VALUE, 2));
        assertEquals(1024L, LongMath.saturatedPow(2L, 10));
        assertEquals(Long.MAX_VALUE, LongMath.saturatedPow(2L, 100));
        assertEquals(Long.MAX_VALUE, LongMath.saturatedPow(2L, Integer.MAX_VALUE));
        assertEquals(Long.MIN_VALUE, LongMath.saturatedPow(Long.MIN_VALUE, 1));
        assertEquals(Long.MIN_VALUE, LongMath.saturatedPow(-2L, 63));
        assertEquals(2L, LongMath.divide(5L, 2L, java.math.RoundingMode.DOWN));
        assertEquals(3L, LongMath.divide(5L, 2L, java.math.RoundingMode.UP));
        assertEquals(3L, LongMath.divide(5L, 2L, java.math.RoundingMode.HALF_UP));
        assertEquals(2L, LongMath.divide(5L, 2L, java.math.RoundingMode.HALF_DOWN));
        assertEquals(2L, LongMath.divide(5L, 2L, java.math.RoundingMode.HALF_EVEN));
        assertEquals(4L, LongMath.divide(7L, 2L, java.math.RoundingMode.HALF_EVEN));
        assertEquals(-3L, LongMath.divide(-5L, 2L, java.math.RoundingMode.HALF_UP));
        assertThrows(IllegalArgumentException.class, () -> LongMath.divide(5L, 0L, java.math.RoundingMode.DOWN));
        assertThrows(IllegalArgumentException.class, () -> LongMath.saturatedPow(2L, -1));
    }
}
