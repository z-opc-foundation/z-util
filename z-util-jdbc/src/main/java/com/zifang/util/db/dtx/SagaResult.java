package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Saga 执行结果：成功与否、已执行的步骤、已补偿的步骤、失败步骤与失败原因。
 */
public class SagaResult {

    private final boolean success;
    private final List<String> executed;
    private final List<String> compensated;
    private final String failedStep;
    private final Throwable failure;
    private final List<Throwable> compensationErrors;

    SagaResult(boolean success, List<String> executed, List<String> compensated,
               String failedStep, Throwable failure, List<Throwable> compensationErrors) {
        this.success = success;
        this.executed = Collections.unmodifiableList(new ArrayList<>(executed));
        this.compensated = Collections.unmodifiableList(new ArrayList<>(compensated));
        this.failedStep = failedStep;
        this.failure = failure;
        this.compensationErrors = Collections.unmodifiableList(new ArrayList<>(compensationErrors));
    }

    public boolean isSuccess() {
        return success;
    }

    public List<String> executed() {
        return executed;
    }

    public List<String> compensated() {
        return compensated;
    }

    public String failedStep() {
        return failedStep;
    }

    public Throwable failure() {
        return failure;
    }

    public List<Throwable> compensationErrors() {
        return compensationErrors;
    }
}
