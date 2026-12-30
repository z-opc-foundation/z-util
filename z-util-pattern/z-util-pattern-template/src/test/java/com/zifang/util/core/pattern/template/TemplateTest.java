package com.zifang.util.core.pattern.template;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class TemplateTest {

    private static final class RecordingTemplate extends Template<String, String> {
        final List<String> trace = new ArrayList<>();
        final boolean fail;

        RecordingTemplate(boolean fail) {
            this.fail = fail;
        }

        @Override
        protected void before(String param) {
            trace.add("before:" + param);
        }

        @Override
        protected String doStep(String param) {
            trace.add("step:" + param);
            if (fail) {
                throw new IllegalArgumentException("boom");
            }
            return param.toUpperCase();
        }

        @Override
        protected void after(String param, String result) {
            trace.add("after:" + param + "=" + result);
        }
    }

    private static final class StepOnlyTemplate extends Template<Integer, Integer> {
        @Override
        protected Integer doStep(Integer param) {
            return param * 2;
        }
    }

    @Test
    public void executeRunsFixedSkeletonInOrder() {
        RecordingTemplate template = new RecordingTemplate(false);
        assertEquals("ABC", template.execute("abc"));
        assertEquals(List.of("before:abc", "step:abc", "after:abc=ABC"), template.trace);
    }

    @Test
    public void stepFailureSkipsAfterHook() {
        RecordingTemplate template = new RecordingTemplate(true);
        assertThrows(IllegalArgumentException.class, () -> template.execute("abc"));
        assertEquals(List.of("before:abc", "step:abc"), template.trace);
    }

    @Test
    public void hooksAreOptionalByDefault() {
        assertEquals(42, new StepOnlyTemplate().execute(21));
    }
}
