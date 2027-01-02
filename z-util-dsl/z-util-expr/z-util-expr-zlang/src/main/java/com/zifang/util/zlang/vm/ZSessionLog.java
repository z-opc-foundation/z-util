package com.zifang.util.zlang.vm;

import java.util.LinkedHashMap;
import java.util.Map;

/** 会话级日志条目：脚本 print 输出、trace、宿主/调试事件与错误统一记录。 */
public final class ZSessionLog {

    private final int sequence;
    private final long timestampMillis;
    private final String level;
    private final String message;
    private final int line;

    ZSessionLog(int sequence, long timestampMillis, String level, String message, int line) {
        this.sequence = sequence;
        this.timestampMillis = timestampMillis;
        this.level = level == null ? "info" : level;
        this.message = message == null ? "" : message;
        this.line = line;
    }

    public int sequence() {
        return sequence;
    }

    public long timestampMillis() {
        return timestampMillis;
    }

    public String level() {
        return level;
    }

    public String message() {
        return message;
    }

    public int line() {
        return line;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sequence", sequence);
        out.put("timestampMillis", timestampMillis);
        out.put("level", level);
        out.put("message", message);
        out.put("line", line);
        return out;
    }

    @Override
    public String toString() {
        return "[" + level + "]" + (line >= 0 ? " @" + line : "") + " " + message;
    }
}
