package com.zifang.util.core.lang;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * StringUtilTest类。
 */
public class StringUtilTest {
    @Test
    /**
     * isBlank方法。
     */
    public void isBlank() {
        assertTrue(StringUtil.isBlank(null));
        assertTrue(StringUtil.isBlank(""));
        assertTrue(StringUtil.isBlank("   "));
        assertFalse(StringUtil.isBlank("Hello"));
        assertFalse(StringUtil.isBlank(" Hello "));
    }

    @Test
    public void trimToNull() {
        assertNull(StringUtil.trimToNull(null));
        assertNull(StringUtil.trimToNull(""));
        assertNull(StringUtil.trimToNull("   "));
        assertEquals("abc", StringUtil.trimToNull(" abc "));
    }

    @Test
    public void trimPreservesNullKeepsEmpty() {
        assertNull(StringUtil.trim(null));
        assertEquals("", StringUtil.trim(""));
        assertEquals("", StringUtil.trim("   "));
        assertEquals("abc", StringUtil.trim(" abc "));
        assertEquals("abc", StringUtil.trim("\t abc \n"));
    }

    @Test
    public void trimUpperAndLowerCasePreserveNull() {
        assertNull(StringUtil.trimUpperCase(null));
        assertEquals("", StringUtil.trimUpperCase("   "));
        assertEquals("ABC", StringUtil.trimUpperCase(" abc "));
        assertEquals("ABC", StringUtil.trimUpperCase(" abc ", java.util.Locale.ROOT));
        assertNull(StringUtil.trimLowerCase(null));
        assertEquals("", StringUtil.trimLowerCase("   "));
        assertEquals("abc", StringUtil.trimLowerCase(" ABC "));
        assertEquals("abc", StringUtil.trimLowerCase(" ABC ", java.util.Locale.ROOT));
    }

    @Test
    public void trimToEmpty() {
        assertEquals("", StringUtil.trimToEmpty(null));
        assertEquals("", StringUtil.trimToEmpty("   "));
        assertEquals("abc", StringUtil.trimToEmpty(" abc "));
    }

    @Test
    public void nullToEmpty() {
        assertEquals("", StringUtil.nullToEmpty(null));
        assertEquals("", StringUtil.nullToEmpty(""));
        assertEquals(" abc ", StringUtil.nullToEmpty(" abc "));
    }

