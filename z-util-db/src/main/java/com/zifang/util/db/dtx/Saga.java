package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Saga 事务定义：有序的正向步骤序列，每个步骤可带一个补偿动作。
 */
public class Saga {

    private final String name;
    private final List<SagaStep> steps = new ArrayList<>();

    public Saga(String name) {
        this.name = name == null || name.isEmpty() ? "saga" : name;
    }

    public static Saga named(String name) {
        return new Saga(name);
    }

    public Saga step(String stepName, Runnable action, Runnable compensation) {
        steps.add(new SagaStep(stepName, action, compensation));
        return this;
    }

    public Saga step(String stepName, Runnable action) {
        return step(stepName, action, null);
    }

    public String name() {
        return name;
    }

    public List<SagaStep> steps() {
        return Collections.unmodifiableList(steps);
    }
}
