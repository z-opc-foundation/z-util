package com.zifang.util.core.pattern.builder;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BuilderTest {

    private static final class ProductBuilder extends Builder<String> {
        final List<String> steps = new ArrayList<>();
        boolean valid = true;

        @Override
        public Builder<String> reset() {
            steps.add("reset");
            return this;
        }

        @Override
        protected void validate() {
            if (!valid) {
                throw new IllegalStateException("invalid");
            }
            steps.add("validate");
        }

        @Override
        protected String build() {
            steps.add("build");
            return "product";
        }
    }

    @Test
    public void assembleRunsValidateThenBuild() {
        ProductBuilder builder = new ProductBuilder();
        assertEquals("product", builder.assemble());
        assertEquals(List.of("validate", "build"), builder.steps);
    }

    @Test
    public void assemblePropagatesValidationFailure() {
        ProductBuilder builder = new ProductBuilder();
        builder.valid = false;
        IllegalStateException ex = assertThrows(IllegalStateException.class, builder::assemble);
        assertEquals("invalid", ex.getMessage());
        assertTrue(builder.steps.isEmpty());
    }

    @Test
    public void resetIsChainable() {
        ProductBuilder builder = new ProductBuilder();
        assertSame(builder, builder.reset());
        assertEquals(List.of("reset"), builder.steps);
    }

    private static final class PlainBuilder extends Builder<Integer> {
        @Override
        public Builder<Integer> reset() {
            return this;
        }

        @Override
        protected Integer build() {
            return 42;
        }
    }

    @Test
    public void defaultValidateIsNoOp() {
        assertEquals(42, new PlainBuilder().assemble());
    }
}
