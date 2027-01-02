package com.zifang.util.zlang.vm;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 调试会话在暂停/结束时的不可变快照：状态、停止原因、当前帧变量与调用栈、断点、步数。
 * 可导出为 Map 或确定性 JSON（供界面、日志与外部调试器消费）。
 */
public final class ZDebugSnapshot {

    private final ZSession.Status status;
    private final ZSession.StopReason stopReason;
    private final int sequence;
    private final String script;
    private final String function;
    private final int line;
    private final int pc;
    private final int depth;
    private final Map<String, Object> variables;
    private final String stackTrace;
    private final List<ZBreakpoint> breakpoints;
    private final List<ZBreakpoint> triggered;
    private final long steps;

    ZDebugSnapshot(ZSession.Status status, ZSession.StopReason stopReason, int sequence,
                   String script, String function, int line, int pc, int depth,
                   Map<String, Object> variables, String stackTrace,
                   List<ZBreakpoint> breakpoints, List<ZBreakpoint> triggered, long steps) {
        this.status = status;
        this.stopReason = stopReason;
        this.sequence = sequence;
        this.script = script;
        this.function = function;
        this.line = line;
        this.pc = pc;
        this.depth = depth;
        this.variables = Collections.unmodifiableMap(new LinkedHashMap<>(variables));
        this.stackTrace = stackTrace == null ? "" : stackTrace;
        this.breakpoints = Collections.unmodifiableList(new ArrayList<>(breakpoints));
        this.triggered = Collections.unmodifiableList(new ArrayList<>(triggered));
        this.steps = steps;
    }

    public ZSession.Status status() {
        return status;
    }

    public ZSession.StopReason stopReason() {
        return stopReason;
    }

    /** 会话内事件序号（从 1 递增，每次暂停/结束一条） */
    public int sequence() {
        return sequence;
    }

    /** 当前帧所属来源脚本（工程内脚本路径；单脚本为 null） */
    public String script() {
        return script;
    }

    public String function() {
        return function;
    }

    public int line() {
        return line;
    }

    public int pc() {
        return pc;
    }

    public int depth() {
        return depth;
    }

    public Map<String, Object> variables() {
        return new LinkedHashMap<>(variables);
    }

    public String stackTrace() {
        return stackTrace;
    }

    /** 事件发生时已注册的断点对象列表 */
    public List<ZBreakpoint> breakpoints() {
        return new ArrayList<>(breakpoints);
    }

    /** 触发本次暂停的断点对象（单步/结束事件为空） */
    public List<ZBreakpoint> triggered() {
        return new ArrayList<>(triggered);
    }

    public long steps() {
        return steps;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", status.name());
        out.put("stopReason", stopReason == null ? null : stopReason.name());
        out.put("sequence", sequence);
        out.put("script", script);
        out.put("function", function);
        out.put("line", line);
        out.put("pc", pc);
        out.put("depth", depth);
        out.put("variables", new LinkedHashMap<>(variables));
        out.put("stackTrace", stackTrace);
        List<Map<String, Object>> bps = new ArrayList<>();
        for (ZBreakpoint breakpoint : breakpoints) {
            bps.add(breakpoint.toMap());
        }
        out.put("breakpoints", bps);
        List<Map<String, Object>> hit = new ArrayList<>();
        for (ZBreakpoint breakpoint : triggered) {
            hit.add(breakpoint.toMap());
        }
        out.put("triggered", hit);
        out.put("steps", steps);
        return out;
    }

    /** 确定性 JSON 导出（不依赖第三方序列化库） */
    public String toJson() {
        return writeJson(toMap());
    }

    /** 确定性 JSON 序列化（供会话/工程导出复用） */
    public static String writeJson(Object value) {
        StringBuilder sb = new StringBuilder();
        appendJson(sb, value, new IdentityHashMap<>(), 0);
        return sb.toString();
    }

    private static void appendJson(StringBuilder sb, Object value, IdentityHashMap<Object, Boolean> seen, int depth) {
        if (value == null) {
            sb.append("null");
            return;
        }
        if (value instanceof CharSequence || value instanceof Character || value instanceof Enum) {
            appendQuoted(sb, value instanceof Enum ? ((Enum<?>) value).name() : value.toString());
            return;
        }
        if (value instanceof Boolean) {
            sb.append(value);
            return;
        }
        if (value instanceof Number) {
            if (value instanceof Double || value instanceof Float) {
                double d = ((Number) value).doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    appendQuoted(sb, value.toString());
                } else {
                    sb.append(value);
                }
            } else {
                sb.append(value);
            }
            return;
        }
        if (depth > 8 || seen.containsKey(value)) {
            appendQuoted(sb, "<cycle>");
            return;
        }
        if (value instanceof Map) {
            seen.put(value, Boolean.TRUE);
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                appendQuoted(sb, String.valueOf(e.getKey()));
                sb.append(':');
                appendJson(sb, e.getValue(), seen, depth + 1);
            }
            sb.append('}');
            seen.remove(value);
            return;
        }
        if (value instanceof Iterable) {
            seen.put(value, Boolean.TRUE);
            sb.append('[');
            boolean first = true;
            for (Object item : (Iterable<?>) value) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                appendJson(sb, item, seen, depth + 1);
            }
            sb.append(']');
            seen.remove(value);
            return;
        }
        if (value.getClass().isArray()) {
            seen.put(value, Boolean.TRUE);
            sb.append('[');
            int length = Array.getLength(value);
            for (int i = 0; i < length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                appendJson(sb, Array.get(value, i), seen, depth + 1);
            }
            sb.append(']');
            seen.remove(value);
            return;
        }
        appendQuoted(sb, String.valueOf(value));
    }

    private static void appendQuoted(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    @Override
    public String toString() {
        return toJson();
    }
}
