package com.zifang.util.monitor.platform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 平台探针包内部的外部命令执行器。
 * <p>
 * macOS 侧的探针靠 {@code sysctl} / {@code netstat} 取数，这里统一封装：
 * 只读 stdout、带超时、任何失败都返回空列表 —— 探针的契约是「拿不到就不产出」，
 * 命令执行失败不该变成采样异常。
 * </p>
 * <p>
 * stdout 与 stderr 必须并发消费：先读 stdout 到 EOF 再 waitFor 会被未消费的
 * stderr 管道写满阻塞，导致超时彻底失效。
 * </p>
 *
 * @author zifang
 */
final class Exec {

    private static final int TIMEOUT_SECONDS = 5;

    private Exec() {
    }

    /**
     * 执行外部命令并按行返回 stdout。
     *
     * @param command StringArray类型参数，命令与参数
     *
     * @return ListString类型返回值，失败或超时返回空列表
     */
    static List<String> lines(String... command) {
        return lines(TIMEOUT_SECONDS, command);
    }

    /**
     * 同 {@link #lines(String...)}，但允许指定超时秒数（便于测试与调用方定制）。
     */
    static List<String> lines(int timeoutSeconds, String... command) {
        Process process = null;
        try {
            Process started = new ProcessBuilder(command).start();
            process = started;
            List<String> out = Collections.synchronizedList(new ArrayList<String>());
            Thread outReader = new Thread(() -> collectLines(started.getInputStream(), out), "exec-stdout");
            Thread errReader = new Thread(() -> drain(started.getErrorStream()), "exec-stderr");
            outReader.setDaemon(true);
            errReader.setDaemon(true);
            outReader.start();
            errReader.start();

            boolean finished = started.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                started.destroyForcibly();
                joinQuietly(outReader);
                joinQuietly(errReader);
                return Collections.emptyList();
            }
            // 进程已经退出：等待读取线程把剩余缓冲读完（带上限，避免异常子进程拖死探针）
            joinQuietly(outReader);
            joinQuietly(errReader);
            if (!outReader.isAlive() && !errReader.isAlive()) {
                List<String> snapshot;
                synchronized (out) {
                    snapshot = new ArrayList<>(out);
                }
                return snapshot;
            }
            started.destroyForcibly();
            return Collections.emptyList();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return Collections.emptyList();
        } catch (IOException | RuntimeException e) {
            if (process != null) {
                process.destroyForcibly();
            }
            return Collections.emptyList();
        }
    }

    private static void collectLines(InputStream in, List<String> out) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                out.add(line);
            }
        } catch (IOException ignored) {
            // 进程被销毁时流关闭，忽略
        }
    }

    private static void drain(InputStream in) {
        byte[] buf = new byte[8192];
        try (InputStream stream = in) {
            while (stream.read(buf) >= 0) {
                // 消费掉 stderr，防止管道缓冲区写满阻塞子进程
            }
        } catch (IOException ignored) {
            // 忽略
        }
    }

    private static void joinQuietly(Thread thread) {
        try {
            thread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
