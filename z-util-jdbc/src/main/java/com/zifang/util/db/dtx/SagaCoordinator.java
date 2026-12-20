package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.List;

/**
 * Saga 编排器：按顺序执行步骤，任一步失败则逆序对已成功步骤执行补偿。
 * <p>
 * 补偿动作自身失败不中断后续补偿（尽力而为，全部记录到补偿错误里）。
 */
public class SagaCoordinator {

    public SagaResult execute(Saga saga) {
        if (saga == null) {
            throw new IllegalArgumentException("saga 不能为空");
        }
        List<String> executed = new ArrayList<>();
        List<Throwable> compensationErrors = new ArrayList<>();
        List<SagaStep> completed = new ArrayList<>();
        String failedStep = null;
        Throwable failure = null;

        for (SagaStep step : saga.steps()) {
            try {
                step.action().run();
                completed.add(step);
                executed.add(step.name());
            } catch (RuntimeException | Error e) {
                failedStep = step.name();
                failure = e;
                break;
            }
        }

        List<String> compensated = new ArrayList<>();
        if (failure != null) {
            for (int i = completed.size() - 1; i >= 0; i--) {
                SagaStep step = completed.get(i);
                if (step.compensation() == null) {
                    continue;
                }
                try {
                    step.compensation().run();
                    compensated.add(step.name());
                } catch (RuntimeException | Error e) {
                    compensationErrors.add(e);
                }
            }
        }
        return new SagaResult(failure == null, executed, compensated, failedStep, failure, compensationErrors);
    }
}