    @Test
    public void csvEscapeAndMarkdownCell() {
        assertEquals("", StringUtil.csvEscape(null));
        assertEquals("plain", StringUtil.csvEscape("plain"));
        assertEquals("\"a,b\"", StringUtil.csvEscape("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", StringUtil.csvEscape("say \"hi\""));
        assertEquals("\"line\nnext\"", StringUtil.csvEscape("line\nnext"));
        assertEquals("\"cr\rnext\"", StringUtil.csvEscape("cr\rnext"));

        assertEquals("", StringUtil.markdownCell(null));
        assertEquals("a\\|b", StringUtil.markdownCell("a|b"));
        assertEquals("one two", StringUtil.markdownCell("one\ntwo"));
    }

    @Test
    public void rootCauseAndRootMessage() {
        Throwable root = new IllegalStateException("deep boom");
        Throwable wrapped = new RuntimeException("outer", new RuntimeException("mid", root));
        assertSame(root, ExceptionUtil.rootCause(wrapped));
        assertEquals("deep boom", ExceptionUtil.rootMessage(wrapped));
        assertEquals("boom", ExceptionUtil.rootMessage(new RuntimeException("boom")));
        Throwable noMsg = new IllegalStateException();
        assertEquals("IllegalStateException", ExceptionUtil.rootMessage(new RuntimeException("x", noMsg)));
        assertNull(ExceptionUtil.rootCause(null));
        assertNull(ExceptionUtil.rootMessage(null));
    }

    @Test
    /**
     * isAllLowerCase方法。
     */
    public void isAllLowerCase() {

    }

    @Test
    /**
     * isAllUpperCase方法。
     */
    public void isAllUpperCase() {
    }

    @Test
    /**
     * isEmpty方法。
     */
    public void isEmpty() {
    }

    @Test
    /**
     * isNotEmptyString方法。
     */
    public void isNotEmptyString() {
    }

    @Test
    /**
     * append方法。
     */
    public void append() {
    }

    @Test
    /**
     * collapseWhitespace方法。
     */
    public void collapseWhitespace() {
    }

    @Test
    /**
     * contains方法。
     */
    public void contains() {
    }

    @Test
    /**
     * testContains方法。
     */
    public void testContains() {
    }

    @Test
    /**
     * containsAll方法。
     */
    public void containsAll() {
    }

    @Test
    /**
     * testContainsAll方法。
     */
    public void testContainsAll() {
    }

    @Test
    /**
     * containsAny方法。
     */
    public void containsAny() {
    }

    @Test
    /**
     * testContainsAny方法。
     */
    public void testContainsAny() {
    }

    @Test
    /**
     * countSubstr方法。
     */
    public void countSubstr() {
    }

    @Test
    /**
     * testCountSubstr方法。
     */
    public void testCountSubstr() {
    }

    @Test
    /**
     * endsWith方法。
     */
    public void endsWith() {
        assertTrue(StringUtil.endsWith("abcXabc", "abc", 7, true));
        assertFalse(StringUtil.endsWith("abcXabc", "abc", 4, true));
        assertTrue(StringUtil.endsWith("abcXabc", "ABC", 7, false));
        assertFalse(StringUtil.endsWith("abcXabc", "abc", 20, true));
        assertFalse(StringUtil.endsWith("abc", "abcd", 3, true));
    }

    @Test
    /**
     * testEndsWith方法。
     */
    public void testEndsWith() {
    }

    @Test
    /**
     * testEndsWith1方法。
     */
    public void testEndsWith1() {
    }

    @Test
    /**
     * ensureLeft方法。
     */
    public void ensureLeft() {
    }

    @Test
    /**
     * testEnsureLeft方法。
     */
    public void testEnsureLeft() {
    }

    @Test
    /**
     * ensureRight方法。
     */
    public void ensureRight() {
    }

    @Test
    /**
     * testEnsureRight方法。
     */
    public void testEnsureRight() {
    }

    @Test
    /**
     * base64Decode方法。
     */
    public void base64Decode() {
    }

    @Test
    /**
     * base64Encode方法。
     */
    public void base64Encode() {
    }

    @Test
    /**
     * binDecode方法。
     */
    public void binDecode() {
    }

    @Test
    /**
     * binEncode方法。
     */
    public void binEncode() {
    }

    @Test
    /**
     * decDecode方法。
     */
    public void decDecode() {
    }

    @Test
    /**
     * decEncode方法。
     */
    public void decEncode() {
    }

    @Test
    /**
     * decode方法。
     */
    public void decode() {
    }

    @Test
    /**
     * encode方法。
     */
    public void encode() {
    }

    @Test
    /**
     * first方法。
     */
    public void first() {
        assertEquals("ab", StringUtil.first("abcdef", 2).orElse(null));
        assertEquals("abc", StringUtil.first("abc", 10).orElse(null));
        assertFalse(StringUtil.first("abc", -1).isPresent());
    }

    @Test
    /**
     * head方法。
     */
    public void head() {
    }

    @Test
    /**
     * format方法。
     */
    public void format() {
        assertEquals("hello x", StringUtil.format("hello {0}", "x"));
        assertEquals("{1}-v", StringUtil.format("{0}-{1}", "{1}", "v"));
        assertThrows(IllegalArgumentException.class, () -> StringUtil.format("{name}", "x"));
        assertThrows(IllegalArgumentException.class, () -> StringUtil.format("{2}", "x"));
    }

    @Test
    /**
     * hexDecode方法。
     */
    public void hexDecode() {
    }

    @Test
    /**
     * hexEncode方法。
     */
    public void hexEncode() {
    }

    @Test
    /**
     * indexOf方法。
     */
    public void indexOf() {
    }

    @Test
    /**
     * unequal方法。
     */
    public void unequal() {
    }

    @Test
    /**
     * inequal方法。
     */
    public void inequal() {
    }

    @Test
    /**
     * insert方法。
     */
    public void insert() {
    }

    @Test
    /**
     * isUpperCase方法。
     */
    public void isUpperCase() {
        assertTrue(StringUtil.isUpperCase("ABC"));
        assertFalse(StringUtil.isUpperCase("AbC"));
        assertFalse(StringUtil.isUpperCase("123"));
        assertFalse(StringUtil.isUpperCase(""));
        assertFalse(StringUtil.isUpperCase("abc"));
        assertTrue(StringUtil.isLowerCase("abc"));
        assertFalse(StringUtil.isLowerCase("123"));
        assertFalse(StringUtil.isLowerCase("aBc"));
    }

    @Test
    /**
     * slugify方法。
     */
    public void slugify() {
    }

    @Test
    /**
     * transliterate方法。
     */
    public void transliterate() {
    }

    @Test
    /**
     * surround方法。
     */
    public void surround() {
    }

    @Test
    /**
     * toCamelCase方法。
     */
    public void toCamelCase() {
    }

    @Test
    /**
     * toStudlyCase方法。
     */
    public void toStudlyCase() {
    }

    @Test
    /**
     * tail方法。
     */
    public void tail() {
    }

    @Test
    /**
     * toDecamelize方法。
     */
    public void toDecamelize() {
    }

    @Test
    /**
     * toKebabCase方法。
     */
    public void toKebabCase() {
    }

    @Test
    /**
     * toSnakeCase方法。
     */
    public void toSnakeCase() {
    }

    @Test
    /**
     * capitalize方法。
     */
    public void capitalize() {
    }

    @Test
    /**
     * lowerFirst方法。
     */
    public void lowerFirst() {
    }

    @Test
    /**
     * isEnclosedBetween方法。
     */
    public void isEnclosedBetween() {
    }

    @Test
    /**
     * testIsEnclosedBetween方法。
     */
    public void testIsEnclosedBetween() {
    }

    @Test
    /**
     * upperFirst方法。
     */
    public void upperFirst() {
    }

    @Test
    /**
     * trimStart方法。
     */
    public void trimStart() {
        assertEquals("abc", StringUtil.trimStart("xxxabc", "x").orElse(null));
        assertEquals("a-b", StringUtil.trimStart("-a-b", "-").orElse(null));
        assertEquals("abc", StringUtil.trimStart("[]abc", "[]").orElse(null));
        assertEquals("xabc", StringUtil.trimStart("xabc", "y").orElse(null));
        assertFalse(StringUtil.trimStart(null, "x").isPresent());
    }

    @Test
    /**
     * charsCount方法。
     */
    public void charsCount() {
    }

    @Test
    /**
     * underscored方法。
     */
    public void underscored() {
    }

    @Test
    /**
     * lines方法。
     */
    public void lines() {
    }

    @Test
    /**
     * dasherize方法。
     */
    public void dasherize() {
    }

    @Test
    /**
     * humanize方法。
     */
    public void humanize() {
    }

    @Test
    /**
     * swapCase方法。
     */
    public void swapCase() {
    }

    @Test
    /**
     * formatNumber方法。
     */
    public void formatNumber() {
        java.math.BigDecimal half = new java.math.BigDecimal("0.50");
        assertEquals("0.50", StringUtil.formatNumber(half, "0.00"));
        assertEquals("00.50", StringUtil.formatNumber(half, "00.00"));
    }

    @Test
    /**
     * chop方法。
     */
    public void chop() {
    }

    @Test
    /**
     * startCase方法。
     */
    public void startCase() {
    }

    @Test
    /**
     * escapeRegExp方法。
     */
    public void escapeRegExp() {
    }

    @Test
    /**
     * rightPad方法。
     */
    public void rightPad() {
        assertEquals("20", StringUtil.rightPad("2", "0", 2));
        assertEquals("12", StringUtil.rightPad("12", "0", 2));
        assertEquals("012", StringUtil.rightPad("012", "0", 2));
    }

    @Test
    /**
     * leftPad方法。
     */
    public void leftPad() {
        assertEquals("02", StringUtil.leftPad("2", 2, "0"));
        assertEquals("12", StringUtil.leftPad("12", 2, "0"));
        assertEquals("012", StringUtil.leftPad("012", 2, "0"));
    }

    @Test
    /**
     * repeat方法。
     */
    public void repeat() {
        assertEquals("22", StringUtil.repeat("2", 2));
        assertEquals("-2-2", StringUtil.repeat("-2", 2));
    }

    @Test
    /**
     * changeToFull方法。
     */
    public void changeToFull() {

    }

    @Test
    /**
     * unicodeEscaped方法。
     */
    public void unicodeEscaped() {
        assertEquals("\\u0041", StringUtil.unicodeEscaped('A'));
        assertEquals("\\u0020", StringUtil.unicodeEscaped(' '));
        assertEquals("\\u0001", StringUtil.unicodeEscaped('\u0001'));
    }

    @Test
    /**
     * testToString方法。
     */
    public void testToString() {
    }

    @Test
    /**
     * replaceTest方法。
     */
    public void replaceTest() {

        assertEquals("%s", StringUtil.replace("{}",
                "\\{\\}",
                "%s", false));

    }

    @Test
    /**
     * replaceBlank方法。
     */
    public void replaceBlank() {
    }

    @Test
    /**
     * string2Unicode方法。
     */
    public void string2Unicode() {
        assertEquals("\\u0001\\u4e2d", StringUtil.string2Unicode("\u0001中"));
    }

    @Test
    /**
     * unicode2String方法。
     */
    public void unicode2String() {
        assertEquals("\u0001中", StringUtil.unicode2String("\\u0001\\u4e2d"));
        assertEquals("a\\uZZZZb", StringUtil.unicode2String("a\\uZZZZb"));
        assertNull(StringUtil.unicode2String(null));
    }

    @Test
    /**
     * hasPrefix方法。
     */
    public void hasPrefix() {
        assertEquals("abc", StringUtil.hasPrefix("abcdef", "abcxyz"));
        assertEquals("", StringUtil.hasPrefix("abc", "xyz"));
        assertEquals("abc", StringUtil.hasPrefix("abc", "abc"));
        assertNull(StringUtil.hasPrefix(null, "abc"));
    }

    @Test
    /**
     * hasSuffix方法。
     */
    public void hasSuffix() {
        assertEquals("def", StringUtil.hasSuffix("abcdef", "xyzdef"));
        assertEquals("", StringUtil.hasSuffix("abc", "xyz"));
        assertEquals("abc", StringUtil.hasSuffix("abc", "abc"));
        assertNull(StringUtil.hasSuffix("abc", null));
    }

    @Test
    /**
     * testFormatNumber方法。
     */
    public void testFormatNumber() {
    }

    @Test
    /**
     * hasLength方法。
     */
    public void hasLength() {
    }

    @Test
    /**
     * toUnderScoreCase方法。
     */
    public void toUnderScoreCase() {
    }

    @Test
    /**
     * isNotEmpty方法。
     */
    public void isNotEmpty() {
    }

    @Test
    /**
     * formatDouble方法。
     */
    public void formatDouble() {
    }

    @Test
    /**
     * isFormat方法。
     */
    public void isFormat() {
    }

    @Test
    /**
     * testBase64Decode方法。
     */
    public void testBase64Decode() {
        assertEquals("hello", StringUtil.base64Decode("aGVsbG8="));
        assertEquals("aGVsbG8=", StringUtil.base64Encode("hello"));
    }

    @Test
    /**
     * testBinDecode方法。
     */
    public void testBinDecode() {

        assertEquals("00000000000000000000000000000001", StringUtil.binEncode("\0\1"));
        assertEquals("\0\1", StringUtil.binDecode("00000000000000000000000000000001"));
        assertEquals("0000000001", StringUtil.decEncode("\0\1"));
        assertEquals("\0\1", StringUtil.decDecode("0000000001"));
//      assert StringUtil.hexDecode("0110100001100101011011000110110001101111").equals("hello");

    }

    @Test
    /**
     * aaaa方法。
     */
    public void aaaa() {

        // 11011000  001111011  10111000  1001110
        System.out.println(StringUtil.binEncode("\uD83D\uDC4E"));

    }

    // --- formatPlaceholder ---

    @Test
    /**
     * testFormatPlaceholder_WithOrderedArgs方法。
     */
    public void testFormatPlaceholder_WithOrderedArgs() {
        assertEquals("a-b-c", StringUtil.formatPlaceholder("{}-{}-{}", "a", "b", "c"));
        assertEquals("name=tom,age=18", StringUtil.formatPlaceholder("name={},age={}", "tom", 18));
    }

    @Test
    /**
     * testFormatPlaceholder_WithInsufficientArgs方法。
     */
    public void testFormatPlaceholder_WithInsufficientArgs() {
        // 参数不足时剩余占位符保持原样，多余参数忽略
        assertEquals("a-{}", StringUtil.formatPlaceholder("{}-{}", "a"));
        assertEquals("a", StringUtil.formatPlaceholder("{}", "a", "b"));
    }

    @Test
    /**
     * testFormatPlaceholder_WithNullAndEmpty方法。
     */
    public void testFormatPlaceholder_WithNullAndEmpty() {
        assertNull(StringUtil.formatPlaceholder(null, "a"));
        assertEquals("template", StringUtil.formatPlaceholder("template"));
        assertEquals("template", StringUtil.formatPlaceholder("template", (Object[]) null));
        assertEquals("null", StringUtil.formatPlaceholder("{}", (Object) null));
    }

    // --- replacePlaceholder ---

    @Test
    /**
     * testReplacePlaceholder_WithNamedParams方法。
     */
    public void testReplacePlaceholder_WithNamedParams() {
        Map<String, Object> params = new HashMap<>();
        params.put("name", "alice");
        params.put("city", "shanghai");
        assertEquals("user=alice,city=shanghai", StringUtil.replacePlaceholder("user=${name},city=${city}", params));
        // 同名占位符全部替换
        assertEquals("alice-alice", StringUtil.replacePlaceholder("${name}-${name}", params));
    }

    @Test
    /**
     * testReplacePlaceholder_MissingKeyKept方法。
     */
    public void testReplacePlaceholder_MissingKeyKept() {
        Map<String, Object> params = new HashMap<>();
        params.put("name", "alice");
        // 映射中不存在的 key 与取值为 null 的 key 均保持原样
        assertEquals("alice-${missing}", StringUtil.replacePlaceholder("${name}-${missing}", params));
        params.put("nil", null);
        assertEquals("${nil}", StringUtil.replacePlaceholder("${nil}", params));
    }

    @Test
    /**
     * testReplacePlaceholder_WithNullAndEmpty方法。
     */
    public void testReplacePlaceholder_WithNullAndEmpty() {
        assertNull(StringUtil.replacePlaceholder(null, null));
        assertEquals("template", StringUtil.replacePlaceholder("template", null));
        Map<String, Object> params = new HashMap<>();
        assertEquals("template", StringUtil.replacePlaceholder("template", params));
        params.put("name", "alice");
        // 替换值中的特殊字符不作为正则解释
        assertEquals("a$b.c", StringUtil.replacePlaceholder("${v}", Collections.singletonMap("v", "a$b.c")));
    }

    @Test
    /**
     * testReplacePlaceholder_CustomPrefixSuffix方法。自定义前后缀占位符替换。
     */
    public void testReplacePlaceholder_CustomPrefixSuffix() {
        Map<String, Object> params = new HashMap<>();
        params.put("name", "alice");
        params.put("city", "shanghai");
        // 默认风格 ${} 可由自定义前后缀表达
        assertEquals("user=alice,city=shanghai",
                StringUtil.replacePlaceholder("user=${name},city=${city}", params, "${", "}"));
        // 单字符前后缀 $
        assertEquals("a=bob", StringUtil.replacePlaceholder("a=$name$", Collections.singletonMap("name", "bob"), "$", "$"));
        // 同一模板多次替换与缺 key 保留原样
        assertEquals("alice-alice-${missing}",
                StringUtil.replacePlaceholder("${name}-${name}-${missing}", params, "${", "}"));
        // null 值占位符保留原样
        Map<String, Object> withNull = new HashMap<>();
        withNull.put("nil", null);
        assertEquals("keep ${nil}", StringUtil.replacePlaceholder("keep ${nil}", withNull, "${", "}"));
        // 后缀缺失时剩余内容原样保留
        assertEquals("alice ${unclosed", StringUtil.replacePlaceholder("${name} ${unclosed", params, "${", "}"));
        // 前后缀为 null 或空串时返回模板原样
        assertEquals("${name}", StringUtil.replacePlaceholder("${name}", params, null, "}"));
        assertEquals("${name}", StringUtil.replacePlaceholder("${name}", params, "", "}"));
        assertEquals("${name}", StringUtil.replacePlaceholder("${name}", params, "${", ""));
        // template 为 null 或 params 为空返回原样
        assertNull(StringUtil.replacePlaceholder(null, params, "${", "}"));
        assertEquals("${name}", StringUtil.replacePlaceholder("${name}", new HashMap<String, Object>(), "${", "}"));
        // 替换值中包含前后缀字符时不被二次替换
        assertEquals("x$y", StringUtil.replacePlaceholder("$v$", Collections.singletonMap("v", "x$y"), "$", "$"));
    }

    @Test
    public void testFirstNonBlank() {
        assertEquals("a", StringUtil.firstNonBlank(null, "  ", " a ", "b"));
        assertNull(StringUtil.firstNonBlank(null, "  ", "\t"));
        assertNull(StringUtil.firstNonBlank((String[]) null));
    }

    @Test
    /**
     * testIsContainChinese方法。包含中文字符即返回 true，纯 ASCII/空白/null 返回 false。
     */
    public void testIsContainChinese() {
        assertTrue(StringUtil.isContainChinese("中文"));
        assertTrue(StringUtil.isContainChinese("abc中123"));
        assertTrue(StringUtil.isContainChinese("。标点含汉字“测”"));
        assertFalse(StringUtil.isContainChinese("abc 123"));
        assertFalse(StringUtil.isContainChinese(""));
        assertFalse(StringUtil.isContainChinese(null));
        // 中文标点不在 CJK 统一表意符号区间，不视为汉字
        assertFalse(StringUtil.isContainChinese("。，！"));
    }

    @Test
    public void htmlEncodeAndDecodeRoundTrip() {
        String raw = "<a href=\"x\">a&b 'c'</a>";
        String encoded = StringUtil.htmlEncode(raw);
        assertFalse(encoded.contains("<"));
        assertTrue(encoded.contains("&lt;"));
        assertTrue(encoded.contains("&amp;"));
        assertEquals(raw, StringUtil.htmlDecode(encoded));
    }
}