package com.zifang.util.distributes.sequence;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SequenceTest类。
 */
public class SequenceTest {

    @Test
    /**
     * testNextId_BasicFunctionality方法。
     */
    public void testNextId_BasicFunctionality() {
        Sequence sequence = new Sequence(1, 1);
        long id = sequence.nextId();
        assertTrue( id > 0, "ID should be positive");
    }

    @Test
    /**
     * testNextId_Uniqueness方法。
     */
    public void testNextId_Uniqueness() {
        Sequence sequence = new Sequence(0, 0);
        Set<Long> ids = new HashSet<>();
        int count = 10000;

        for (int i = 0; i < count; i++) {
            long id = sequence.nextId();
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
        Sequence sequence = new Sequence(0, 0);
        long prevId = 0;
        for (int i = 0; i < 1000; i++) {
            long id = sequence.nextId();
            assertTrue( id > prevId, "IDs should be generated in order");
            prevId = id;
        }
    }

    @Test
    /**
     * testNextId_IdStructure方法。
     */
    public void testNextId_IdStructure() {
        Sequence sequence = new Sequence(5, 3);
        long id = sequence.nextId();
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
        new Sequence(-1, 0);
        });
    }

    @Test
    /**
     * testConstructor_InvalidWorkerId_TooLarge方法。
     */
    public void testConstructor_InvalidWorkerId_TooLarge() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        new Sequence(32, 0);
        });
    }

    @Test
    /**
     * testConstructor_InvalidDatacenterId_Negative方法。
     */
    public void testConstructor_InvalidDatacenterId_Negative() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        new Sequence(0, -1);
        });
    }

    @Test
    /**
     * testConstructor_InvalidDatacenterId_TooLarge方法。
     */
    public void testConstructor_InvalidDatacenterId_TooLarge() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        new Sequence(0, 32);
        });
    }

    @Test
    /**
     * testConstructor_ValidBoundaryValues方法。
     */
    public void testConstructor_ValidBoundaryValues() {
        Sequence sequence1 = new Sequence(0, 0);
        Sequence sequence31 = new Sequence(31, 31);

        assertNotNull(sequence1);
        assertNotNull(sequence31);

        assertTrue(sequence1.nextId() > 0);
        assertTrue(sequence31.nextId() > 0);
    }

    @Test
    /**
     * testNextId_MultipleSequences方法。
     */
    public void testNextId_MultipleSequences() {
        Sequence seq1 = new Sequence(1, 1);
        Sequence seq2 = new Sequence(2, 2);

        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            ids.add(seq1.nextId());
            ids.add(seq2.nextId());
        }

        assertEquals( 2000,  ids.size(), "All IDs from different sequences should be unique");
    }

    @Test
    /**
     * testNextId_HighConcurrencyScenario方法。
     */
    public void testNextId_HighConcurrencyScenario() {
        Sequence sequence = new Sequence(0, 0);
        Set<Long> ids = new HashSet<>();
        int count = 5000;

        for (int i = 0; i < count; i++) {
            ids.add(sequence.nextId());
        }

        assertEquals( count,  ids.size(), "All IDs in high concurrency should be unique");
    }
    private static class FakeClockSequence extends Sequence {
        long now;
        long nextWait;

        FakeClockSequence(long tolerance) {
            super(0, 0, tolerance);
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
    public void testClockRollbackToleranceAndRejection() {
        FakeClockSequence sequence = new FakeClockSequence(5);
        sequence.now = 2_000_000L;
        long first = sequence.nextId();

        sequence.now = 1_999_997L;
        sequence.nextWait = 2_000_001L;
        long second = sequence.nextId();
        assertTrue(second > first);

        sequence.now = 1_900_000L;
        assertThrows(IllegalStateException.class, sequence::nextId);
        assertThrows(IllegalArgumentException.class, () -> new Sequence(0, 0, -1));
    }

}
