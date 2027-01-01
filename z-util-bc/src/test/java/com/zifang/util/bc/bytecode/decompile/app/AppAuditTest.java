package com.zifang.util.bc.bytecode.decompile.app;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P2-9 回归：核心反编译入口不向 stdout 偷印源码/堆栈，失败统一抛 RuntimeException。
 */
public class AppAuditTest {

    private static byte[] fixture() throws Exception {
        try (InputStream is = AppAuditTest.class.getResourceAsStream("/testclass/TestClassParse1.class")) {
            assertNotNull(is);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    @Test
    public void coreDecompileDoesNotWriteStdoutAndPropagatesFailure() throws Exception {
        byte[] classBytes = fixture();
        PrintStream oldOut = System.out;
        PrintStream oldErr = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            PrintStream cap = new PrintStream(captured, true, StandardCharsets.UTF_8.name());
            System.setOut(cap);
            System.setErr(cap);
            String src = App.decompile(classBytes);
            assertTrue(src.contains("class TestClassParse1"));
            assertThrows(RuntimeException.class, () -> App.decompile(new byte[]{1, 2, 3}));
        } finally {
            System.setOut(oldOut);
            System.setErr(oldErr);
        }
        assertFalse(captured.toString(StandardCharsets.UTF_8.name()).contains("Exception"),
                "核心入口不应打印异常堆栈: " + captured);
        assertFalse(captured.toString(StandardCharsets.UTF_8.name()).contains("package testclass"),
                "核心入口不应向 stdout 打印源码: " + captured);
    }
}
