package com.zifang.util.core.path;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 路径匹配的正反两侧：三种通配各自命中、边界（零段 / 跨段 / 正则元字符）不能误判。
 */
public class AntPathMatcherTest {

    @Test
    public void exactMatch() {
        assertTrue(AntPathMatcher.matches("/api/users", "/api/users"));
        assertFalse(AntPathMatcher.matches("/api/users", "/api/user"));
        assertFalse(AntPathMatcher.matches("/api/users", "/api/users/1"));
    }

    @Test
    public void placeholderMatchesOneSegmentAndExtracts() {
        Map<String, String> vars = AntPathMatcher.extractPathVariables("/api/users/{id}", "/api/users/42");
        assertEquals("42", vars.get("id"));

        assertNull( AntPathMatcher.extractPathVariables("/api/users/{id}", "/api/users/42/roles"), "占位符不跨段");
        assertNull(AntPathMatcher.extractPathVariables("/api/users/{id}", "/api/users/"));
    }

    @Test
    public void singleStarStaysWithinOneSegment() {
        assertTrue(AntPathMatcher.matches("/api/*", "/api/users"));
        assertTrue(AntPathMatcher.matches("/api/us*", "/api/users"));
        assertFalse( AntPathMatcher.matches("/api/*", "/api/users/1"), "单星不跨段");
    }

    @Test
    public void doubleStarSpansSegmentsIncludingZero() {
        assertTrue(AntPathMatcher.matches("/api/**", "/api"));
        assertTrue(AntPathMatcher.matches("/api/**", "/api/users"));
        assertTrue(AntPathMatcher.matches("/api/**", "/api/users/1/roles"));
        assertFalse(AntPathMatcher.matches("/api/**", "/apix"));
    }

    @Test
    public void doubleStarInMiddle() {
        assertTrue(AntPathMatcher.matches("/api/**/roles", "/api/roles"));
        assertTrue(AntPathMatcher.matches("/api/**/roles", "/api/users/1/roles"));
        assertFalse(AntPathMatcher.matches("/api/**/roles", "/api/users/1/perm"));
    }

    @Test
    public void regexMetacharactersAreLiteral() {
        assertTrue(AntPathMatcher.matches("/a.b", "/a.b"));
        assertFalse( AntPathMatcher.matches("/a.b", "/axb"), "点号不得当通配");
        assertTrue(AntPathMatcher.matches("/a+b", "/a+b"));
        assertFalse(AntPathMatcher.matches("/a(b)", "/ab"));
    }

    @Test
    public void noVariablesYieldsEmptyMap() {
        Map<String, String> vars = AntPathMatcher.extractPathVariables("/api/**", "/api/users");
        assertTrue(vars.isEmpty());
    }

    @Test
    public void nullInputsDoNotMatch() {
        assertFalse(AntPathMatcher.matches(null, "/api"));
        assertFalse(AntPathMatcher.matches("/api", null));
        assertNull(AntPathMatcher.extractPathVariables(null, null));
    }

    @Test
    public void multiplePlaceholdersExtractedInOrder() {
        Map<String, String> vars = AntPathMatcher.extractPathVariables("/a/{x}/b/{y}", "/a/1/b/2");
        assertEquals("1", vars.get("x"));
        assertEquals("2", vars.get("y"));
    }

    @Test
    public void unmatchedBraceIsLiteral() {
        assertTrue(AntPathMatcher.matches("/a/{b", "/a/{b"));
    }
}
