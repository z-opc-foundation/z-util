package com.zifang.util.flow.persistence;
import com.zifang.util.json.JsonUtil;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * File-based implementation of WorkflowPersistencePlugin.
 * Each process snapshot is saved as a JSON file in the configured directory.
 * Default directory is ~/.z-workflow/.
 */
public class FileWorkflowPersistencePlugin implements WorkflowPersistencePlugin {

    private static final String DEFAULT_DIR = System.getProperty("user.home") + File.separator + ".z-workflow";

    /**
     * processId 仅允许安全字符，禁止路径分隔符与 ".." 等穿越片段。
     */
    private static final Pattern SAFE_PROCESS_ID = Pattern.compile("[A-Za-z0-9._-]+");

    private final File storageDir;

    /**
     * Constructor using default directory (~/.z-workflow/).
     */
    public FileWorkflowPersistencePlugin() {
        this(DEFAULT_DIR);
    }

    /**
     * Constructor with custom directory path.
     *
     * @param directoryPath the directory path to store snapshot files
     */
    public FileWorkflowPersistencePlugin(String directoryPath) {
        this.storageDir = new File(directoryPath);
        ensureDirectoryExists();
    }

    private void ensureDirectoryExists() {
        if (!storageDir.exists()) {
            boolean created = storageDir.mkdirs();
            if (!created) {
                throw new RuntimeException("Failed to create persistence directory: " + storageDir.getAbsolutePath());
            }
        }
    }

    private static void validateProcessId(String processId) {
        if (processId == null || processId.isEmpty()) {
            throw new IllegalArgumentException("processId must not be null or empty");
        }
        if (!SAFE_PROCESS_ID.matcher(processId).matches()
                || ".".equals(processId)
                || "..".equals(processId)
                || processId.contains("..")) {
            throw new IllegalArgumentException("Invalid processId (path traversal rejected): " + processId);
        }
    }

    private File getSnapshotFile(String processId) {
        validateProcessId(processId);
        File candidate = new File(storageDir, processId + ".json");
        try {
            String base = storageDir.getCanonicalPath();
            if (!base.endsWith(File.separator)) {
                base = base + File.separator;
            }
            String target = candidate.getCanonicalPath();
            if (!target.startsWith(base)) {
                throw new IllegalArgumentException("Snapshot path escapes storage directory: " + processId);
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to resolve snapshot path for process: " + processId, e);
        }
        return candidate;
    }

    @Override
    public void save(WorkflowSnapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot must not be null");
        }
        String processId = snapshot.getProcessId();
        // 先校验 processId，非法时直接抛明确异常（不进入 IO 包装）
        File file = getSnapshotFile(processId);
        Path tempFile = null;
        try {
            snapshot.setLastUpdatedTime(System.currentTimeMillis());
            byte[] bytes = JsonUtil.toJson(snapshot).getBytes(StandardCharsets.UTF_8);
            // 先写同目录临时文件，再原子 move，避免半写文件被读到
            tempFile = Files.createTempFile(storageDir.toPath(), "wf-" + processId + "-", ".tmp");
            Files.write(tempFile, bytes);
            try {
                Files.move(tempFile, file.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
        } catch (IOException e) {
            throw new RuntimeException("Failed to save workflow snapshot for process: " + processId, e);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // 清理临时文件失败不影响主流程
                }
            }
        }
    }

    @Override
    public WorkflowSnapshot load(String processId) {
        File file = getSnapshotFile(processId);
        if (!file.exists()) {
            return null;
        }
        try {
            return JsonUtil.fromJson(
                    new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                    WorkflowSnapshot.class);
        } catch (IOException e) {
            throw new RuntimeException("Failed to load workflow snapshot for process: " + processId, e);
        }
    }

    @Override
    public void delete(String processId) {
        File file = getSnapshotFile(processId);
        if (file.exists()) {
            boolean deleted = file.delete();
            if (!deleted) {
                throw new RuntimeException("Failed to delete workflow snapshot for process: " + processId);
            }
        }
    }

    @Override
    public List<String> listProcessIds() {
        List<String> processIds = new ArrayList<>();
        File[] files = storageDir.listFiles((dir, name) -> name.endsWith(".json"));
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                String processId = name.substring(0, name.length() - ".json".length());
                processIds.add(processId);
            }
        }
        return processIds;
    }
}
