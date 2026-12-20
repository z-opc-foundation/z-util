package com.zifang.util.kv;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 引擎运行统计 + 慢操作环形缓存。所有记录都在引擎锁内发生，直接读写即可。 */
public final class KvMetrics {

    private static final int SLOW_CAPACITY = 32;
    private static final int RECENT_CAPACITY = 64;

    private long getCount;
    private long putCount;
    private long deleteCount;
    private long batchCount;
    private long scanCount;
    private long errorCount;
    private long compactionCount;
    private long flushCount;
    private long walBytes;
    private long walFrames;
    private long totalLatencyNanos;
    private long maxLatencyNanos;
    private long slowOpCount;
    private final long[] slowOps = new long[SLOW_CAPACITY];
    private int slowPos;
    private int slowSize;
    private final long[] recentLatency = new long[RECENT_CAPACITY];
    private int recentPos;
    private int recentSize;
    private long recoveredWalFrames;
    private long skippedWalFrames;
    private long truncatedBytes;
    private long recoveredLastSeq;
    private long slowThresholdNanos;

    void setSlowThresholdNanos(long nanos) {
        this.slowThresholdNanos = nanos;
    }

    void recordOp(String op, long nanos) {
        totalLatencyNanos += nanos;
        maxLatencyNanos = Math.max(maxLatencyNanos, nanos);
        recentLatency[recentPos] = nanos;
        recentPos = (recentPos + 1) % RECENT_CAPACITY;
        if (recentSize < RECENT_CAPACITY) {
            recentSize++;
        }
        if (nanos >= slowThresholdNanos && slowThresholdNanos > 0) {
            slowOpCount++;
            slowOps[slowPos] = nanos;
            slowPos = (slowPos + 1) % SLOW_CAPACITY;
            if (slowSize < SLOW_CAPACITY) {
                slowSize++;
            }
        }
        switch (op) {
            case "get" -> getCount++;
            case "put" -> putCount++;
            case "delete" -> deleteCount++;
            case "batch" -> batchCount++;
            case "scan" -> scanCount++;
            case "error" -> errorCount++;
            case "compaction" -> compactionCount++;
            case "flush" -> flushCount++;
            default -> {
            }
        }
    }

    void addWalBytes(long n) {
        walBytes += n;
        walFrames++;
    }

    void recordRecovery(int validFrames, int skippedFrames, long truncatedBytes, long lastSeq) {
        recoveredWalFrames = validFrames;
        skippedWalFrames = skippedFrames;
        this.truncatedBytes = truncatedBytes;
        recoveredLastSeq = lastSeq;
    }

    public Map<String, Object> snapshot() {
        java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("getCount", getCount);
        m.put("putCount", putCount);
        m.put("deleteCount", deleteCount);
        m.put("batchCount", batchCount);
        m.put("scanCount", scanCount);
        m.put("errorCount", errorCount);
        m.put("compactionCount", compactionCount);
        m.put("flushCount", flushCount);
        m.put("walBytes", walBytes);
        m.put("walFrames", walFrames);
        long ops = getCount + putCount + deleteCount + batchCount + scanCount;
        m.put("totalOps", ops);
        m.put("avgLatencyMicros", ops == 0 ? 0.0 : (double) totalLatencyNanos / ops / 1000.0);
        m.put("maxLatencyMicros", maxLatencyNanos / 1000.0);
        m.put("slowOpCount", slowOpCount);
        m.put("recoveredWalFrames", recoveredWalFrames);
        m.put("skippedWalFrames", skippedWalFrames);
        m.put("truncatedBytes", truncatedBytes);
        m.put("recoveredLastSeq", recoveredLastSeq);
        m.put("recentLatencyMicros", recentLatencyList());
        return m;
    }

    private List<Double> recentLatencyList() {
        List<Double> out = new ArrayList<>();
        int n = recentSize;
        for (int i = 0; i < n; i++) {
            int idx = (recentPos - n + i + RECENT_CAPACITY) % RECENT_CAPACITY;
            out.add(recentLatency[idx] / 1000.0);
        }
        return out;
    }
}
