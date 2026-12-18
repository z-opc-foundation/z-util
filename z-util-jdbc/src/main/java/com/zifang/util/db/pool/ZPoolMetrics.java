package com.zifang.util.db.pool;

/**
 * 连接池运行指标快照。
 */
public final class ZPoolMetrics {

    private final String poolName;
    private final int activeConnections;
    private final int idleConnections;
    private final int totalConnections;
    private final int waitingThreads;
    private final long connectionsCreated;
    private final long connectionsDestroyed;
    private final long acquiredCount;
    private final long releasedCount;
    private final long acquireTimeoutCount;
    private final long validationFailureCount;
    private final long totalBorrowWaitMs;
    private final long leakDetections;
    private final boolean suspended;

    public ZPoolMetrics(String poolName, int activeConnections, int idleConnections, int totalConnections,
                        int waitingThreads, long connectionsCreated, long connectionsDestroyed,
                        long acquiredCount, long releasedCount, long acquireTimeoutCount,
                        long validationFailureCount, long totalBorrowWaitMs, long leakDetections,
                        boolean suspended) {
        this.poolName = poolName;
        this.activeConnections = activeConnections;
        this.idleConnections = idleConnections;
        this.totalConnections = totalConnections;
        this.waitingThreads = waitingThreads;
        this.connectionsCreated = connectionsCreated;
        this.connectionsDestroyed = connectionsDestroyed;
        this.acquiredCount = acquiredCount;
        this.releasedCount = releasedCount;
        this.acquireTimeoutCount = acquireTimeoutCount;
        this.validationFailureCount = validationFailureCount;
        this.totalBorrowWaitMs = totalBorrowWaitMs;
        this.leakDetections = leakDetections;
        this.suspended = suspended;
    }

    public String getPoolName() { return poolName; }
    public int getActiveConnections() { return activeConnections; }
    public int getIdleConnections() { return idleConnections; }
    public int getTotalConnections() { return totalConnections; }
    public int getWaitingThreads() { return waitingThreads; }
    public long getConnectionsCreated() { return connectionsCreated; }
    public long getConnectionsDestroyed() { return connectionsDestroyed; }
    public long getAcquiredCount() { return acquiredCount; }
    public long getReleasedCount() { return releasedCount; }
    public long getAcquireTimeoutCount() { return acquireTimeoutCount; }
    public long getValidationFailureCount() { return validationFailureCount; }
    public long getTotalBorrowWaitMs() { return totalBorrowWaitMs; }
    public long getLeakDetections() { return leakDetections; }
    public boolean isSuspended() { return suspended; }

    @Override
    public String toString() {
        return "ZPoolMetrics{" +
                "poolName='" + poolName + '\'' +
                ", active=" + activeConnections +
                ", idle=" + idleConnections +
                ", total=" + totalConnections +
                ", waiting=" + waitingThreads +
                ", created=" + connectionsCreated +
                ", destroyed=" + connectionsDestroyed +
                ", acquired=" + acquiredCount +
                ", released=" + releasedCount +
                ", timeouts=" + acquireTimeoutCount +
                ", validationFailures=" + validationFailureCount +
                ", waitMs=" + totalBorrowWaitMs +
                '}';
    }
}
