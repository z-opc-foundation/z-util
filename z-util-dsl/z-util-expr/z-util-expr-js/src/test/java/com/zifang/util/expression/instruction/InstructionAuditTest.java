package com.zifang.util.expression.instruction;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 指令执行审计回归：静态指令表只读稳定、并发执行变量隔离、CommandParser 只吞非法输入。
 */
public class InstructionAuditTest {

    @Test
    public void instructionMapIsStableAndUnmodifiable() {
        java.lang.reflect.Method before = InstructionDefine.instructionMap.get("idda");
        InstructionDefine.init();
        assertSame(before, InstructionDefine.instructionMap.get("idda"));
        assertThrows(UnsupportedOperationException.class,
                () -> InstructionDefine.instructionMap.put("x", null));
    }

    @Test
    public void concurrentExecutionKeepsWorkingVariablesIsolated() throws Exception {
        InstructionExecutor executor = new InstructionExecutor();
        executor.setVariable("x", "init");

        CountDownLatch enteredWait = new CountDownLatch(1);
        CountDownLatch releaseWait = new CountDownLatch(1);
        InstructionRegister.register("TEST_WAIT", (InstructionRegister.InstructionHandler) (stack, params) -> {
            enteredWait.countDown();
            try {
                if (!releaseWait.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("等待超时");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return null;
        });

        AtomicReference<Object> firstResult = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread first = new Thread(() -> {
            try {
                List<Instruction> commands = Arrays.asList(
                        Instruction.of("PUSH", new Object[]{"A"}),
                        Instruction.of("STORE", new Object[]{"x"}),
                        Instruction.of("TEST_WAIT", new Object[0]),
                        Instruction.of("LOAD", new Object[]{"x"}));
                firstResult.set(executor.execute(new OperatorStack(), commands));
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        try {
            first.start();
            assertTrue(enteredWait.await(5, TimeUnit.SECONDS), "第一线程应进入等待点");

            Object secondResult = executor.execute(new OperatorStack(),
                    Arrays.asList(Instruction.of("LOAD", new Object[]{"x"})));
            assertEquals("init", secondResult, "另一线程不应看到未提交的工作变量");

            releaseWait.countDown();
            first.join(5000);
            assertNull(failure.get(), "第一线程执行失败: " + failure.get());
            assertEquals("A", firstResult.get());
            assertEquals("A", executor.getVariable("x"));
        } finally {
            releaseWait.countDown();
            InstructionRegister.unregister("TEST_WAIT");
        }
    }

    @Test
    public void commandParserReturnsNullForInvalidSyntax() {
        assertNull(CommandParser.parser("1 +"));
        assertNull(CommandParser.parser("1 @ 2"));
    }
}
