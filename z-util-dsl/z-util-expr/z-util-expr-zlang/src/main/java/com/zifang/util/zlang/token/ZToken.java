package com.zifang.util.zlang.token;

import com.zifang.util.dsl.token.Token;

import java.util.List;

/**
 * ZScript 词法单元：既是编译层 ZToken（含解码后的字面量/插值片段），
 * 也实现 dsl-kernel 的 {@link Token} 供 G4TreeParser 直接消费。
 * <p>
 * INTERP_STRING 的 value 是插值片段列表：元素为 String（字面段）
 * 或 {@link InterpExpr}（花括号内表达式源码，编译期递归走同一套 G4 管线）。
 */
public class ZToken implements Token {

    public final ZTokenType type;
    public final String text;
    /** STRING/INTERP_STRING 的已还原内容或插值片段；INT 的数值文本；DOUBLE 的 Double */
    public final Object value;
    public final int line;
    public final int column;
    /** G4 词法规则名（语法层终结符名，如 KW_IF / DqString / INT） */
    public final String tokenName;

    public ZToken(ZTokenType type, String text, Object value, int line) {
        this(type, text, value, line, 1, type.name());
    }

    public ZToken(ZTokenType type, String text, Object value, int line, int column, String tokenName) {
        this.type = type;
        this.text = text;
        this.value = value;
        this.line = line;
        this.column = column;
        this.tokenName = tokenName == null ? type.name() : tokenName;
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
        return is(types);
    }

    @SuppressWarnings("unchecked")
    public List<Object> parts() {
        return (List<Object>) value;
    }

    @Override
    public int getType() {
        return type.ordinal();
    }

    @Override
    public String getText() {
        return text;
    }

    @Override
    public int getLine() {
        return line;
    }

    @Override
    public int getColumn() {
        return column;
    }

    @Override
    public String getTokenName() {
        return tokenName;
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
        return line + ":" + tokenName + "(" + text + ")";
    }
}
