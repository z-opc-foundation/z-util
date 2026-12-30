package com.zifang.util.core.pattern.strategy;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class StrategyTest {

    private static final class EvenStrategy implements Strategy<String, Integer, String> {
        @Override
        public boolean matches(String key, Integer context) {
            return context != null && context % 2 == 0;
        }

        @Override
        public String apply(String key, Integer context) {
            return key + ":even:" + context;
        }
    }

    private static final class PositiveStrategy implements Strategy<String, Integer, String> {
        @Override
        public boolean matches(String key, Integer context) {
            return context != null && context > 0;
        }

        @Override
        public String apply(String key, Integer context) {
            return key + ":positive:" + context;
        }
    }

    @Test
    public void picksFirstMatchingStrategy() {
        List<Strategy<String, Integer, String>> strategies = List.of(new EvenStrategy(), new PositiveStrategy());
        assertEquals("k:even:4", select(strategies, "k", 4));
        assertEquals("k:positive:3", select(strategies, "k", 3));
    }

    @Test
    public void matchesRejectsUnsupportedContext() {
        EvenStrategy even = new EvenStrategy();
        assertTrue(even.matches("k", 0));
        assertFalse(even.matches("k", 2 + 1));
        assertFalse(even.matches("k", null));
    }

    @Test
    public void unmatchedContextProducesNothing() {
        List<Strategy<String, Integer, String>> strategies = new ArrayList<>();
        strategies.add(new EvenStrategy());
        strategies.add(new PositiveStrategy());
        assertNull(select(strategies, "k", -1));
    }

    private static String select(List<Strategy<String, Integer, String>> strategies, String key, Integer context) {
        for (Strategy<String, Integer, String> strategy : strategies) {
            if (strategy.matches(key, context)) {
                return strategy.apply(key, context);
            }
        }
        return null;
    }
}
