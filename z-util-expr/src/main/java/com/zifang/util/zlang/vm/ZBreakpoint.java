package com.zifang.util.zlang.vm;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 断点对象：会话可注册多个断点，每个断点带有独立属性。
 * <p>
 * 属性：{@code id}（缺省自动生成）、{@code line}（源码行，必填）、
 * {@code script}（限定工程内来源脚本路径，null=任意脚本）、
 * {@code function}（限定函数，null=任意函数）、{@code enabled}（默认 true）、
 * {@code condition}（可选 ZScript 表达式，在当前帧变量上下文中为真才命中）、
 * {@code hitCount}（0=每次条件命中都停；N&gt;0=第 N 次条件命中时停一次）。
 * <p>
 * 不可变对象：修改属性用 {@code withXxx(...)} 生成新对象，再通过
 * {@link ZDebugSession#addBreakpoint(ZBreakpoint)} 按相同 id 替换更新。
 */
public final class ZBreakpoint {

    private static final AtomicLong SEQ = new AtomicLong();

    private final String id;
    private final int line;
    private final String script;
    private final String function;
    private final boolean enabled;
    private final String condition;
    private final int hitCount;

    private ZBreakpoint(Builder b) {
        this.id = b.id;
        this.line = b.line;
        this.script = b.script;
        this.function = b.function;
        this.enabled = b.enabled;
        this.condition = b.condition;
        this.hitCount = b.hitCount;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** 任意函数指定行断点（自动生成 id，默认启用、无条件、每次命中） */
    public static ZBreakpoint of(int line) {
        return builder().line(line).build();
    }

    /** 指定函数指定行断点（自动生成 id，默认启用、无条件、每次命中） */
    public static ZBreakpoint of(String function, int line) {
        return builder().function(function).line(line).build();
    }

    /** 指定工程内来源脚本与行断点（任意函数，自动生成 id） */
    public static ZBreakpoint forScript(String script, int line) {
        return builder().script(script).line(line).build();
    }

    public String id() {
        return id;
    }

    public int line() {
        return line;
    }

    /** 限定来源脚本路径；null 表示任意脚本 */
    public String script() {
        return script;
    }

    /** 限定函数名；null 表示任意函数 */
    public String function() {
        return function;
    }

    public boolean enabled() {
        return enabled;
    }

    /** 条件表达式；null 表示无条件 */
    public String condition() {
        return condition;
    }

    /** 0=每次条件命中都停；N>0=第 N 次条件命中时停一次 */
    public int hitCount() {
        return hitCount;
    }

    /** 展示标签：{@code 函数:行}，通配函数为 {@code *:行}；限定脚本时前置 {@code 脚本:} */
    public String label() {
        String location = (function == null ? "*" : function) + ":" + line;
        return script == null ? location : script + ":" + location;
    }

    public ZBreakpoint withId(String newId) {
        validateId(newId);
        Builder b = copyBuilder();
        b.id = newId.trim();
        return new ZBreakpoint(b);
    }

    public ZBreakpoint withLine(int newLine) {
        validateLine(newLine);
        Builder b = copyBuilder();
        b.line = newLine;
        return new ZBreakpoint(b);
    }

    public ZBreakpoint withScript(String newScript) {
        Builder b = copyBuilder();
        b.script = normalizeScript(newScript);
        return new ZBreakpoint(b);
    }

    public ZBreakpoint withFunction(String newFunction) {
        Builder b = copyBuilder();
        b.function = normalizeFunction(newFunction);
        return new ZBreakpoint(b);
    }

    public ZBreakpoint withEnabled(boolean newEnabled) {
        Builder b = copyBuilder();
        b.enabled = newEnabled;
        return new ZBreakpoint(b);
    }

    public ZBreakpoint withCondition(String newCondition) {
        Builder b = copyBuilder();
        b.condition = normalizeCondition(newCondition);
        return new ZBreakpoint(b);
    }

    public ZBreakpoint withHitCount(int newHitCount) {
        validateHitCount(newHitCount);
        Builder b = copyBuilder();
        b.hitCount = newHitCount;
        return new ZBreakpoint(b);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("line", line);
        out.put("script", script);
        out.put("function", function);
        out.put("enabled", enabled);
        out.put("condition", condition);
        out.put("hitCount", hitCount);
        out.put("label", label());
        return out;
    }

    private Builder copyBuilder() {
        Builder b = new Builder();
        b.id = id;
        b.line = line;
        b.script = script;
        b.function = function;
        b.enabled = enabled;
        b.condition = condition;
        b.hitCount = hitCount;
        b.idSet = true;
        b.lineSet = true;
        return b;
    }

    private static String normalizeScript(String script) {
        if (script == null) {
            return null;
        }
        String trimmed = script.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizeFunction(String function) {
        if (function == null) {
            return null;
        }
        String trimmed = function.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizeCondition(String condition) {
        if (condition == null) {
            return null;
        }
        String trimmed = condition.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static void validateId(String id) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("断点 id 不能为空");
        }
    }

    private static void validateLine(int line) {
        if (line <= 0) {
            throw new IllegalArgumentException("断点行号必须大于 0: " + line);
        }
    }

    private static void validateHitCount(int hitCount) {
        if (hitCount < 0) {
            throw new IllegalArgumentException("断点 hitCount 不能为负: " + hitCount);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ZBreakpoint)) {
            return false;
        }
        ZBreakpoint that = (ZBreakpoint) o;
        return line == that.line
                && enabled == that.enabled
                && hitCount == that.hitCount
                && id.equals(that.id)
                && java.util.Objects.equals(script, that.script)
                && java.util.Objects.equals(function, that.function)
                && java.util.Objects.equals(condition, that.condition);
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(id, line, script, function, enabled, condition, hitCount);
    }

    @Override
    public String toString() {
        return "ZBreakpoint{" + toMap() + '}';
    }

    public static final class Builder {
        private String id;
        private int line;
        private String script;
        private String function;
        private boolean enabled = true;
        private String condition;
        private int hitCount;
        private boolean idSet;
        private boolean lineSet;

        private Builder() {
        }

        public Builder id(String id) {
            validateId(id);
            this.id = id.trim();
            this.idSet = true;
            return this;
        }

        public Builder line(int line) {
            validateLine(line);
            this.line = line;
            this.lineSet = true;
            return this;
        }

        public Builder script(String script) {
            this.script = normalizeScript(script);
            return this;
        }

        public Builder function(String function) {
            this.function = normalizeFunction(function);
            return this;
        }

        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder condition(String condition) {
            this.condition = normalizeCondition(condition);
            return this;
        }

        public Builder hitCount(int hitCount) {
            validateHitCount(hitCount);
            this.hitCount = hitCount;
            return this;
        }

        public ZBreakpoint build() {
            if (!lineSet) {
                throw new IllegalStateException("断点必须设置 line");
            }
            if (!idSet) {
                this.id = "bp-" + SEQ.incrementAndGet();
            }
            return new ZBreakpoint(this);
        }
    }
}
