package com.zifang.util.devops.git.operations.shell;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ShellExecutor 日志脱敏测试。
 */
public class ShellExecutorSanitizeTest {

    @Test
    public void redactsUrlUserInfo() {
        String raw = "fatal: unable to access 'https://user:secret@github.com/org/repo.git/': 403";
        String sanitized = ShellExecutor.sanitize(raw);
        assertFalse(sanitized.contains("secret"), sanitized);
        assertFalse(sanitized.contains("user:"), sanitized);
        assertTrue(sanitized.contains("https://***@github.com/org/repo.git/"), sanitized);
    }

    @Test
    public void redactsMultipleSchemesAndPreservesPlainText() {
        String raw = "http://a:b@h1/x ssh://u:p@h2/y https://plain.example/z";
        String sanitized = ShellExecutor.sanitize(raw);
        assertEquals("http://***@h1/x ssh://***@h2/y https://plain.example/z", sanitized);
        assertEquals("plain text", ShellExecutor.sanitize("plain text"));
        assertNull(ShellExecutor.sanitize(null));
        assertEquals("", ShellExecutor.sanitize(""));
    }
}
