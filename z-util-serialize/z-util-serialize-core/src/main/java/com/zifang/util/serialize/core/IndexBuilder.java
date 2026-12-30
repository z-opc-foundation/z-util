package com.zifang.util.serialize.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 索引构建器：在序列化过程中跟踪每个字段的 offset/length。
 *
 * <p>用法：</p>
 * <pre>{@code
 * ByteArrayOutputStream bodyBuf = new ByteArrayOutputStream();
 * ZOutput zout = new ZOutput(bodyBuf);
 * IndexBuilder ib = new IndexBuilder(zout);
 *
 * // 序列化字段时调用 ib.writeTag() 而不是 zout.writeTag()
 * ib.writeTag(fieldId, wireType);
 * zout.writeSignedVarLong(value);
 * ib.recordFieldEnd(fieldId, ib.currentOffset()); // dataStartOffset 可为写入数据前的偏移
 *
 * FieldIndex index = ib.build();
 * byte[] indexBytes = index.encode();
 * }</pre>
 */
public final class IndexBuilder {

    private final ZOutput delegate;
    private final long baseWritten;
    private final List<FieldIndex.Entry> entries = new ArrayList<>();
    private int pendingIndex = -1;
    private int currentOffset;

    public IndexBuilder(ZOutput delegate) {
        this.delegate = delegate;
        this.baseWritten = delegate == null ? 0 : delegate.bytesWritten();
        this.currentOffset = 0;
    }

    private void syncOffset() {
        if (delegate == null) {
            return;
        }
        long written = delegate.bytesWritten() - baseWritten;
        if (written > Integer.MAX_VALUE) {
            throw new IllegalStateException("已写入字节数超过 int 上限: " + written);
        }
        if (written > currentOffset) {
            currentOffset = (int) written;
        }
    }

    private void finalizePending() {
        if (pendingIndex < 0 || pendingIndex >= entries.size()) {
            return;
        }
        syncOffset();
        FieldIndex.Entry entry = entries.get(pendingIndex);
        int length = Math.max(0, currentOffset - entry.offset);
        entries.set(pendingIndex, new FieldIndex.Entry(entry.fieldId, entry.offset, length));
        pendingIndex = -1;
    }

    /** 包装 writeTag，记录字段起始位置。 */
    public void writeTag(int fieldId, int wireType) throws IOException {
        syncOffset();
        finalizePending();
        int offset = currentOffset;
        entries.add(new FieldIndex.Entry(fieldId, offset, 0));
        pendingIndex = entries.size() - 1;
        delegate.writeTag(fieldId, wireType);
        syncOffset();
    }

    /** 记录字段数据长度（在字段写入后调用）。 */
    public void recordFieldEnd(int fieldId, int dataStartOffset) {
        syncOffset();
        int idx = pendingIndex;
        if (idx < 0) {
            for (int i = entries.size() - 1; i >= 0; i--) {
                FieldIndex.Entry e = entries.get(i);
                if (e.fieldId == fieldId && e.length == 0) {
                    idx = i;
                    break;
                }
            }
        }
        if (idx >= 0 && idx < entries.size()) {
            FieldIndex.Entry entry = entries.get(idx);
            int length = Math.max(0, currentOffset - entry.offset);
            entries.set(idx, new FieldIndex.Entry(entry.fieldId, entry.offset, length));
            if (idx == pendingIndex) {
                pendingIndex = -1;
            }
            return;
        }
        int actualStart = dataStartOffset > 0 ? dataStartOffset : Math.max(0, currentOffset);
        entries.add(new FieldIndex.Entry(fieldId, actualStart, Math.max(0, currentOffset - actualStart)));
    }

    /** 直接记录字段完整偏移和长度。 */
    public void recordField(int fieldId, int offset, int length) {
        syncOffset();
        finalizePending();
        entries.add(new FieldIndex.Entry(fieldId, offset, length));
        currentOffset = offset + length;
        pendingIndex = -1;
    }

    /** 获取当前写入偏移。 */
    public int currentOffset() {
        syncOffset();
        return currentOffset;
    }

    /** 委托写入操作。 */
    public ZOutput delegate() {
        return delegate;
    }

    /** 构建索引（会自动收尾最后一个尚未 recordFieldEnd 的字段）。 */
    public FieldIndex build() {
        syncOffset();
        finalizePending();
        FieldIndex.Builder builder = FieldIndex.builder();
        for (FieldIndex.Entry entry : entries) {
            builder.add(entry.fieldId, entry.offset, entry.length);
        }
        return builder.build();
    }

    /** 计算 varint 编码所需字节数。 */
    static int varIntSize(int v) {
        int size = 0;
        do {
            v >>>= 7;
            size++;
        } while (v != 0);
        return size;
    }
}
