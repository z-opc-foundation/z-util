package com.zifang.util.doc.zip;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** zip 容器读写（OOXML/ODF 都是 zip 包）。 */
public final class ZipSupport {

    /** 默认单条目解压上限：64 MiB。 */
    public static final long DEFAULT_MAX_ENTRY_BYTES = 64L * 1024 * 1024;
    /** 默认总解压上限：256 MiB。 */
    public static final long DEFAULT_MAX_TOTAL_BYTES = 256L * 1024 * 1024;

    private static final int BUFFER_SIZE = 8192;

    private ZipSupport() {
    }

    /** 重复条目处理策略。 */
    public enum DuplicateEntryPolicy {
        /** 后出现的条目覆盖先出现的条目（与历史行为一致，默认）。 */
        REPLACE,
        /** 保留首次出现的条目，忽略后续同名条目。 */
        KEEP_FIRST,
        /** 遇到重复条目立即抛出 {@link IOException}。 */
        ERROR
    }

    /** 解压读取选项，默认带体积上限并采用 REPLACE 重名策略。 */
    public static final class ReadOptions {
        private final long maxEntryBytes;
        private final long maxTotalBytes;
        private final DuplicateEntryPolicy duplicatePolicy;

        private ReadOptions(long maxEntryBytes, long maxTotalBytes, DuplicateEntryPolicy duplicatePolicy) {
            if (maxEntryBytes <= 0) {
                throw new IllegalArgumentException("maxEntryBytes 必须大于 0");
            }
            if (maxTotalBytes <= 0) {
                throw new IllegalArgumentException("maxTotalBytes 必须大于 0");
            }
            this.maxEntryBytes = maxEntryBytes;
            this.maxTotalBytes = maxTotalBytes;
            this.duplicatePolicy = Objects.requireNonNull(duplicatePolicy, "duplicatePolicy 不能为 null");
        }

        public static ReadOptions defaults() {
            return new ReadOptions(DEFAULT_MAX_ENTRY_BYTES, DEFAULT_MAX_TOTAL_BYTES,
                    DuplicateEntryPolicy.REPLACE);
        }

        public static Builder builder() {
            return new Builder();
        }

        public long getMaxEntryBytes() {
            return maxEntryBytes;
        }

        public long getMaxTotalBytes() {
            return maxTotalBytes;
        }

        public DuplicateEntryPolicy getDuplicatePolicy() {
            return duplicatePolicy;
        }

        public static final class Builder {
            private long maxEntryBytes = DEFAULT_MAX_ENTRY_BYTES;
            private long maxTotalBytes = DEFAULT_MAX_TOTAL_BYTES;
            private DuplicateEntryPolicy duplicatePolicy = DuplicateEntryPolicy.REPLACE;

            public Builder maxEntryBytes(long maxEntryBytes) {
                this.maxEntryBytes = maxEntryBytes;
                return this;
            }

            public Builder maxTotalBytes(long maxTotalBytes) {
                this.maxTotalBytes = maxTotalBytes;
                return this;
            }

            public Builder duplicatePolicy(DuplicateEntryPolicy duplicatePolicy) {
                this.duplicatePolicy = duplicatePolicy;
                return this;
            }

            public ReadOptions build() {
                return new ReadOptions(maxEntryBytes, maxTotalBytes, duplicatePolicy);
            }
        }
    }

    /** 读出全部条目，保持原始顺序；目录条目跳过。使用默认上限与重名策略。 */
    public static Map<String, byte[]> read(byte[] data) throws IOException {
        return read(data, ReadOptions.defaults());
    }

    /**
     * 读出全部条目，保持原始顺序；目录条目跳过。
     *
     * @throws IOException 数据不是合法 zip、条目/总解压体积超过上限，或重名策略为
     *                     {@link DuplicateEntryPolicy#ERROR} 且出现重复条目
     */
    public static Map<String, byte[]> read(byte[] data, ReadOptions options) throws IOException {
        Objects.requireNonNull(data, "data 不能为 null");
        ReadOptions opts = options == null ? ReadOptions.defaults() : options;
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long totalBytes = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    zip.closeEntry();
                    continue;
                }
                boolean duplicate = entries.containsKey(name);
                boolean keep = true;
                if (duplicate) {
                    switch (opts.getDuplicatePolicy()) {
                        case ERROR:
                            throw new IOException("zip 包含重复条目: " + name);
                        case KEEP_FIRST:
                            keep = false;
                            break;
                        case REPLACE:
                        default:
                            keep = true;
                            break;
                    }
                }
                ByteArrayOutputStream out = keep ? new ByteArrayOutputStream() : null;
                long entryBytes = 0;
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    long nextEntry = entryBytes + read;
                    if (nextEntry > opts.getMaxEntryBytes()) {
                        throw new IOException("zip 条目 [" + name + "] 解压后超过单条目上限 "
                                + opts.getMaxEntryBytes() + " 字节");
                    }
                    long nextTotal = totalBytes + read;
                    if (nextTotal > opts.getMaxTotalBytes()) {
                        throw new IOException("zip 总解压体积超过上限 " + opts.getMaxTotalBytes()
                                + " 字节（读取到条目 [" + name + "] 时超限）");
                    }
                    entryBytes = nextEntry;
                    totalBytes = nextTotal;
                    if (out != null) {
                        out.write(buffer, 0, read);
                    }
                }
                if (out != null) {
                    entries.put(name, out.toByteArray());
                }
                zip.closeEntry();
            }
        }
        return entries;
    }

    public static byte[] write(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
