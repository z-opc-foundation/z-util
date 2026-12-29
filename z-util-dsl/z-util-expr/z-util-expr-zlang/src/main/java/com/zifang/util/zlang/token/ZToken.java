package com.zifang.util.zlang.token;

import java.util.List;

/**
 * ZScript 词法单元
 * <p>
 * INTERP_STRING 的 value 是插值片段列表：元素为 String（字面段）
 * 或 String（花括号内表达式源码，解析期再递归 tokenize/parse）。
 */
public class ZToken {

    public final ZTokenType type;
    public final String text;
    /** STRING/INTERP_STRING 的已还原内容或插值片段；INT/DOUBLE 的数值文本 */
    public final Object value;
    public final int line;

    public ZToken(ZTokenType type, String text, Object value, int line) {
        this.type = type;
        this.text = text;
        this.value = value;
        this.line = line;
    }

    public boolean is(ZTokenType... types) {
        for (ZTokenType t : types) {
            if (this.type == t) {
                return true;
            }
        }
        return false;
    }

    public boolean in(ZTokenType... types) {
        for (ZTokenType t : types) {
            if (this.type == t) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public List<Object> parts() {
        return (List<Object>) value;
    }

    /** 插值字符串中的表达式片段（与字面 String 片段区分） */
    public static final class InterpExpr {
        public final String source;

        public InterpExpr(String source) {
            this.source = source;
        }
    }

    @Override
    public String toString() {
        return line + ":" + type + "(" + text + ")";
    }
}
