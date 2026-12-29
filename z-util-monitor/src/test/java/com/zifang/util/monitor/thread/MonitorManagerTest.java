package com.zifang.util.monitor.thread;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;


/**
 * MonitorManagerTest类。
 */
public class MonitorManagerTest {

    private MonitorManager monitorManager;

    @BeforeEach
    /**
     * setUp方法。
     */
    public void setUp() {
        monitorManager = new MonitorManager();
    }

    @AfterEach
    /**
     * tearDown方法。
     */
    public void tearDown() {
        if (monitorManager != null) {
            monitorManager.shutdown(false);
        }
    }

    @Test
    /**
     * testMonitorManagerCreation方法。
     */
    public void testMonitorManagerCreation() {
        assertNotNull(monitorManager);
    }

    @Test
    /**
     * testAddAllMonitor方法。
     */
    public void testAddAllMonitor() {
        List<Monitorable> monitorables = new ArrayList<>();
        Map<Long, List<Monitorable>> aggregation = new HashMap<>();
        aggregation.put(1000L, monitorables);

        monitorManager.addAllMonitor(aggregation);
        // Should not throw exception
    }

    @Test
    /**
     * testAddAllMonitorTwice方法。
     */
    public void testAddAllMonitorTwice() {
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> {
        List<Monitorable> monitorables = new ArrayList<>();
        Map<Long, List<Monitorable>> aggregation = new HashMap<>();
        aggregation.put(1000L, monitorables);

        monitorManager.addAllMonitor(aggregation);
        monitorManager.addAllMonitor(aggregation); // Should throw exception
        });
    }

    @Test
    /**
     * testShutdown方法。
     */
    public void testShutdown() {
        monitorManager.shutdown(false);
        monitorManager.shutdown(true);
        // Should not throw exception
    }
}
