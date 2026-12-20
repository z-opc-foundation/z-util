package com.zifang.util.db.dtx;

/**
 * TCC 参与者动作：Try 预留资源、Confirm 确认、Cancel 释放。
 */
public interface TccAction {

    /** 预留资源；抛异常视为 Try 失败。 */
    void tryAction();

    /** 确认提交；仅在全部 Try 成功后调用。 */
    void confirm();

    /** 取消释放；仅在 Try 成功但事务未确认时调用。 */
    void cancel();
}
