package com.zifang.util.zlang.sql.engine.ast;

/**
 * 复合查询的 UNION 分支：{@code UNION [ALL] <select>}。
 * <p>
 * 由 {@link SelectStmt#getUnions()} 挂在首分支上；执行时左右两侧按列位置对齐，
 * 非 ALL 时对合并结果去重。
 */
public class UnionBranch {

    private final SelectStmt select;
    private final boolean all;

    public UnionBranch(SelectStmt select, boolean all) {
        this.select = select;
        this.all = all;
    }

    public SelectStmt getSelect() {
        return select;
    }

    public boolean isAll() {
        return all;
    }

    @Override
    public String toString() {
        return (all ? " UNION ALL " : " UNION ") + select;
    }
}
