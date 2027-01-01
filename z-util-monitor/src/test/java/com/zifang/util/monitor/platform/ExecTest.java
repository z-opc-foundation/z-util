package com.zifang.util.monitor.platform;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exec 外部命令执行器测试（stdout/stderr 并发消费与超时）。
 */
public class ExecTest {

    @Test
    public void returnsStdoutLines() {
        List<String> lines = Exec.lines("sh", "-c", "echo first; echo second");
        assertEquals(2, lines.size(), lines.toString());
        assertEquals("first", lines.get(0));
        assertEquals("second", lines.get(1));
    }

    @Test
    public void drainsLargeStderrWithoutBlocking() {
        // 向 stderr 写入远超管道缓冲的数据：若不并发消费会阻塞直到超时
        List<String> lines = Exec.lines(3, "sh", "-c",
                "head -c 200000 /dev/zero >&2; echo done");
        assertTrue(lines.contains("done"), lines.toString());
    }

    @Test
    public void timesOutAndReturnsEmpty() {
        long start = System.currentTimeMillis();
        List<String> lines = Exec.lines(1, "sh", "-c", "sleep 10");
        long elapsed = System.currentTimeMillis() - start;
        assertTrue(lines.isEmpty(), lines.toString());
        assertTrue(elapsed < 5000, "timeout should trigger near 1s, elapsed=" + elapsed);
    }

    @Test
    public void nonexistentCommandReturnsEmpty() {
        assertTrue(Exec.lines("definitely-not-a-command-z-util").isEmpty());
    }
}
