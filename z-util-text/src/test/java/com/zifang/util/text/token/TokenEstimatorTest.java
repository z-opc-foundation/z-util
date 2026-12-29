package com.zifang.util.text.token;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * token 估算分档口径：CJK 1:1、其它非 ASCII 2:1、ASCII 4:1，各自取整后求和。
 */
public class TokenEstimatorTest {

    @Test
    public void asciiIsFourCharsPerToken() {
        assertEquals(1L, TokenEstimator.estimate("abcd"));
        assertEquals(2L, TokenEstimator.estimate("abcdefgh"));
    }

    @Test
    public void asciiRoundsUp() {
        // (5 + 3) / 4 = 2
        assertEquals(2L, TokenEstimator.estimate("abcde"));
        assertEquals(1L, TokenEstimator.estimate("a"));
    }

    @Test
    public void cjkIsOneCharPerToken() {
        assertEquals(4L, TokenEstimator.estimate("编程语言"));
    }

    @Test
    public void wideNonAsciiIsTwoCharsPerToken() {
        // 西里尔字母：2 字符 1 token
        assertEquals(1L, TokenEstimator.estimate("аб"));
        assertEquals(2L, TokenEstimator.estimate("абвг"));
    }

    @Test
    public void mixedSumsEachBucketIndependently() {
        // 4 CJK(4) + 4 ASCII(1) = 5
        assertEquals(5L, TokenEstimator.estimate("编程语言abcd"));
    }

    @Test
    public void nullAndEmptyAreZero() {
        assertEquals(0L, TokenEstimator.estimate(null));
        assertEquals(0L, TokenEstimator.estimate(""));
        assertEquals(0L, TokenEstimator.estimateAll(null));
    }

    @Test
    public void estimateAllSumsParts() {
        assertEquals(TokenEstimator.estimate("编程") + TokenEstimator.estimate("abcd"),
                TokenEstimator.estimateAll(Arrays.asList("编程", "abcd")));
    }

    @Test
    public void cjkRangesCoverKanaHangulAndFullWidth() {
        assertTrue(TokenEstimator.isCjk(0x4E00));    // 汉字
        assertTrue(TokenEstimator.isCjk(0x3042));    // 平假名
        assertTrue(TokenEstimator.isCjk(0xAC00));    // 谚文
        assertTrue(TokenEstimator.isCjk(0xFF01));    // 全角叹号
        assertTrue(!TokenEstimator.isCjk(0x0041));   // 'A'
        assertTrue(!TokenEstimator.isCjk(0x0430));   // 西里尔
    }
}
