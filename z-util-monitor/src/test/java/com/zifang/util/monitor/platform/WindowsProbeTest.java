package com.zifang.util.monitor.platform;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Windows host/net 探针解析与契约测试。
 */
class WindowsProbeTest {

    @Test
    void hostProbeParsersHandleValidAndInvalidOutput() {
        assertEquals(123456L, WindowsHostProbe.parseUptimeMillis(Collections.singletonList("123456")));
        // 警告行跳过，找到后面的数值行
        assertEquals(9876L, WindowsHostProbe.parseUptimeMillis(
                Arrays.asList("Get-CimInstance : warning", "", " 9876 ")));
        assertEquals(1234L, WindowsHostProbe.parseUptimeMillis(Collections.singletonList("1234.0")));
        assertEquals(-1L, WindowsHostProbe.parseUptimeMillis(Collections.singletonList("not-a-number")));
        assertEquals(-1L, WindowsHostProbe.parseUptimeMillis(Collections.singletonList("-5")));
        assertEquals(-1L, WindowsHostProbe.parseUptimeMillis(null));

        assertEquals(42, WindowsHostProbe.parseHandleCount(Collections.singletonList("42")));
        assertEquals(7, WindowsHostProbe.parseHandleCount(Arrays.asList("", "7")));
        assertEquals(-1, WindowsHostProbe.parseHandleCount(Collections.singletonList("NaN")));
        assertEquals(-1, WindowsHostProbe.parseHandleCount(Collections.singletonList("-3")));
        assertEquals(-1, WindowsHostProbe.parseHandleCount(null));
    }

    @Test
    void netProbeParsesInterfaceCounters() {
        Map<String, long[]> counters = WindowsNetProbe.parseInterfaceCounters(Arrays.asList(
                "Ethernet|1000|2000|10|20",
                "Wi-Fi|3000|4000|30|40",
                "broken line",
                "Bad|1|2",
                "Negative|-1|2|3|4",
                "NonNumeric|a|b|c|d"));
        assertEquals(2, counters.size());
        long[] eth = counters.get("Ethernet");
        assertEquals(1000L, eth[0]); // 接收字节
        assertEquals(2000L, eth[1]); // 发送字节
        assertEquals(10L, eth[2]);   // 接收包数
        assertEquals(20L, eth[3]);   // 发送包数
        assertEquals(4000L, counters.get("Wi-Fi")[1]);
    }

    @Test
    void netProbeNormalizesTcpStates() {
        assertEquals(NetStatsProbe.STATE_ESTABLISHED, WindowsNetProbe.normalizeTcpState("Established"));
        assertEquals(NetStatsProbe.STATE_LISTEN, WindowsNetProbe.normalizeTcpState("Listen"));
        assertEquals(NetStatsProbe.STATE_LISTEN, WindowsNetProbe.normalizeTcpState("LISTENING"));
        assertEquals(NetStatsProbe.STATE_TIME_WAIT, WindowsNetProbe.normalizeTcpState("TimeWait"));
        assertEquals(NetStatsProbe.STATE_CLOSE_WAIT, WindowsNetProbe.normalizeTcpState("CloseWait"));
        assertEquals(NetStatsProbe.STATE_SYN_SENT, WindowsNetProbe.normalizeTcpState("SynSent"));
        assertEquals(NetStatsProbe.STATE_SYN_RECV, WindowsNetProbe.normalizeTcpState("SynReceived"));
        assertEquals(NetStatsProbe.STATE_SYN_RECV, WindowsNetProbe.normalizeTcpState("SYN_RECV"));
        assertEquals(NetStatsProbe.STATE_CLOSED, WindowsNetProbe.normalizeTcpState("Closed"));
        assertEquals("FIN_WAIT1", WindowsNetProbe.normalizeTcpState("FinWait1"));
        assertEquals("FIN_WAIT2", WindowsNetProbe.normalizeTcpState("FinWait2"));
        assertEquals("LAST_ACK", WindowsNetProbe.normalizeTcpState("LastAck"));
        assertEquals("DELETE_TCB", WindowsNetProbe.normalizeTcpState("DeleteTcb"));
        assertEquals(null, WindowsNetProbe.normalizeTcpState(null));
        assertEquals(null, WindowsNetProbe.normalizeTcpState("  "));

        Map<String, Integer> states = WindowsNetProbe.parseTcpStates(Arrays.asList(
                "Established", "", "Established", "Listen", "TimeWait"));
        assertEquals(Integer.valueOf(2), states.get(NetStatsProbe.STATE_ESTABLISHED));
        assertEquals(Integer.valueOf(1), states.get(NetStatsProbe.STATE_LISTEN));
        assertEquals(Integer.valueOf(1), states.get(NetStatsProbe.STATE_TIME_WAIT));
    }

    @Test
    void netProbeParsesNetstatFallback() {
        Map<String, Integer> states = WindowsNetProbe.parseNetstatTcpStates(Arrays.asList(
                "Active Connections",
                "  Proto  Local Address          Foreign Address        State           PID",
                "  TCP    127.0.0.1:8080         0.0.0.0:0              LISTENING       1234",
                "  TCP    127.0.0.1:5000         127.0.0.1:8080         ESTABLISHED     5678",
                "  UDP    0.0.0.0:53             *:*                                    9"));
        assertEquals(Integer.valueOf(1), states.get(NetStatsProbe.STATE_LISTEN));
        assertEquals(Integer.valueOf(1), states.get(NetStatsProbe.STATE_ESTABLISHED));
        assertFalse(states.containsKey("UDP"));
    }

    @Test
    void windowsProbesRespectContractOnAnyPlatform() {
        WindowsHostProbe host = new WindowsHostProbe();
        long uptime = host.uptimeMillis();
        assertTrue(uptime == -1 || uptime >= 0);
        int handles = host.openFileDescriptorCount();
        assertTrue(handles == -1 || handles >= 0);
        assertEquals(-1L, host.fileDescriptorLimit());

        WindowsNetProbe net = new WindowsNetProbe();
        Map<String, long[]> counters = net.interfaceCounters();
        assertTrue(counters != null);
        counters.forEach((name, values) -> {
            assertFalse(name.isEmpty());
            assertEquals(4, values.length);
            for (long v : values) {
                assertTrue(v >= 0);
            }
        });
        Map<String, Integer> states = net.tcpStates();
        assertTrue(states != null);
        states.forEach((state, count) -> {
            assertFalse(state.isEmpty());
            assertTrue(count > 0);
        });
    }
}
