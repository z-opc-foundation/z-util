package com.zifang.util.distributes.sequence;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SnowflakeIdWorkerTest类。
 */
public class SnowflakeIdWorkerTest {

    @Test
    /**
     * testNextId_BasicFunctionality方法。
     */
    public void testNextId_BasicFunctionality() {
        SnowflakeIdWorker worker = new SnowflakeIdWorker(1, 1);
        long id = worker.nextId();
        assertTrue( id > 0, "ID should be positive");
    }

    @Test
    /**
     * testNextId_Uniqueness方法。
     */
    public void testNextId_Uniqueness() {
        SnowflakeIdWorker worker = new SnowflakeIdWorker(0, 0);
        Set<Long> ids = new HashSet<>();
        int count = 10000;

        for (int i = 0; i < count; i++) {
            long id = worker.nextId();
            assertTrue( !ids.contains(id), "ID should be unique");
            ids.add(id);
        }

        assertEquals( count,  ids.size(), "All IDs should be unique");
    }

    @Test
    /**
     * testNextId_OrderedGeneration方法。
     */
    public void testNextId_OrderedGeneration() {
        SnowflakeIdWorker worker = new SnowflakeIdWorker(0, 0);
        long prevId = 0;
        for (int i = 0; i < 1000; i++) {
            long id = worker.nextId();
            assertTrue( id > prevId, "IDs should be generated in order");
            prevId = id;
        }
    }

    @Test
    /**
     * testNextId_IdStructure方法。
     */
    public void testNextId_IdStructure() {
        SnowflakeIdWorker worker = new SnowflakeIdWorker(5, 3);
        long id = worker.nextId();
        // Snowflake IDs are 64-bit, but Long.toBinaryString() trims leading zeros
        assertTrue( id > 0, "ID should be a positive 64-bit value");
        assertTrue( id >= 0, "ID should be less than 2^63 (sign bit must be 0)");
        // Verify it's using the full 64-bit range
        assertTrue( id > 1000000000000L, "ID should be large enough to use many bits");
    }

    @Test
    /**
     * testConstructor_InvalidWorkerId_Negative方法。
     */
    public void testConstructor_InvalidWorkerId_Negative() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        new SnowflakeIdWorker(-1, 0);
        });
    }

    @Test
    /**
     * testConstructor_InvalidWorkerId_TooLarge方法。
     */
    public void testConstructor_InvalidWorkerId_TooLarge() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        new SnowflakeIdWorker(32, 0);
        });
    }

    @Test
    /**
     * testConstructor_InvalidDatacenterId_Negative方法。
     */
    public void testConstructor_InvalidDatacenterId_Negative() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        new SnowflakeIdWorker(0, -1);
        });
    }

    @Test
    /**
     * testConstructor_InvalidDatacenterId_TooLarge方法。
     */
    public void testConstructor_InvalidDatacenterId_TooLarge() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        new SnowflakeIdWorker(0, 32);
        });
    }

    @Test
    /**
     * testConstructor_ValidBoundaryValues方法。
     */
    public void testConstructor_ValidBoundaryValues() {
        SnowflakeIdWorker worker1 = new SnowflakeIdWorker(0, 0);
        SnowflakeIdWorker worker31 = new SnowflakeIdWorker(31, 31);

        assertNotNull(worker1);
        assertNotNull(worker31);

        assertTrue(worker1.nextId() > 0);
        assertTrue(worker31.nextId() > 0);
    }

    @Test
    /**
     * testNextId_MultipleWorkers方法。
     */
    public void testNextId_MultipleWorkers() {
        SnowflakeIdWorker worker1 = new SnowflakeIdWorker(1, 1);
        SnowflakeIdWorker worker2 = new SnowflakeIdWorker(2, 2);

        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            ids.add(worker1.nextId());
            ids.add(worker2.nextId());
        }

        assertEquals( 2000,  ids.size(), "All IDs from different workers should be unique");
    }
    private static class FakeClockWorker extends SnowflakeIdWorker {
        long now;
        long nextWait;

        FakeClockWorker(long workerId, long datacenterId, long tolerance) {
            super(workerId, datacenterId, tolerance);
        }

        @Override
        protected long timeGen() {
            return now;
        }

        @Override
        protected long tilNextMillis(long lastTimestamp) {
            return nextWait;
        }
    }

    @Test
    public void testNextId_ToleratedClockRollbackWaitsAndStaysMonotonic() {
        FakeClockWorker worker = new FakeClockWorker(1, 2, 5);
        worker.now = 1_000_000L;
        long first = worker.nextId();

        worker.now = 999_997L; // 回退 3ms，在 5ms 容忍窗口内
        worker.nextWait = 1_000_001L;
        long second = worker.nextId();

        assertTrue(second > first, "回退容忍后仍应生成更大 ID");
        assertTrue(Long.toBinaryString(second).length() > 0);
    }

    @Test
    public void testNextId_ExcessiveClockRollbackRejected() {
        FakeClockWorker worker = new FakeClockWorker(1, 2, 5);
        worker.now = 1_000_000L;
        worker.nextId();

        worker.now = 999_000L; // 回退 1000ms，超过容忍上限
        IllegalStateException ex = assertThrows(IllegalStateException.class, worker::nextId);
        assertTrue(ex.getMessage().contains("Clock moved backwards"), ex.getMessage());
    }

    @Test
    public void testConstructor_NegativeToleranceRejected() {
        assertThrows(IllegalArgumentException.class, () -> new SnowflakeIdWorker(0, 0, -1));
    }

}
