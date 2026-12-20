package com.zifang.util.db.sharding.sql;

/**
 * SQL 词法单元：保留原文区间，便于按 token 精确改写表名/追加列。
 */
public final class SqlToken {

    public enum Type {
        WORD, NUMBER, STRING, PARAM, OPERATOR, PUNCT
    }

    private final Type type;
    private final String text;
    private final int start;
    private final int end;

    public SqlToken(Type type, String text, int start, int end) {
        this.type = type;
        this.text = text;
        this.start = start;
        this.end = end;
    }

    public Type getType() {
        return type;
    }

    public String getText() {
        return text;
    }

    public int getStart() {
        return start;
    }

    public int getEnd() {
        return end;
    }

    public boolean isWord() {
        return type == Type.WORD;
    }

    /** 不区分大小写比较关键字/标识符文本。 */
    public boolean is(String keyword) {
        return keyword.equalsIgnoreCase(text);
    }

    public boolean isPunct(char c) {
        return type == Type.PUNCT && text.length() == 1 && text.charAt(0) == c;
    }

    public boolean isOperator(String op) {
        return type == Type.OPERATOR && text.equals(op);
    }

    public String upper() {
        return text.toUpperCase();
    }

    @Override
    public String toString() {
        return type + "(" + text + ")";
    }
}
