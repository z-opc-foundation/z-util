package com.zifang.util.flow.conponents;

import com.zifang.util.flow.config.CacheEngine;
import com.zifang.util.flow.config.Configurations;
import com.zifang.util.flow.config.Connector;
import com.zifang.util.flow.config.Engine;
import com.zifang.util.flow.config.NodeLifeCycle;
import com.zifang.util.flow.config.WorkflowConfiguration;
import com.zifang.util.flow.config.WorkflowNode;
import com.zifang.util.flow.engine.interfaces.EngineFactory;
import com.zifang.util.flow.executor.java.JavaEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * WorkFlowApplicationContext 校验、缓存与描述信息测试。
 */
public class WorkFlowApplicationContextTest {

    @BeforeEach
    public void registerTestEngine() {
        EngineFactory.register("java", JavaEngine.class);
    }

    private WorkflowConfiguration validConfig() {
        Configurations configurations = new Configurations();
        configurations.setEngine(new Engine("java", "local", null));
        configurations.setCacheEngine(new CacheEngine("memory", "local"));

        WorkflowNode start = node("Start", "startEvent", new ArrayList<>(), new ArrayList<>(Arrays.asList("Task")));
        WorkflowNode task = node("Task", "serviceTask",
                new ArrayList<>(Arrays.asList("Start")), new ArrayList<>(Arrays.asList("End")));
        WorkflowNode end = node("End", "endEvent", new ArrayList<>(Arrays.asList("Task")), new ArrayList<>());

        List<WorkflowNode> nodes = new ArrayList<>(Arrays.asList(start, task, end));
        return new WorkflowConfiguration(configurations, nodes);
    }

    private WorkflowNode node(String id, String type, List<String> pre, List<String> post) {
        WorkflowNode node = new WorkflowNode();
        node.setNodeId(id);
        node.setType(type);
        node.setConnector(new Connector(pre, post));
        return node;
    }

    @Test
    public void testValidConfigurationInitializesContext() {
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        context.initialByWorkflowConfigurationInstance(validConfig());

        assertEquals(3, context.getExecutableWorkNodes().size());
        assertNotNull(context.getExecutableWorkNodeIdMap().get("Start"));
        assertNotNull(context.getCacheEngine());
        assertEquals("memory", context.getCacheEngine().getEngineType());
        assertEquals("RUNNING", context.getStatus());

        Map<?, ?> description = (Map<?, ?>) context.getDescriptionMsg();
        assertNotNull(description);
        assertEquals(3, description.get("nodeCount"));
        assertEquals("java", description.get("engineType"));
        assertEquals("RUNNING", description.get("status"));
    }

    @Test
    public void testCacheOperationsUseLocalStore() {
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        context.initialByWorkflowConfigurationInstance(validConfig());

        context.cachePut("k1", "v1");
        assertEquals("v1", context.cacheGet("k1"));
        assertEquals(1, context.cacheSize());
        assertEquals("v1", context.cacheRemove("k1"));
        assertEquals(0, context.cacheSize());
    }

    @Test
    public void testDefaultCacheEngineWhenConfigurationMissingCache() {
        WorkflowConfiguration config = validConfig();
        config.getConfigurations().setCacheEngine(null);
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        context.initialByWorkflowConfigurationInstance(config);

        assertNotNull(context.getCacheEngine());
        assertEquals("memory", context.getCacheEngine().getEngineType());
        assertEquals("local", context.getCacheEngine().getCacheEngineService());
    }

    @Test
    public void testValidateRejectsNullConfiguration() {
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> context.initialByWorkflowConfigurationInstance(null));
        assertTrue(ex.getMessage().contains("工作流配置"));
    }

    @Test
    public void testValidateRejectsMissingEngine() {
        WorkflowConfiguration config = validConfig();
        config.getConfigurations().setEngine(null);
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        assertThrows(IllegalArgumentException.class,
                () -> context.initialByWorkflowConfigurationInstance(config));
    }

    @Test
    public void testValidateRejectsDuplicateNodeIds() {
        WorkflowConfiguration config = validConfig();
        config.getWorkflowNodeList().add(node("Task", "serviceTask", new ArrayList<>(), new ArrayList<>()));
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> context.initialByWorkflowConfigurationInstance(config));
        assertTrue(ex.getMessage().contains("重名"));
    }

    @Test
    public void testValidateRejectsUnknownConnection() {
        WorkflowConfiguration config = validConfig();
        config.getWorkflowNodeList().get(0).getConnector().getPost().add("Ghost");
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> context.initialByWorkflowConfigurationInstance(config));
        assertTrue(ex.getMessage().contains("Ghost"));
    }

    @Test
    public void testValidateRejectsSelfLoop() {
        WorkflowConfiguration config = validConfig();
        config.getWorkflowNodeList().get(0).getConnector().getPost().add("Start");
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        assertThrows(IllegalArgumentException.class,
                () -> context.initialByWorkflowConfigurationInstance(config));
    }

    @Test
    public void testResetNodeAndDownstream() {
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        context.initialByWorkflowConfigurationInstance(validConfig());
        context.getExecutableWorkNodeIdMap().get("Task").setStatus(NodeLifeCycle.EXECUTED);
        context.getExecutableWorkNodeIdMap().get("End").setStatus(NodeLifeCycle.EXECUTED);

        assertTrue(context.resetNodeAndDownstream("Task"));
        assertEquals(NodeLifeCycle.PREPARED, context.getExecutableWorkNodeIdMap().get("Task").getStatus());
        assertEquals(NodeLifeCycle.PREPARED, context.getExecutableWorkNodeIdMap().get("End").getStatus());
        assertFalse(context.resetNodeAndDownstream("Missing"));
    }

    @Test
    public void testStartAndStartReferToAndPauseResume() {
        WorkFlowApplicationContext context = new WorkFlowApplicationContext();
        context.initialByWorkflowConfigurationInstance(validConfig());

        assertEquals("PAUSED", context.startReferTo("Task").getStatus());
        assertEquals("Task", context.getExecutableWorkNodeIdMap().get("Task").getNodeId());
        assertEquals("PAUSED", context.getStatus());

        assertTrue(context.forcePause());
        assertEquals("PAUSED", context.getStatus());
        assertTrue(context.resume());
        assertEquals("RUNNING", context.getStatus());

        context.resetAllNodes();
        assertEquals("COMPLETED", context.start().getStatus());
        assertEquals("COMPLETED", context.getStatus());
        assertThrows(IllegalArgumentException.class, () -> context.startReferTo("Missing"));
    }
}
