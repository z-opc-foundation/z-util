package com.zifang.util.flow.persistence;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FileWorkflowPersistencePlugin 测试：路径穿越防护、UTF-8 往返、原子保存与正常 CRUD。
 */
public class FileWorkflowPersistencePluginTest {

    @TempDir
    Path tempDir;

    private File storageDir;
    private FileWorkflowPersistencePlugin plugin;

    @BeforeEach
    public void setUp() throws Exception {
        storageDir = Files.createDirectories(tempDir.resolve("snapshots")).toFile();
        plugin = new FileWorkflowPersistencePlugin(storageDir.getAbsolutePath());
    }

    @AfterEach
    public void tearDown() {
        // @TempDir 自动清理
    }

    private WorkflowSnapshot snapshot(String processId) {
        WorkflowSnapshot s = new WorkflowSnapshot();
        s.setProcessId(processId);
        s.setStatus("PAUSED");
        s.setCurrentNodeId("审批节点-1");
        s.setCompletedNodes(Arrays.asList("开始", "校验"));
        s.setPendingNodes(Arrays.asList("审批节点-1"));
        s.setPendingUserTaskNodes(Arrays.asList("审批节点-1"));
        s.setErrorMessage(null);
        Map<String, Object> vars = new HashMap<>();
        vars.put("申请人", "张三");
        vars.put("emoji", "流程✅");
        s.setVariables(vars);
        return s;
    }

    @Test
    public void testSaveLoadUtf8RoundTrip() throws Exception {
        WorkflowSnapshot original = snapshot("process-1");
        plugin.save(original);

        // 文件按 UTF-8 落盘
        Path jsonFile = storageDir.toPath().resolve("process-1.json");
        assertTrue(Files.exists(jsonFile));
        String raw = new String(Files.readAllBytes(jsonFile), StandardCharsets.UTF_8);
        assertTrue(raw.contains("process-1"));

        WorkflowSnapshot loaded = plugin.load("process-1");
        assertNotNull(loaded);
        assertEquals("process-1", loaded.getProcessId());
        assertEquals("PAUSED", loaded.getStatus());
        assertEquals("审批节点-1", loaded.getCurrentNodeId());
        assertEquals(Arrays.asList("开始", "校验"), loaded.getCompletedNodes());
        assertEquals(Arrays.asList("审批节点-1"), loaded.getPendingNodes());
        assertNotNull(loaded.getVariables());
        assertEquals("张三", loaded.getVariables().get("申请人"));
        assertEquals("流程✅", loaded.getVariables().get("emoji"));
        assertTrue(loaded.getLastUpdatedTime() > 0);
    }

    @Test
    public void testPathTraversalRejectedOnSaveLoadDelete() {
        // 父目录下不应产生任何文件
        File escaped = new File(storageDir.getParentFile(), "evil.json");

        WorkflowSnapshot evilSnapshot = new WorkflowSnapshot();
        evilSnapshot.setProcessId("../evil");
        assertThrows(IllegalArgumentException.class, () -> plugin.save(evilSnapshot));
        assertThrows(IllegalArgumentException.class, () -> plugin.load("../evil"));
        assertThrows(IllegalArgumentException.class, () -> plugin.delete("../evil"));
        assertFalse(escaped.exists(), "路径穿越不得在存储目录外写入文件");

        // 其它常见非法输入
        assertThrows(IllegalArgumentException.class, () -> plugin.load("/etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> plugin.load(".."));
        assertThrows(IllegalArgumentException.class, () -> plugin.load("a/b"));
        assertThrows(IllegalArgumentException.class, () -> plugin.load("a\\b"));
        assertThrows(IllegalArgumentException.class, () -> plugin.load(null));
        assertThrows(IllegalArgumentException.class, () -> plugin.load(""));
    }

    @Test
    public void testNormalSaveLoadDeleteAndList() {
        assertNull(plugin.load("process-42"));

        plugin.save(snapshot("process-42"));
        assertTrue(plugin.listProcessIds().contains("process-42"));
        assertNotNull(plugin.load("process-42"));

        // 覆盖保存
        WorkflowSnapshot updated = snapshot("process-42");
        updated.setStatus("COMPLETED");
        plugin.save(updated);
        assertEquals("COMPLETED", plugin.load("process-42").getStatus());

        plugin.delete("process-42");
        assertNull(plugin.load("process-42"));
        assertFalse(plugin.listProcessIds().contains("process-42"));
        // 删除不存在的快照不报错
        plugin.delete("process-42");
    }

    @Test
    public void testSaveLeavesNoTemporaryFiles() throws Exception {
        plugin.save(snapshot("process-7"));
        File[] files = storageDir.listFiles();
        assertNotNull(files);
        List<String> names = Arrays.stream(files).map(File::getName).collect(java.util.stream.Collectors.toList());
        assertEquals(Arrays.asList("process-7.json"), names);
    }
}
