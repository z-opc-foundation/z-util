package com.zifang.util.kv;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 嵌入式 LSM-Tree 有序 KV 引擎。
 *
 * <p>写：WAL 追加（组提交可关 sync）→ MemTable → 满阈值 flush 为 L0 SST；
 * L0 达到触发数后与 L1 重叠文件归并压缩，逐级下推。
 * 读：MemTable → immutable MemTable → L0（新→旧）→ L1..Ln，按 readSeq 选可见版本。
 * 崩溃恢复：重放 seq &gt; MANIFEST.lastSeq 的 WAL 条目，损坏尾帧自动截断。
 *
 * <p>非线程安全边界：所有公开方法串行于一把公平锁内，快照读可在任意线程调用同一把锁。
 */
public final class KvStore implements AutoCloseable {

    private final Options options;
    private final Path dir;
    private final ReentrantLock lock = new ReentrantLock();
    private final KvMetrics metrics = new KvMetrics();
    private final Map<Integer, SSTableReader> readers = new HashMap<>();
    private final List<Snapshot> snapshots = new ArrayList<>();

    private MemTable mem;
    private MemTable imm;
    private Manifest.Version version;
    private Wal wal;
    private long lastSeq;
    private int nextFileNumber;
    private int manifestNumber;
    private RecoveryReport recoveryReport;
    private boolean closed;

    private KvStore(Options options, Path dir) {
        this.options = options;
        this.dir = dir;
        this.mem = new MemTable();
        this.version = Manifest.Version.empty();
        this.nextFileNumber = 1;
        metrics.setSlowThresholdNanos(options.slowOpThresholdNanos());
    }

    public static KvStore inMemory() {
        return inMemory(new Options());
    }

    public static KvStore inMemory(Options options) {
        return new KvStore(options, null);
    }

    public static KvStore open(Path dir) {
        return open(dir, new Options());
    }

    public static KvStore open(Path dir, Options options) {
        try {
            Files.createDirectories(dir);
            Files.createDirectories(dir.resolve("sst"));
            KvStore store = new KvStore(options, dir);
            store.openInternal();
            return store;
        } catch (IOException e) {
            throw new KvException("打开 KvStore 失败: " + dir, e);
        }
    }

    private void openInternal() throws IOException {
        version = Manifest.read(dir);
        lastSeq = version.lastSeq;
        nextFileNumber = Math.max(1, version.nextFileNumber);
        manifestNumber = scanMaxManifestNumber() + 1;

        // 载入版本引用的 SST readers
        for (List<FileMeta> level : version.levels) {
            for (FileMeta fm : level) {
                readerFor(fm.number);
            }
        }
        // 清理孤儿 SST 文件（不在版本里）
        cleanupOrphanSst();

        // 重放 WAL
        Path walPath = dir.resolve("wal.log");
        List<Wal.ReplayedOp> replayed = new ArrayList<>();
        Wal.ReplayResult replayResult = Wal.replay(walPath, version.lastSeq, replayed);
        for (Wal.ReplayedOp op : replayed) {
            if (op.type == WriteBatch.TYPE_PUT) {
                mem.put(op.key, op.seq, op.value);
            } else {
                mem.put(op.key, op.seq, null);
            }
            lastSeq = Math.max(lastSeq, op.seq);
        }
        if (!replayed.isEmpty()) {
            lastSeq = Math.max(lastSeq, replayResult.lastSeq);
        }
        recoveryReport = new RecoveryReport(replayResult.validFrames, replayResult.skippedFrames,
                replayResult.truncatedBytes, lastSeq);
        metrics.recordRecovery(replayResult.validFrames, replayResult.skippedFrames,
                replayResult.truncatedBytes, lastSeq);

        // 打开 WAL（追加）
        wal = new Wal(walPath, options.syncWrites());
        // 无 CURRENT 时首次落一份空 MANIFEST，保证目录结构稳定
        if (!Files.exists(dir.resolve("CURRENT"))) {
            writeManifest();
        }
    }

