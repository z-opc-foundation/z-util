package com.zifang.util.json;

import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;

import java.util.List;
import java.util.Map;

/**
 * JSON 美化工具类，提供格式化的 JSON 输出功能。
 * <p>
 * 输出格式与原递归实现逐字符一致（2 空格缩进、容器前后换行、空容器输出 {@code "{\\n}"}/{@code "[\\n]"}）。
 * 实现改为显式栈迭代：深嵌套结果（如数千层）不再 StackOverflowError；
 * 同时去掉了旧的 static {@code callDepth} 计数器（并发调用时该计数器会互相污染缩进）。
 *
 * @author zifang
 */
public class BeautifyJsonUtils {

    private static final char SPACE_CHAR = ' ';

    private static final int INDENT_SIZE = 2;

    /**
     * 美化输出 JsonObject，格式化缩进显示。
     *
     * @param jsonObject 待美化的 JsonObject 对象
     * @return 格式化后的 JSON 字符串
     */
    public static String beautify(JsonObject jsonObject) {
        StringBuilder sb = new StringBuilder();
        write(sb, jsonObject);
        return sb.toString();
    }

    /**
     * 美化输出 JsonArray，格式化缩进显示。
     *
     * @param jsonArray 待美化的 JsonArray 对象
     * @return 格式化后的 JSON 字符串
     */
    public static String beautify(JsonArray jsonArray) {
        StringBuilder sb = new StringBuilder();
        write(sb, jsonArray);
        return sb.toString();
    }

    /** 显式栈上的容器帧：对象帧或数组帧。 */
    private static final class Frame {
        final List<Map.Entry<String, Object>> entries;
        final JsonArray array;
        final int depth;
        final int size;
        int index;

        Frame(JsonObject object, int depth) {
            this.entries = object.getAllKeyValue();
            this.array = null;
            this.depth = depth;
            this.size = entries.size();
        }

        Frame(JsonArray array, int depth) {
            this.entries = null;
            this.array = array;
            this.depth = depth;
            this.size = array.size();
        }

        boolean isObject() {
            return entries != null;
        }
    }

    private static void write(StringBuilder sb, Object root) {
        List<Frame> stack = new java.util.ArrayList<>();
        Frame rootFrame = open(sb, root, 0);
        stack.add(rootFrame);
        while (!stack.isEmpty()) {
            Frame frame = stack.get(stack.size() - 1);
            if (frame.index >= frame.size) {
                stack.remove(stack.size() - 1);
                sb.append('\n');
                appendIndent(sb, frame.depth);
                sb.append(frame.isObject() ? '}' : ']');
                if (!stack.isEmpty()) {
                    Frame parent = stack.get(stack.size() - 1);
                    if (parent.index < parent.size) {
                        sb.append(',');
                    }
                }
                continue;
            }
            int i = frame.index++;
            if (frame.isObject()) {
                Map.Entry<String, Object> entry = frame.entries.get(i);
                Object value = entry.getValue();
                sb.append('\n');
                appendIndent(sb, frame.depth + 1);
                sb.append('"');
                sb.append(JsonUtil.escapeString(entry.getKey()));
                sb.append("\": ");
                if (value instanceof JsonObject || value instanceof JsonArray) {
                    sb.append('\n');
                    stack.add(open(sb, value, frame.depth + 1));
                } else {
                    appendScalar(sb, value);
                    if (frame.index < frame.size) {
                        sb.append(',');
                    }
                }
            } else {
                Object value = frame.array.get(i);
                sb.append('\n');
                if (value instanceof JsonObject || value instanceof JsonArray) {
                    stack.add(open(sb, value, frame.depth + 1));
                } else {
                    appendIndent(sb, frame.depth + 1);
                    appendScalar(sb, value);
                    if (frame.index < frame.size) {
                        sb.append(',');
                    }
                }
            }
        }
    }

    /** 写出容器的缩进 + 开括号，并返回待处理的帧（空容器下一轮立即闭合）。 */
    private static Frame open(StringBuilder sb, Object container, int depth) {
        appendIndent(sb, depth);
        if (container instanceof JsonObject) {
            sb.append('{');
            return new Frame((JsonObject) container, depth);
        }
        sb.append('[');
        return new Frame((JsonArray) container, depth);
    }

    private static void appendScalar(StringBuilder sb, Object value) {
        if (value instanceof String) {
            sb.append('"');
            sb.append(JsonUtil.escapeString((String) value));
            sb.append('"');
        } else if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (!Double.isFinite(d)) {
                // NaN/Infinity 写出去就是非法 JSON（RFC 8259 禁止），读回来即解析失败——拒绝写出
                throw new IllegalArgumentException("NaN/Infinity 不是合法 JSON 值，拒绝写出: " + value);
            }
            sb.append(value);
        } else {
            sb.append(value);
        }
    }

    private static void appendIndent(StringBuilder sb, int depth) {
        int spaces = depth * INDENT_SIZE;
        for (int i = 0; i < spaces; i++) {
            sb.append(SPACE_CHAR);
        }
    }
}
