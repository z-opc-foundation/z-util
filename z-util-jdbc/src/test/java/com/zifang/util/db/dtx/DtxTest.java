package com.zifang.util.db.dtx;

import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 分布式事务编排：Saga 逆序补偿、TCC 三阶段、AT 日志回滚。
 */
public class DtxTest {

    @Test
    public void sagaSuccessExecutesAllInOrder() {
        List<String> log = new ArrayList<>();
        Saga saga = Saga.named("order")
                .step("create", () -> log.add("create"), () -> log.add("undo-create"))
                .step("pay", () -> log.add("pay"), () -> log.add("undo-pay"));
        SagaResult result = new SagaCoordinator().execute(saga);
        Assert.assertTrue(result.isSuccess());
        Assert.assertEquals(Arrays.asList("create", "pay"), result.executed());
        Assert.assertTrue(result.compensated().isEmpty());
        Assert.assertEquals(Arrays.asList("create", "pay"), log);
    }

    @Test
    public void sagaFailureCompensatesInReverseOrder() {
        List<String> log = new ArrayList<>();
        Saga saga = Saga.named("order")
                .step("create", () -> log.add("create"), () -> log.add("undo-create"))
                .step("pay", () -> log.add("pay"), () -> log.add("undo-pay"))
                .step("ship", () -> {
                    log.add("ship");
                    throw new IllegalStateException("boom");
                }, () -> log.add("undo-ship"));
        SagaResult result = new SagaCoordinator().execute(saga);
        Assert.assertFalse(result.isSuccess());
        Assert.assertEquals("ship", result.failedStep());
        Assert.assertEquals(Arrays.asList("create", "pay"), result.executed());
        Assert.assertEquals(Arrays.asList("pay", "create"), result.compensated());
        Assert.assertTrue(result.failure() instanceof IllegalStateException);
    }

    @Test
    public void tccCommitsAllWhenTryAndConfirmSucceed() {
        List<String> log = new ArrayList<>();
        TccTransaction tx = TccTransaction.named("transfer")
                .participant("a", action("a", log, false))
                .participant("b", action("b", log, false));
        TccResult result = new TccCoordinator().execute(tx);
        Assert.assertTrue(result.isSuccess());
        Assert.assertEquals(Arrays.asList("try:a", "try:b", "confirm:a", "confirm:b"), log);
    }

    @Test
    public void tccCancelsTriedParticipantsWhenTryFails() {
        List<String> log = new ArrayList<>();
        TccTransaction tx = TccTransaction.named("transfer")
                .participant("a", action("a", log, false))
                .participant("b", action("b", log, true))
                .participant("c", action("c", log, false));
        TccResult result = new TccCoordinator().execute(tx);
        Assert.assertFalse(result.isSuccess());
        Assert.assertEquals(Arrays.asList("a"), result.tried());
        Assert.assertEquals(Arrays.asList("a"), result.cancelled());
        Assert.assertEquals(Arrays.asList("try:a", "try:b", "cancel:a"), log);
    }

    private static TccAction action(String id, List<String> log, boolean failTry) {
        return new TccAction() {
            @Override
            public void tryAction() {
                log.add("try:" + id);
                if (failTry) {
                    throw new IllegalStateException("try fail " + id);
                }
            }

            @Override
            public void confirm() {
                log.add("confirm:" + id);
            }

            @Override
            public void cancel() {
                log.add("cancel:" + id);
            }
        };
    }

    @Test
    public void atAppliesAllAndUndoesOnFailure() {
        List<String> log = new ArrayList<>();
        AtTransaction ok = AtTransaction.named("ok")
                .action(atAction("x", log, false))
                .action(atAction("y", log, false));
        AtResult okResult = new AtCoordinator().execute(ok);
        Assert.assertTrue(okResult.isSuccess());
        Assert.assertEquals(Arrays.asList("apply:x", "apply:y"), log);

        log.clear();
        AtTransaction failed = AtTransaction.named("failed")
                .action(atAction("x", log, false))
                .action(atAction("y", log, false))
                .action(atAction("z", log, true));
        AtResult failedResult = new AtCoordinator().execute(failed);
        Assert.assertFalse(failedResult.isSuccess());
        Assert.assertEquals(Arrays.asList("y", "x"), failedResult.undone());
        Assert.assertEquals(Arrays.asList("apply:x", "apply:y", "apply:z", "undo:y", "undo:x"), log);
    }

    private static AtAction atAction(String name, List<String> log, boolean failApply) {
        return new AtAction() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void apply() {
                log.add("apply:" + name);
                if (failApply) {
                    throw new IllegalStateException("apply fail " + name);
                }
            }

            @Override
            public void undo() {
                log.add("undo:" + name);
            }
        };
    }
}