    private int scanMaxManifestNumber() throws IOException {
        int max = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "MANIFEST-*")) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                if (name.endsWith(".tmp")) {
                    continue;
                }
                try {
                    int n = Integer.parseInt(name.substring("MANIFEST-".length()));
                    max = Math.max(max, n);
                } catch (NumberFormatException ignored) {
                    // 非 MANIFEST-N 命名的文件跳过
                }
            }
        }
        return max;
    }

    private void cleanupOrphanSst() throws IOException {
        java.util.Set<Integer> live = new java.util.HashSet<>();
        for (List<FileMeta> level : version.levels) {
            for (FileMeta fm : level) {
                live.add(fm.number);
            }
        }
        List<Path> orphans = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir.resolve("sst"), "*.sst")) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                int n;
                try {
                    n = Integer.parseInt(name.substring(0, name.length() - 4));
                } catch (NumberFormatException e) {
                    continue;
                }
                if (!live.contains(n)) {
                    orphans.add(p);
                }
            }
        }
        if (live.isEmpty() && !orphans.isEmpty() && !Files.exists(dir.resolve("CURRENT"))) {
            // CURRENT 与 MANIFEST 全部缺失时无法判断这些 SST 的归属：
            // 此时按空库清理等于静默销毁全部数据，宁可拒绝打开。
            throw new KvException("CURRENT 与 MANIFEST 均缺失但 sst 目录存在 " + orphans.size()
                    + " 个数据文件，拒绝按空库清理");
        }
        for (Path p : orphans) {
            Files.deleteIfExists(p);
        }
    }

    private SSTableReader readerFor(int number) throws IOException {
        SSTableReader r = readers.get(number);
        if (r != null) {
            return r;
        }
        Path file = sstPath(number);
        r = SSTableReader.open(file);
        readers.put(number, r);
        return r;
    }

    private Path sstPath(int number) {
        return dir.resolve("sst").resolve(String.format("%06d.sst", number));
    }

    // ==================== 写 ====================

    public void put(byte[] key, byte[] value) {
        long start = System.nanoTime();
        lock.lock();
        try {
            ensureOpen();
            writeBatchInternal(new WriteBatch().put(key, value));
            metrics.recordOp("put", System.nanoTime() - start);
        } catch (RuntimeException e) {
            metrics.recordOp("error", System.nanoTime() - start);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    public void put(String key, String value) {
        put(key.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public String getString(String key) {
        byte[] v = get(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return v == null ? null : new String(v, java.nio.charset.StandardCharsets.UTF_8);
    }

    public void delete(byte[] key) {
        long start = System.nanoTime();
        lock.lock();
        try {
            ensureOpen();
            writeBatchInternal(new WriteBatch().delete(key));
            metrics.recordOp("delete", System.nanoTime() - start);
        } catch (RuntimeException e) {
            metrics.recordOp("error", System.nanoTime() - start);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    public void delete(String key) {
        delete(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** 原子写批：全部成功或全部不生效（失败发生在 WAL 之前校验/写入阶段）。 */
    public void write(WriteBatch batch) {
        long start = System.nanoTime();
        lock.lock();
        try {
            ensureOpen();
            writeBatchInternal(batch);
            metrics.recordOp("batch", System.nanoTime() - start);
        } catch (RuntimeException e) {
            metrics.recordOp("error", System.nanoTime() - start);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    private void writeBatchInternal(WriteBatch batch) {
        if (batch.isEmpty()) {
            return;
        }
        try {
            List<WriteBatch.Op> ops = batch.ops();
            long seqBase = lastSeq + 1;
            byte[] frame = Wal.encodeFrame(seqBase, ops);
            if (wal != null) {
                wal.append(frame);
                metrics.addWalBytes(frame.length);
            }
            for (int i = 0; i < ops.size(); i++) {
                WriteBatch.Op op = ops.get(i);
                mem.put(op.key, seqBase + i, op.type == WriteBatch.TYPE_PUT ? op.value : null);
            }
            lastSeq = seqBase + ops.size() - 1;
            if (dir != null && mem.approximateSize() >= options.memtableSize()) {
                flushInternal();
            }
        } catch (IOException e) {
            throw new KvException("写入失败", e);
        }
    }

    // ==================== 读 ====================

    public byte[] get(byte[] key) {
        long start = System.nanoTime();
        lock.lock();
        try {
            ensureOpen();
            byte[] result = getAt(key, lastSeq);
            metrics.recordOp("get", System.nanoTime() - start);
            return result;
        } catch (RuntimeException e) {
            metrics.recordOp("error", System.nanoTime() - start);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    byte[] getAtLocked(byte[] key, long readSeq) {
        lock.lock();
        try {
            return getAt(key, readSeq);
        } finally {
            lock.unlock();
        }
    }

    List<Entry> scanAtLocked(byte[] lower, byte[] upper, boolean reverse, int limit, long readSeq) {
        lock.lock();
        try {
            return scanAt(lower, upper, reverse, limit, readSeq);
        } finally {
            lock.unlock();
        }
    }

    List<Entry> scanPrefixAtLocked(byte[] prefix, boolean reverse, int limit, long readSeq) {
        lock.lock();
        try {
            return scanPrefixAt(prefix, reverse, limit, readSeq);
        } finally {
            lock.unlock();
        }
    }

    /** 删除 [lower, upper) 区间内的全部键（逐键写墓碑，单批原子）。返回删除的键数。 */
    public int deleteRange(byte[] lower, byte[] upper) {
        lock.lock();
        try {
            ensureOpen();
            List<Entry> existing = scanAt(lower, upper, false, Integer.MAX_VALUE, lastSeq);
            if (existing.isEmpty()) {
                return 0;
            }
            WriteBatch batch = new WriteBatch();
            for (Entry e : existing) {
                batch.delete(e.key());
            }
            writeBatchInternal(batch);
            return existing.size();
        } finally {
            lock.unlock();
        }
    }

    public void deleteRange(String lowerPrefix) {
        byte[] lower = lowerPrefix.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        deleteRange(lower, prefixSuccessor(lower));
    }

    byte[] getAt(byte[] key, long readSeq) {
        MemTable.Lookup ml = mem.lookup(key, readSeq);
        if (ml.found) {
            return ml.value;
        }
        if (imm != null) {
            MemTable.Lookup il = imm.lookup(key, readSeq);
            if (il.found) {
                return il.value;
            }
        }
        try {
            for (int l = 0; l < version.levels.size(); l++) {
                List<FileMeta> files = version.levels.get(l);
                // L0 可能重叠：按文件号从新到旧读；L1+ 不重叠，二分找候选即可
                if (l == 0) {
                    for (int i = files.size() - 1; i >= 0; i--) {
                        FileMeta fm = files.get(i);
                        if (Bytes.compare(key, fm.smallest.key) < 0 || Bytes.compare(key, fm.largest.key) > 0) {
                            continue;
                        }
                        SSTableReader r = readerFor(fm.number);
                        SSTableReader.Lookup res = r.get(key, readSeq);
                        if (res.found) {
                            return res.value;
                        }
                    }
                } else {
                    FileMeta candidate = findFile(files, key);
                    if (candidate != null) {
                        SSTableReader r = readerFor(candidate.number);
                        SSTableReader.Lookup res = r.get(key, readSeq);
                        if (res.found) {
                            return res.value;
                        }
                    }
                }
            }
        } catch (IOException e) {
            throw new KvException("读取 SST 失败", e);
        }
        return null;
    }

    private FileMeta findFile(List<FileMeta> files, byte[] key) {
        int lo = 0;
        int hi = files.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            FileMeta fm = files.get(mid);
            if (Bytes.compare(fm.largest.key, key) < 0) {
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (lo >= files.size()) {
            return null;
        }
        FileMeta fm = files.get(lo);
        if (Bytes.compare(fm.smallest.key, key) <= 0) {
            return fm;
        }
        return null;
    }

    public List<Entry> scan(byte[] lower, byte[] upper, boolean reverse, int limit) {
        long start = System.nanoTime();
        lock.lock();
        try {
            ensureOpen();
            List<Entry> result = scanAt(lower, upper, reverse, limit, lastSeq);
            metrics.recordOp("scan", System.nanoTime() - start);
            return result;
        } catch (RuntimeException e) {
            metrics.recordOp("error", System.nanoTime() - start);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    public List<Entry> scanPrefix(byte[] prefix, boolean reverse, int limit) {
        long start = System.nanoTime();
        lock.lock();
        try {
            ensureOpen();
            List<Entry> result = scanPrefixAt(prefix, reverse, limit, lastSeq);
            metrics.recordOp("scan", System.nanoTime() - start);
            return result;
        } catch (RuntimeException e) {
            metrics.recordOp("error", System.nanoTime() - start);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    List<Entry> scanPrefixAt(byte[] prefix, boolean reverse, int limit, long readSeq) {
        byte[] upper = prefixSuccessor(prefix);
        return scanAt(prefix, upper, reverse, limit, readSeq);
    }

    static byte[] prefixSuccessor(byte[] prefix) {
        for (int i = prefix.length - 1; i >= 0; i--) {
            int b = prefix[i] & 0xFF;
            if (b != 0xFF) {
                byte[] out = new byte[i + 1];
                System.arraycopy(prefix, 0, out, 0, i);
                out[i] = (byte) (b + 1);
                return out;
            }
        }
        return null;
    }

    List<Entry> scanAt(byte[] lower, byte[] upper, boolean reverse, int limit, long readSeq) {
        if (limit <= 0) {
            return new ArrayList<>();
        }
        List<InternalIterator> sources = collectSources(reverse);
        if (!reverse) {
            InternalIterator merged = new MergingIterator(sources, readSeq);
            List<Entry> out = new ArrayList<>();
            while (merged.next()) {
                byte[] k = merged.key().key;
                if (lower != null && Bytes.compare(k, lower) < 0) {
                    continue;
                }
                if (upper != null && Bytes.compare(k, upper) >= 0) {
                    break;
                }
                out.add(new Entry(k, merged.value()));
                if (out.size() >= limit) {
                    break;
                }
            }
            return out;
        }
        ReverseMergingIterator merged = new ReverseMergingIterator(sources, readSeq);
        List<Entry> out = new ArrayList<>();
        while (merged.next()) {
            byte[] k = merged.key().key;
            if (upper != null && Bytes.compare(k, upper) >= 0) {
                continue;
            }
            if (lower != null && Bytes.compare(k, lower) < 0) {
                break;
            }
            out.add(new Entry(k, merged.value()));
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }

    /** 按读优先级收集来源：mem → imm → 各层（L0 新文件在前；L1+ 按层级升序）。 */
    private List<InternalIterator> collectSources(boolean reverse) {
        List<InternalIterator> sources = new ArrayList<>();
        try {
            if (!reverse) {
                sources.add(mem.iterator());
                if (imm != null) {
                    sources.add(imm.iterator());
                }
                for (int l = 0; l < version.levels.size(); l++) {
                    List<FileMeta> files = version.levels.get(l);
                    for (int i = l == 0 ? files.size() - 1 : 0; (l == 0 ? i >= 0 : i < files.size());
                         i += l == 0 ? -1 : 1) {
                        sources.add(readerFor(files.get(i).number).iterator());
                    }
                }
            } else {
                sources.add(mem.reverseIterator());
                if (imm != null) {
                    sources.add(imm.reverseIterator());
                }
                for (int l = 0; l < version.levels.size(); l++) {
                    List<FileMeta> files = version.levels.get(l);
                    for (int i = l == 0 ? files.size() - 1 : 0; (l == 0 ? i >= 0 : i < files.size());
                         i += l == 0 ? -1 : 1) {
                        sources.add(readerFor(files.get(i).number).reverseIterator());
                    }
                }
            }
        } catch (IOException e) {
            throw new KvException("打开 SST 失败", e);
        }
        return sources;
    }

    // ==================== 快照 ====================

    public Snapshot snapshot() {
        lock.lock();
        try {
            ensureOpen();
            Snapshot s = new Snapshot(this, lastSeq);
            snapshots.add(s);
            return s;
        } finally {
            lock.unlock();
        }
    }

    void releaseSnapshot(Snapshot s) {
        lock.lock();
        try {
            snapshots.remove(s);
        } finally {
            lock.unlock();
        }
    }

    private long smallestSnapshotSeq() {
        long min = Long.MAX_VALUE;
        for (Snapshot s : snapshots) {
            min = Math.min(min, s.seq());
        }
        return min;
    }

    // ==================== flush / compact ====================

    /** 将当前 MemTable 落为 L0 SST；无数据时为 no-op。 */
    public void flush() {
        long start = System.nanoTime();
        lock.lock();
        try {
            ensureOpen();
            flushInternal();
            metrics.recordOp("flush", System.nanoTime() - start);
        } catch (RuntimeException e) {
            metrics.recordOp("error", System.nanoTime() - start);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    private void flushInternal() {
        if (dir == null || mem.isEmpty()) {
            return;
        }
        try {
            List<SSTableWriter.BlockEntry> entries = new ArrayList<>();
            InternalIterator it = mem.iterator();
            while (it.next()) {
                entries.add(new SSTableWriter.BlockEntry(it.key(), it.value()));
            }
            if (entries.isEmpty()) {
                return;
            }
            int fileNumber = nextFileNumber++;
            SSTableWriter.Encoded encoded = SSTableWriter.write(sstPath(fileNumber), entries,
                    options.blockSize(), options.bloomBitsPerKey());
            InternalKey smallest = entries.get(0).key;
            InternalKey last = entries.get(entries.size() - 1).key;
            FileMeta fm = new FileMeta(0, fileNumber, encoded.bytes.length, smallest, last,
                    encoded.minSeq, encoded.maxSeq);
            List<List<FileMeta>> newLevels = copyLevels();
            newLevels.get(0).add(fm);
            // L0 按文件号升序保存（新文件号更大）
            newLevels.get(0).sort(Comparator.comparingInt(f -> f.number));
            version = version.withLevels(newLevels, lastSeq, nextFileNumber);
            writeManifest();
            readerFor(fileNumber);
            mem = new MemTable();
            if (wal != null) {
                wal.reset();
            }
            maybeCompact();
        } catch (IOException e) {
            throw new KvException("flush 失败", e);
        }
    }

    /** 手动/自动触发压缩，直到所有层满足触发条件。 */
    public void compact() {
        long start = System.nanoTime();
        lock.lock();
        try {
            ensureOpen();
            while (hasCompactionWork()) {
                compactOneStep();
            }
            metrics.recordOp("compaction", System.nanoTime() - start);
        } catch (RuntimeException e) {
            metrics.recordOp("error", System.nanoTime() - start);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    private void maybeCompact() {
        try {
            while (hasCompactionWork()) {
                compactOneStep();
                metrics.recordOp("compaction", 0);
            }
        } catch (RuntimeException e) {
            metrics.recordOp("error", 0);
            throw e;
        }
    }

    private boolean hasCompactionWork() {
        if (version.levels.get(0).size() >= options.l0CompactionTrigger()) {
            return true;
        }
        long l1Bytes = levelBytes(1);
        if (l1Bytes > 8 * options.targetFileSize()) {
            return true;
        }
        long l2Bytes = levelBytes(2);
        return l2Bytes > 64 * options.targetFileSize();
    }

    private long levelBytes(int level) {
        long total = 0;
        for (FileMeta fm : version.levels.get(level)) {
            total += fm.fileSize;
        }
        return total;
    }

    private void compactOneStep() {
        int level;
        if (version.levels.get(0).size() >= options.l0CompactionTrigger()) {
            level = 0;
        } else if (levelBytes(1) > 8 * options.targetFileSize()) {
            level = 1;
        } else {
            level = 2;
        }
        compactLevel(level);
    }

    private void compactLevel(int level) {
        List<FileMeta> inputs = new ArrayList<>(version.levels.get(level));
        if (inputs.isEmpty()) {
            return;
        }
        // 找出 level+1 中与 inputs 重叠的文件
        List<FileMeta> nextLevel = version.levels.get(level + 1);
        List<FileMeta> overlapping = new ArrayList<>();
        for (FileMeta fm : nextLevel) {
            for (FileMeta in : inputs) {
                if (fm.overlaps(in.smallest.key, in.largest.key)) {
                    overlapping.add(fm);
                    break;
                }
            }
        }
        List<FileMeta> allInputs = new ArrayList<>(inputs);
        allInputs.addAll(overlapping);

        // 多路归并，按用户键分组，应用版本保留规则
        List<SSTableWriter.BlockEntry> merged = mergeAndFilter(allInputs, level + 1);
        List<Integer> oldNumbers = new ArrayList<>();
        for (FileMeta fm : allInputs) {
            oldNumbers.add(fm.number);
        }

        // 切分输出文件
        List<FileMeta> outputs = new ArrayList<>();
        List<SSTableWriter.BlockEntry> chunk = new ArrayList<>();
        long chunkBytes = 0;
        for (int i = 0; i < merged.size(); i++) {
            SSTableWriter.BlockEntry e = merged.get(i);
            chunk.add(e);
            chunkBytes += e.key.key.length + (e.value == null ? 0 : e.value.length) + 16;
            boolean last = i == merged.size() - 1;
            if (!last && chunkBytes >= options.targetFileSize()) {
                // 不在此处切断同一用户键的多个版本：仅当下一个键与当前键不同才切
                if (Bytes.compare(merged.get(i + 1).key.key, e.key.key) != 0) {
                    outputs.add(writeOutputChunk(chunk, level + 1));
                    chunk = new ArrayList<>();
                    chunkBytes = 0;
                }
            }
        }
        if (!chunk.isEmpty()) {
            outputs.add(writeOutputChunk(chunk, level + 1));
        }
        try {
            List<List<FileMeta>> newLevels = copyLevels();
            for (int n : oldNumbers) {
                newLevels.get(level).removeIf(f -> f.number == n);
                if (level + 1 < newLevels.size()) {
                    newLevels.get(level + 1).removeIf(f -> f.number == n);
                }
            }
            if (level + 1 < newLevels.size()) {
                newLevels.get(level + 1).addAll(outputs);
                newLevels.get(level + 1).sort((a, b) -> Bytes.compare(a.smallest.key, b.smallest.key));
            }
            version = version.withLevels(newLevels, version.lastSeq, nextFileNumber);
            writeManifest();
            for (FileMeta fm : outputs) {
                readerFor(fm.number);
            }
            // 关闭并删除旧文件
            for (int n : oldNumbers) {
                SSTableReader r = readers.remove(n);
                if (r != null) {
                    r.close();
                }
                if (dir != null) {
                    Files.deleteIfExists(sstPath(n));
                }
            }
        } catch (IOException e) {
            throw new KvException("压缩失败", e);
        }
    }

    private FileMeta writeOutputChunk(List<SSTableWriter.BlockEntry> chunk, int level) {
        try {
            int number = nextFileNumber++;
            SSTableWriter.Encoded encoded = SSTableWriter.write(sstPath(number), chunk,
                    options.blockSize(), options.bloomBitsPerKey());
            InternalKey smallest = chunk.get(0).key;
            InternalKey largest = chunk.get(chunk.size() - 1).key;
            return new FileMeta(level, number, encoded.bytes.length, smallest, largest,
                    encoded.minSeq, encoded.maxSeq);
        } catch (IOException e) {
            throw new KvException("写压缩输出失败", e);
        }
    }

    private List<SSTableWriter.BlockEntry> mergeAndFilter(List<FileMeta> inputs, int outputLevel) {
        long minSnap = smallestSnapshotSeq();
        boolean hasSnapshots = minSnap != Long.MAX_VALUE;

        List<InternalIterator> its = new ArrayList<>();
        try {
            for (FileMeta fm : inputs) {
                its.add(readerFor(fm.number).iterator());
            }
        } catch (IOException e) {
            throw new KvException("读压缩输入失败", e);
        }
        // k 路归并全部版本（保留墓碑）
        List<SSTableWriter.BlockEntry> out = new ArrayList<>();
        PriorityQueue<MergeCursor> heap = new PriorityQueue<>((a, b) ->
                InternalKey.compare(a.it.key().key, a.it.key().seq, b.it.key().key, b.it.key().seq));
        for (InternalIterator it : its) {
            MergeCursor mc = new MergeCursor(it);
            mc.advance();
            if (mc.has) {
                heap.add(mc);
            }
        }
        List<SSTableWriter.BlockEntry> group = new ArrayList<>();
        byte[] currentKey = null;
        while (!heap.isEmpty()) {
            MergeCursor sc = heap.poll();
            InternalKey k = sc.it.key();
            byte[] v = sc.it.value();
            if (currentKey != null && Bytes.compare(currentKey, k.key) != 0) {
                emitKeyGroup(currentKey, group, out, hasSnapshots, minSnap, outputLevel);
                group.clear();
            }
            currentKey = k.key;
            group.add(new SSTableWriter.BlockEntry(k, v));
            sc.advance();
            if (sc.has) {
                heap.add(sc);
            }
        }
        if (currentKey != null) {
            emitKeyGroup(currentKey, group, out, hasSnapshots, minSnap, outputLevel);
        }
        return out;
    }

    private static final class MergeCursor {
        final InternalIterator it;
        boolean has;

        MergeCursor(InternalIterator it) {
            this.it = it;
        }

        void advance() {
            has = it.next();
        }
    }

    private void emitKeyGroup(byte[] key, List<SSTableWriter.BlockEntry> group,
                              List<SSTableWriter.BlockEntry> out, boolean hasSnapshots,
                              long minSnap, int outputLevel) {
        // group 已是 seq 降序（堆比较口径），只保留符合版本规则的项
        boolean boundaryKept = false;
        List<SSTableWriter.BlockEntry> kept = new ArrayList<>();
        for (int i = 0; i < group.size(); i++) {
            SSTableWriter.BlockEntry e = group.get(i);
            boolean keep;
            if (i == 0) {
                keep = true;
                if (e.key.seq <= minSnap) {
                    boundaryKept = true;
                }
            } else if (hasSnapshots) {
                if (e.key.seq > minSnap) {
                    keep = true;
                } else if (!boundaryKept) {
                    keep = true;
                    boundaryKept = true;
                } else {
                    keep = false;
                }
            } else {
                keep = false;
            }
            if (keep) {
                kept.add(e);
            }
        }
        if (kept.isEmpty()) {
            return;
        }
        SSTableWriter.BlockEntry newest = kept.get(0);
        boolean newestIsTombstone = newest.value == null;
        if (newestIsTombstone) {
            // 无活跃快照 且 更深层不可能再有该键 => 整组（含墓碑）丢弃
            if (!hasSnapshots && !deeperLevelMayContain(key, outputLevel)) {
                return;
            }
        }
        out.addAll(kept);
    }

    private boolean deeperLevelMayContain(byte[] key, int outputLevel) {
        for (int l = outputLevel + 1; l < version.levels.size(); l++) {
            for (FileMeta fm : version.levels.get(l)) {
                if (Bytes.compare(key, fm.smallest.key) >= 0 && Bytes.compare(key, fm.largest.key) <= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<List<FileMeta>> copyLevels() {
        List<List<FileMeta>> copy = new ArrayList<>();
        for (List<FileMeta> level : version.levels) {
            copy.add(new ArrayList<>(level));
        }
        return copy;
    }

    private void writeManifest() throws IOException {
        if (dir == null) {
            return;
        }
        Manifest.write(dir, version, manifestNumber++);
    }

    // ==================== 校验 / 备份 / 关闭 ====================

    /** 校验版本引用的全部 SST 文件（CRC + 条目数），返回错误列表。 */
    public VerifyReport verify() {
        lock.lock();
        try {
            ensureOpen();
            List<String> errors = new ArrayList<>();
            int files = 0;
            long entries = 0;
            try {
                // 校验 MANIFEST 自身
                Manifest.Version onDisk = Manifest.read(dir);
                if (onDisk.totalFiles() != version.totalFiles()) {
                    errors.add("MANIFEST 文件数与内存版本不一致");
                }
                for (int l = 0; l < version.levels.size(); l++) {
                    for (FileMeta fm : version.levels.get(l)) {
                        files++;
                        Path file = sstPath(fm.number);
                        if (!Files.exists(file)) {
                            errors.add("SST 缺失: " + file.getFileName());
                            continue;
                        }
                        try (SSTableReader r = SSTableReader.open(file)) {
                            if (r.numEntries() != countAll(r)) {
                                errors.add("SST 条目数不符: " + file.getFileName());
                            }
                            entries += r.numEntries();
                        } catch (RuntimeException | IOException e) {
                            errors.add("SST 校验失败 " + file.getFileName() + ": " + e.getMessage());
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                errors.add("校验异常: " + e.getMessage());
            }
            return new VerifyReport(errors.isEmpty(), files, entries, errors);
        } finally {
            lock.unlock();
        }
    }

    private long countAll(SSTableReader r) throws IOException {
        InternalIterator it = r.iterator();
        long n = 0;
        while (it.next()) {
            n++;
        }
        return n;
    }

    /** 刷盘后生成一致副本（MANIFEST + SST；不含 WAL）。先 flush 再拷贝。 */
    public void backup(Path backupDir) {
        lock.lock();
        try {
            ensureOpen();
            if (dir == null) {
                throw new KvException("内存库不支持备份");
            }
            flushInternal();
            Path sstDir = backupDir.resolve("sst");
            if (Files.exists(sstDir)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(sstDir, "*.sst")) {
                    for (Path p : ds) {
                        Files.deleteIfExists(p);
                    }
                }
            }
            Files.createDirectories(sstDir);
            for (List<FileMeta> level : version.levels) {
                for (FileMeta fm : level) {
                    Files.copy(sstPath(fm.number), sstDir.resolve(sstPath(fm.number).getFileName()),
                            StandardCopyOption.REPLACE_EXISTING);
                }
            }
            int n = manifestNumber;
            Manifest.write(backupDir, version, n);
        } catch (IOException e) {
            throw new KvException("备份失败", e);
        } finally {
            lock.unlock();
        }
    }

    public KvMetrics metrics() {
        return metrics;
    }

    public RecoveryReport recoveryReport() {
        return recoveryReport;
    }

    public Options options() {
        return options;
    }

    public Path dir() {
        return dir;
    }

    /** 每层文件数快照，供观测与测试。 */
    public List<Integer> levelFileCounts() {
        lock.lock();
        try {
            List<Integer> out = new ArrayList<>();
            for (List<FileMeta> level : version.levels) {
                out.add(level.size());
            }
            return out;
        } finally {
            lock.unlock();
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new KvException("KvStore 已关闭");
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            if (dir != null && !mem.isEmpty()) {
                try {
                    flushInternal();
                } catch (RuntimeException ignored) {
                    // 关闭阶段刷盘失败不阻断后续资源释放
                }
            }
            for (SSTableReader r : readers.values()) {
                try {
                    r.close();
                } catch (IOException ignored) {
                    // 关闭失败不阻断其余资源释放
                }
            }
            readers.clear();
            if (wal != null) {
                try {
                    wal.close();
                } catch (IOException ignored) {
                    // 关闭失败不阻断其余资源释放
                }
            }
            snapshots.clear();
        } finally {
            lock.unlock();
        }
    }
}
