package com.zifang.util.monitor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ThreadMonitorTest类。
 */
public class ThreadMonitorTest {

    @Test
    /**
     * testThreadMonitorExists方法。
     */
    public void testThreadMonitorExists() {
        com.zifang.util.monitor.thread.ThreadMonitor monitor = new com.zifang.util.monitor.thread.ThreadMonitor();
        assertNotNull(monitor);
    }
    @Test
    public void testThreadMonitorProvidesStatus() {
        com.zifang.util.monitor.thread.ThreadMonitor monitor =
                new com.zifang.util.monitor.thread.ThreadMonitor();
        assertEquals("thread", monitor.componentName());
        assertNotNull(monitor.status());
        assertEquals(com.zifang.util.monitor.thread.StatusLevel.OK, monitor.status().getLevel());
        assertTrue(monitor.status().getStatus().contains("activeThreads="));
    }

}
