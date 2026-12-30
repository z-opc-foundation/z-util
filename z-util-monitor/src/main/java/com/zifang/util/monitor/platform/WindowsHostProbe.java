package com.zifang.util.monitor.platform;

import java.util.List;

/**
 * Windows 宿主机探针 —— 通过 PowerShell 读取 Windows 原生读数。
 * <p>
 * 没有 {@code /proc}，也没有 HotSpot 的 {@code UnixOperatingSystemMXBean}：
 * 开机时长取 {@code Win32_OperatingSystem.LastBootUpTime} 与当前时间差；
 * 文件描述符占用用当前进程的句柄数（{@code Get-Process.HandleCount}）近似；
 * Windows 没有每进程文件描述符软上限，故 {@link #fileDescriptorLimit()} 按契约返回 -1。
 * </p>
 * <p>
 * PowerShell 缺失、执行超时或输出无法解析时，所有方法都按契约返回 -1，绝不抛异常。
 * </p>
 *
 * @author zifang
 */
public class WindowsHostProbe implements HostProbe {

    @Override
    public long uptimeMillis() {
        try {
            List<String> lines = Exec.lines("powershell", "-NoProfile", "-NonInteractive", "-Command",
                    "$os = Get-CimInstance Win32_OperatingSystem; "
                            + "[int64]((Get-Date) - $os.LastBootUpTime).TotalMilliseconds");
            return parseUptimeMillis(lines);
        } catch (Throwable e) {
            return -1;
        }
    }

    @Override
    public int openFileDescriptorCount() {
        try {
            long pid = ProcessHandle.current().pid();
            List<String> lines = Exec.lines("powershell", "-NoProfile", "-NonInteractive", "-Command",
                    "(Get-Process -Id " + pid + " -ErrorAction SilentlyContinue).HandleCount");
            return parseHandleCount(lines);
        } catch (Throwable e) {
            return -1;
        }
    }

    @Override
    public long fileDescriptorLimit() {
        // Windows 没有每进程文件描述符软上限（句柄表由内核按可用资源管理）
        return -1;
    }

    /**
     * 解析 PowerShell 输出的开机时长毫秒数。
     *
     * @param lines PowerShell stdout 行
     * @return 毫秒；解析不了返回 -1
     */
    static long parseUptimeMillis(List<String> lines) {
        if (lines == null) {
            return -1;
        }
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                long millis = Long.parseLong(trimmed);
                return millis >= 0 ? millis : -1;
            } catch (NumberFormatException ignored) {
                try {
                    double millis = Double.parseDouble(trimmed);
                    return millis >= 0 ? (long) millis : -1;
                } catch (NumberFormatException ignoredAgain) {
                    // 非数字行（警告/横幅）跳过
                }
            }
        }
        return -1;
    }

    /**
     * 解析 PowerShell 输出的句柄数。
     *
     * @param lines PowerShell stdout 行
     * @return 句柄数；解析不了返回 -1
     */
    static int parseHandleCount(List<String> lines) {
        if (lines == null) {
            return -1;
        }
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                int count = Integer.parseInt(trimmed);
                return count >= 0 ? count : -1;
            } catch (NumberFormatException ignored) {
                // 非数字行跳过
            }
        }
        return -1;
    }
}
