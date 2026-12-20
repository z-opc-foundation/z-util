package com.zifang.util.kv;

/** 打开时的 WAL 恢复诊断。 */
public final class RecoveryReport {

    private final int validFrames;
    private final int skippedFrames;
    private final long truncatedBytes;
    private final long lastSeq;

    RecoveryReport(int validFrames, int skippedFrames, long truncatedBytes, long lastSeq) {
        this.validFrames = validFrames;
        this.skippedFrames = skippedFrames;
        this.truncatedBytes = truncatedBytes;
        this.lastSeq = lastSeq;
    }

    public int validFrames() {
        return validFrames;
    }

    public int skippedFrames() {
        return skippedFrames;
    }

    public long truncatedBytes() {
        return truncatedBytes;
    }

    public long lastSeq() {
        return lastSeq;
    }

    @Override
    public String toString() {
        return "RecoveryReport{validFrames=" + validFrames
                + ", skippedFrames=" + skippedFrames
                + ", truncatedBytes=" + truncatedBytes
                + ", lastSeq=" + lastSeq + '}';
    }
}
