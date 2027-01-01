package com.zifang.util.http.parser.curl;

import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：cURL data 原样保留（不解码）、引号/等号/转义位置处理正确。 */
class CurlAuditFixTest {

    private static String body(HttpRequestDefinition def) {
        return new String(def.getHttpRequestBody().getBody(), StandardCharsets.UTF_8);
    }

    @Test
    void dataKeepsPlusAndPercentVerbatim() {
        String json = "{\"expr\":\"a+b\",\"pct\":\"100%\",\"plus\":\"x+y\"}";
        HttpRequestDefinition def = CurlParser.parse(
                "curl -X POST -H 'Content-Type: application/json' -d '" + json + "' https://api.example.com/submit");
        assertEquals(json, body(def));
    }

    @Test
    void dataRawAndDataBinaryDoNotUrlDecode() {
        String json = "{\"v\":\"a+b 100%\"}";
        HttpRequestDefinition raw = CurlParser.parse(
                "curl --data-raw '" + json + "' https://api.example.com/raw");
        assertEquals(json, body(raw));

        HttpRequestDefinition bin = CurlParser.parse(
                "curl --data-binary 'line1+2%3\r\nline2' https://api.example.com/bin");
        assertEquals("line1+2%3\r\nline2", body(bin));
    }

    @Test
    void dataWithEqualsAndQuotesProducesExactBody() {
        HttpRequestDefinition def = CurlParser.parse(
                "curl -X POST --data=\"{\\\"a\\\":\\\"b+c\\\"}\" https://api.example.com/eq");
        assertEquals("{\"a\":\"b+c\"}", body(def));

        List<CurlLexer.Token> tokens = CurlLexer.tokenize(
                "curl --data=\"x y\" https://api.example.com/t");
        List<String> values = tokens.stream().map(t -> t.value).toList();
        assertTrue(values.contains("x y"), values.toString());
        assertFalse(values.stream().anyMatch(v -> v.startsWith("=") || (v.startsWith("\"") && v.endsWith("\""))),
                values.toString());
    }

    @Test
    void lexerSingleQuotedBackslashIsLiteral() {
        HttpRequestDefinition def = CurlParser.parse(
                "curl -d 'a\\nb' https://api.example.com/lit");
        assertEquals("a\\nb", body(def));
    }

    @Test
    void lexerPositionAfterDoubleQuoteWithEscapedQuoteDoesNotBearIntoQuotes() {
        List<CurlLexer.Token> tokens = CurlLexer.tokenize(
                "curl -H \"X-Test: a\\\"b\" -d '{\"k\":\"v\"}' https://api.example.com/p");
        List<String> values = tokens.stream().map(t -> t.value).toList();
        assertTrue(values.contains("X-Test: a\"b"), values.toString());
        assertTrue(values.contains("-d"), values.toString());
        assertTrue(values.contains("{\"k\":\"v\"}"), values.toString());
        assertTrue(values.contains("https://api.example.com/p"), values.toString());
    }

    @Test
    void tokenParserDataKeepsPlusAndPercent() {
        String json = "{\"v\":\"a+b\",\"p\":\"100%\"}";
        List<CurlLexer.Token> tokens = CurlLexer.tokenize(
                "curl --data-raw '" + json + "' https://api.example.com/tp");
        HttpRequestDefinition def = CurlTokenParser.parse(tokens);
        assertEquals(json, body(def));
    }
}
