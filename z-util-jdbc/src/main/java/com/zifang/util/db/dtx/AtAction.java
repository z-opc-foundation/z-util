package com.zifang.util.db.dtx;

/**
 * AT 模式动作：apply 执行业务操作，undo 按事务日志回滚该操作。
 */
public interface AtAction {

    String name();

    void apply();

    void undo();
}
