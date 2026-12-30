package com.zifang.util.monitor.platform;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Windows 网络探针 —— 通过 PowerShell 读取网卡统计与 TCP 连接状态。
 * <p>
 * 网卡计数走 {@code Get-NetAdapterStatistics}，每行输出 {@code Name|ReceivedBytes|SentBytes|ReceivedPackets|SentPackets}；
 * TCP 状态走 {@code Get-NetTCPConnection} 的 {@code State} 枚举（PascalCase 文本），
 * 统一归一化为 {@link NetStatsProbe} 约定的英文状态名。PowerShell 不可用时尝试
 * {@code netstat -ano -p tcp} 兜底；两条路径都拿不到时返回空 Map。
 * </p>
 *
 * @author zifang
 */
public class WindowsNetProbe implements NetStatsProbe {

    private static final String POWERSHELL = "powershell";

    @Override
    public Map<String, long[]> interfaceCounters() {
        try {
            List<String> lines = Exec.lines(POWERSHELL, "-NoProfile", "-NonInteractive", "-Command",
                    "Get-NetAdapterStatistics | ForEach-Object { $_.Name + '|' + $_.ReceivedBytes + '|' + $_.SentBytes + '|' + $_.ReceivedUnicastPackets + '|' + $_.SentUnicastPackets }");
            return lines.isEmpty() ? new LinkedHashMap<>() : parseInterfaceCounters(lines);
        } catch (Throwable e) {
            return new LinkedHashMap<>();
        }
    }

    @Override
    public Map<String, Integer> tcpStates() {
        try {
            List<String> lines = Exec.lines(POWERSHELL, "-NoProfile", "-NonInteractive", "-Command",
                    "Get-NetTCPConnection -ErrorAction SilentlyContinue | Select-Object -ExpandProperty State");
            Map<String, Integer> states = lines.isEmpty()
                    ? new LinkedHashMap<>() : parseTcpStates(lines);
            if (states.isEmpty()) {
                List<String> netstat = Exec.lines("netstat", "-ano", "-p", "tcp");
                if (!netstat.isEmpty()) {
                    states = parseNetstatTcpStates(netstat);
                }
            }
            return states;
        } catch (Throwable e) {
            return new LinkedHashMap<>();
        }
    }

    /**
     * 解析 PowerShell 输出的网卡统计行。
     *
     * @param lines ListString类型参数
     * @return MapStringLongArray类型返回值，值为 {接收字节, 发送字节, 接收包数, 发送包数}
     */
    static Map<String, long[]> parseInterfaceCounters(List<String> lines) {
        Map<String, long[]> counters = new LinkedHashMap<>();
        if (lines == null) {
            return counters;
        }
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] columns = trimmed.split("\\|");
            if (columns.length < 5) {
                continue;
            }
            String name = columns[0].trim();
            if (name.isEmpty()) {
                continue;
            }
            try {
                long bytesReceived = Long.parseLong(columns[1].trim());
                long bytesSent = Long.parseLong(columns[2].trim());
                long packetsReceived = Long.parseLong(columns[3].trim());
                long packetsSent = Long.parseLong(columns[4].trim());
                if (bytesReceived < 0 || bytesSent < 0 || packetsReceived < 0 || packetsSent < 0) {
                    continue;
                }
                counters.put(name, new long[]{bytesReceived, bytesSent, packetsReceived, packetsSent});
            } catch (NumberFormatException ignored) {
                // 非法行跳过
            }
        }
        return counters;
    }

    /**
     * 解析 PowerShell {@code Get-NetTCPConnection} 的状态名输出。
     *
     * @param lines ListString类型参数
     * @return MapStringInteger类型返回值，键为归一化状态名
     */
    static Map<String, Integer> parseTcpStates(List<String> lines) {
        Map<String, Integer> states = new LinkedHashMap<>();
        if (lines == null) {
            return states;
        }
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String raw = line.trim();
            if (raw.isEmpty()) {
                continue;
            }
            String state = normalizeTcpState(raw);
            if (state != null && !state.isEmpty()) {
                states.merge(state, 1, Integer::sum);
            }
        }
        return states;
    }

    /**
     * 解析 Windows {@code netstat -ano -p tcp} 输出，取协议后的状态列。
     *
     * @param lines ListString类型参数
     * @return MapStringInteger类型返回值，键为归一化状态名
     */
    static Map<String, Integer> parseNetstatTcpStates(List<String> lines) {
        Map<String, Integer> states = new LinkedHashMap<>();
        if (lines == null) {
            return states;
        }
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (!trimmed.startsWith("TCP") && !trimmed.startsWith("tcp")) {
                continue;
            }
            String[] columns = trimmed.split("\\s+");
            if (columns.length < 4) {
                continue;
            }
            String state = normalizeTcpState(columns[3]);
            if (state != null && !state.isEmpty()) {
                states.merge(state, 1, Integer::sum);
            }
        }
        return states;
    }

    /**
     * 把 Windows 状态名（Established / Listen / TimeWait / SYN_RECV / LISTENING 等）
     * 归一化为 {@link NetStatsProbe} 约定的状态名。
     *
     * @param raw 原始状态文本
     * @return 归一化状态名；raw 为空时返回 null
     */
    static String normalizeTcpState(String raw) {
        if (raw == null) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (upper.isEmpty()) {
            return null;
        }
        switch (upper) {
            case "ESTABLISHED":
                return NetStatsProbe.STATE_ESTABLISHED;
            case "SYN_SENT":
            case "SYNSENT":
                return NetStatsProbe.STATE_SYN_SENT;
            case "SYN_RECV":
            case "SYN_RECEIVED":
            case "SYNRECV":
            case "SYNRECEIVED":
                return NetStatsProbe.STATE_SYN_RECV;
            case "TIME_WAIT":
            case "TIMEWAIT":
                return NetStatsProbe.STATE_TIME_WAIT;
            case "CLOSE_WAIT":
            case "CLOSEWAIT":
                return NetStatsProbe.STATE_CLOSE_WAIT;
            case "LISTEN":
            case "LISTENING":
                return NetStatsProbe.STATE_LISTEN;
            case "CLOSED":
                return NetStatsProbe.STATE_CLOSED;
            case "FIN_WAIT1":
            case "FINWAIT1":
                return "FIN_WAIT1";
            case "FIN_WAIT2":
            case "FINWAIT2":
                return "FIN_WAIT2";
            case "CLOSING":
                return "CLOSING";
            case "LAST_ACK":
            case "LASTACK":
                return "LAST_ACK";
            case "DELETE_TCB":
            case "DELETETCB":
                return "DELETE_TCB";
            case "BOUND":
                return "BOUND";
            default:
                return upper;
        }
    }
}
