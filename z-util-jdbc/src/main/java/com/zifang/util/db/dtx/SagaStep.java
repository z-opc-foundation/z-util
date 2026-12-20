package com.zifang.util.db.dtx;

/**
 * Saga 单个正向步骤及其补偿动作。
 */
public class SagaStep {

    private final String name;
    private final Runnable action;
    private final Runnable compensation;

    public SagaStep(String name, Runnable action, Runnable compensation) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("step name 不能为空");
        }
        if (action == null) {
            throw new IllegalArgumentException("step action 不能为空");
        }
        this.name = name;
        this.action = action;
        this.compensation = compensation;
    }

    public String name() {
        return name;
    }

    public Runnable action() {
        return action;
    }

    public Runnable compensation() {
        return compensation;
    }
}
