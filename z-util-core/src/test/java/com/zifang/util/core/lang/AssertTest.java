package com.zifang.util.core.lang;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import static org.junit.jupiter.api.Assertions.*;


public class AssertTest {

    @Test
    public void testNotNull() {
        assertEquals("x", Assert.notNull("x", "x"));
    }

    @Test
    public void testNotNullFails() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.notNull(null, "param");
        });
    }

    @Test
    public void testNotBlank() {
        assertEquals("ok", Assert.notBlank("ok", "name"));
    }

    @Test
    public void testNotBlankFailsOnNull() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.notBlank(null, "name");
        });
    }

    @Test
    public void testNotBlankFailsOnEmpty() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.notBlank("", "name");
        });
    }

    @Test
    public void testNotBlankFailsOnSpaces() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.notBlank("   ", "name");
        });
    }

    @Test
    public void testNotEmptyCollection() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.notEmpty(Collections.emptyList(), "ids");
        });
    }

    @Test
    public void testNotEmptyMap() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.notEmpty(new HashMap<>(), "map");
        });
    }

    @Test
    public void testPositive() {
        assertEquals(1, Assert.positive(1, "v"));
        assertEquals(100L, Assert.positive(100L, "v"));
    }

    @Test
    public void testPositiveFails() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.positive(0, "v");
        });
    }

    @Test
    public void testInRange() {
        assertEquals(0.5, Assert.inRange(0.5, 0.0, 1.0, "ratio"), 0.001);
    }

    @Test
    public void testInRangeFails() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.inRange(2.0, 0.0, 1.0, "ratio");
        });
    }

    @Test
    public void testIsTrue() {
        Assert.isTrue(true, "ok");
    }

    @Test
    public void testIsTrueFails() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.isTrue(false, "should be true");
        });
    }

    @Test
    public void testStateFails() {
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> {
        Assert.state(false, "bad state");
        });
    }

    @Test
    public void testLazyMessage() {
        Assert.notNull("ok", () -> "expensive: " + "computed");
    }

    @Test
    public void testLazyMessageFails() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.notNull(null, () -> "lazy fail");
        });
    }

    @Test
    public void testNotEmptyArray() {
        Assert.notEmpty(new String[]{"a"}, "arr");
    }

    @Test
    public void testNotEmptyArrayFails() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        Assert.notEmpty(new String[0], "arr");
        });
    }

    @Test
    public void testNotEmptyListReturnsValue() {
        assertEquals(Arrays.asList(1, 2), Assert.notEmpty(Arrays.asList(1, 2), "ids"));
    }
}