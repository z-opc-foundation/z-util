package com.zifang.util.zlang.sql.engine;

import com.zifang.util.zlang.sql.expression.ExpressionEvaluator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SQL LIKE 回归：% / _ 之外的字符必须按字面量匹配，
 * 不得把正则元字符裸露进 Pattern 导致 PatternSyntaxException 或量词误匹配。
 */
public class SqlLikeEscapeTest {

    // ==================== 原来会抛 PatternSyntaxException 的模式 ====================

    @Test
    public void likeBracketIsLiteralAndDoesNotThrow() {
        assertEquals(List.of("a[b"), valuesLike(new String[]{"a[b", "axb"}, "a[b"));
    }

    @Test
    public void likeParenIsLiteralAndDoesNotThrow() {
        assertEquals(List.of("a("), valuesLike(new String[]{"a(", "ax", "a"}, "a("));
    }

    // ==================== 原来被当正则量词误匹配的模式 ====================

    @Test
    public void likePlusIsLiteralNotQuantifier() {
        assertEquals(List.of("a+"), valuesLike(new String[]{"a+", "aa", "aaa"}, "a+"));
    }

    @Test
    public void likeStarAndQuestionAreLiteral() {
        assertEquals(List.of("a*b"), valuesLike(new String[]{"a*b", "ab", "aaab"}, "a*b"));
        assertEquals(List.of("a?b"), valuesLike(new String[]{"a?b", "ab", "axb"}, "a?b"));
    }

    // ==================== 通配符语义保持不变 ====================

    @Test
    public void percentStillMatchesAnySequence() {
        assertEquals(List.of("100%", "1000"), valuesLike(new String[]{"100%", "1000", "200"}, "100%"));
    }

    @Test
    public void underscoreStillMatchesSingleChar() {
        assertEquals(List.of("a_b", "axb"), valuesLike(new String[]{"a_b", "axb", "ab"}, "a_b"));
    }

    @Test
    public void dotIsLiteralNotAnyChar() {
        assertEquals(List.of("a.b"), valuesLike(new String[]{"a.b", "axb"}, "a.b"));
    }

    @Test
    public void allRegexMetacharactersAreEscapedAsLiterals() {
        String[] literals = {
                "a.b", "a+b", "a*b", "a?b", "a[b", "a]b", "a(b", "a)b",
                "a{b", "a}b", "a^b", "a$b", "a|b", "a\\b"
        };
        String[] values = new String[literals.length + 2];
        System.arraycopy(literals, 0, values, 0, literals.length);
        values[literals.length] = "aZb";
        values[literals.length + 1] = "xyz";
        VirtualTableEngine engine = engineWith(values);
        for (String literal : literals) {
            List<Map<String, Object>> rows = engine.query("SELECT v FROM t WHERE v LIKE '" + literal + "'");
            assertEquals(1, rows.size(), "模式应只按字面量匹配自身: " + literal + " -> " + rows);
            assertEquals(literal, rows.get(0).get("v"));
        }
    }

    // ==================== 旧表达式求值器同口径（原 matchLikeStatic 同缺陷） ====================

    @Test
    public void expressionEvaluatorLikeAlsoEscapesRegexMetachars() {
        ExpressionEvaluator evaluator = new ExpressionEvaluator();
        for (String literal : new String[]{"a[b", "a(", "a+", "a*b", "a.b", "100%"}) {
            Map<String, Object> row = new HashMap<>();
            row.put("v", literal);
            assertEquals(Boolean.TRUE, evaluator.evaluate("v LIKE '" + literal + "'", row),
                    "应字面量匹配自身: " + literal);
        }
        Map<String, Object> aa = new HashMap<>();
        aa.put("v", "aa");
        assertEquals(Boolean.FALSE, evaluator.evaluate("v LIKE 'a+'", aa),
                "a+ 不应被当成量词匹配 aa");
    }

    // ==================== helpers ====================

    private static List<String> valuesLike(String[] values, String pattern) {
        VirtualTableEngine engine = engineWith(values);
        List<Map<String, Object>> rows = engine.query("SELECT v FROM t WHERE v LIKE '" + pattern + "'");
        List<String> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            out.add(String.valueOf(row.get("v")));
        }
        return out;
    }

    private static VirtualTableEngine engineWith(String[] values) {
        VirtualTableEngine engine = new VirtualTableEngine();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", i + 1);
            row.put("v", values[i]);
            rows.add(row);
        }
        engine.register("t", rows);
        return engine;
    }
}
