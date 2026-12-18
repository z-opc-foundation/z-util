package com.zifang.util.db.session;

/**
 * 逻辑分页参数（对标 MyBatis RowBounds，在结果集上截取）。
 */
public class RowBounds {

    public static final RowBounds DEFAULT = new RowBounds(0, Integer.MAX_VALUE);

    private final int offset;
    private final int limit;

    public RowBounds(int offset, int limit) {
        this.offset = Math.max(0, offset);
        this.limit = limit;
    }

    public int getOffset() { return offset; }
    public int getLimit() { return limit; }
}
