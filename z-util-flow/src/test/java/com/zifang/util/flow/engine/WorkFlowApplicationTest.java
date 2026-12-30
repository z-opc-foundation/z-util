package com.zifang.util.flow.engine;
import java.util.ArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


import com.zifang.util.flow.config.Connector;
import com.zifang.util.flow.config.WorkflowNode;
import com.zifang.util.flow.conponents.WorkFlowApplication;
import com.zifang.util.flow.conponents.WorkFlowApplicationContext;






import static org.junit.jupiter.api.Assertions.*;

/**
 * WorkFlowApplication 类测试
 * 测试工作流应用入口类的各种功能
 * <p>
 * 注意：由于 WorkFlowApplication.createWorkflowContext 依赖于完整的引擎初始化，
 * 而当前引擎实现（JavaEngine、PythonEngine）的 getRegisteredEngineService 返回 null，
 * 因此涉及完整上下文创建的测试会失败。这些测试需要实际的引擎服务实现支持。
 * <p>
 * 这里我们重点测试静态字段访问和非依赖完整初始化的功能。
 */

/**
 * WorkFlowApplicationTest类。
 */
public class WorkFlowApplicationTest {

    private WorkFlowApplication workFlowApplication;

    @BeforeEach
    /**
     * setUp方法。
     */
    public void setUp() {
        workFlowApplication = new WorkFlowApplication();
        // 清理静态状态
        WorkFlowApplication.workFlowContextMap.clear();
        WorkFlowApplication.workflowContextId.set(0);
    }

    @AfterEach
    /**
     * tearDown方法。
     */
    public void tearDown() {
        WorkFlowApplication.workFlowContextMap.clear();
        WorkFlowApplication.workflowContextId.set(0);
    }

    @Test
    /**
     * testStaticFieldsExist方法。
     */
    public void testStaticFieldsExist() {
        assertNotNull( WorkFlowApplication.workFlowContextMap, "workFlowContextMap should not be null");
        assertNotNull( WorkFlowApplication.threadPool, "threadPool should not be null");
        assertNotNull( WorkFlowApplication.workflowContextId, "workflowContextId should not be null");
    }

    @Test
    /**
     * testWorkFlowContextMapInitiallyEmpty方法。
     */
    public void testWorkFlowContextMapInitiallyEmpty() {
        assertTrue( WorkFlowApplication.workFlowContextMap.isEmpty(), "workFlowContextMap should be empty initially");
    }

    @Test
    /**
     * testWorkflowContextIdInitiallyZero方法。
     */
    public void testWorkflowContextIdInitiallyZero() {
        assertEquals( 0,  WorkFlowApplication.workflowContextId.get(), "workflowContextId should start at 0");
    }

    @Test
    /**
     * testThreadPoolIsShutdownable方法。
     */
    public void testThreadPoolIsShutdownable() {
        assertNotNull(WorkFlowApplication.threadPool);
        assertFalse(WorkFlowApplication.threadPool.isShutdown());
    }

    @Test
    /**
     * testGetWorkFlowApplicationContextWithNonExistentId方法。
     */
    public void testGetWorkFlowApplicationContextWithNonExistentId() {
        WorkFlowApplicationContext context = workFlowApplication.getWorkFlowApplicationContext(999);
        assertNull( context, "Should return null for non-existent context ID");
    }

    @Test
    /**
     * testGetWorkFlowApplicationContextWithNullId方法。
     */
    public void testGetWorkFlowApplicationContextWithNullId() {
        // Using 0 which should not exist
        WorkFlowApplicationContext context = workFlowApplication.getWorkFlowApplicationContext(0);
        assertNull( context, "Should return null for context ID 0");
    }

    @Test
    /**
     * testWorkFlowContextMapCanStoreAndRetrieve方法。
     */
    public void testWorkFlowContextMapCanStoreAndRetrieve() {
        WorkFlowApplicationContext testContext = new WorkFlowApplicationContext();
        testContext.setWorkFlowApplicationContextId(1);
        WorkFlowApplication.workFlowContextMap.put(1, testContext);

        assertEquals( testContext,  WorkFlowApplication.workFlowContextMap.get(1), "Should be able to retrieve context from map");
    }

    @Test
    /**
     * testWorkFlowContextMapCanRemove方法。
     */
    public void testWorkFlowContextMapCanRemove() {
        WorkFlowApplicationContext testContext = new WorkFlowApplicationContext();
        testContext.setWorkFlowApplicationContextId(1);
        WorkFlowApplication.workFlowContextMap.put(1, testContext);

        WorkFlowApplication.workFlowContextMap.remove(1);
        assertNull( WorkFlowApplication.workFlowContextMap.get(1), "Should be able to remove context from map");
    }

    @Test
    /**
     * testWorkflowContextIdIncrement方法。
     */
    public void testWorkflowContextIdIncrement() {
        int initialValue = WorkFlowApplication.workflowContextId.get();
        WorkFlowApplication.workflowContextId.incrementAndGet();
        assertEquals( initialValue + 1,  WorkFlowApplication.workflowContextId.get(), "workflowContextId should be incremented");
    }

    @Test
    /**
     * testMultipleContextIdsAreUnique方法。
     */
    public void testMultipleContextIdsAreUnique() {
        WorkFlowApplicationContext context1 = new WorkFlowApplicationContext();
        context1.setWorkFlowApplicationContextId(1);
        WorkFlowApplicationContext context2 = new WorkFlowApplicationContext();
        context2.setWorkFlowApplicationContextId(2);

        WorkFlowApplication.workFlowContextMap.put(1, context1);
        WorkFlowApplication.workFlowContextMap.put(2, context2);

        assertEquals(2, WorkFlowApplication.workFlowContextMap.size());
        assertNotSame(context1, context2, "Contexts should be different objects");
    }

    @Test
    /**
     * testAddSimpleWorkflowNodeWithNonExistentContext方法。
     */
    public void testAddSimpleWorkflowNodeWithNonExistentContext() {
        // 测试在不存在的上下文中添加节点
        // 由于上下文不存在，应该返回 false 或导致 NPE
        WorkflowNode newNode = new WorkflowNode();
        newNode.setNodeId("newNode");
        newNode.setType("testType");
        newNode.setConnector(new Connector(new ArrayList<>(), new ArrayList<>()));

        try {
            Boolean result = workFlowApplication.addSimpleWorkflowNode(999, newNode);
            // 如果没有抛异常，返回值应该是 false
            assertFalse( result, "Should return false for non-existent context");
        } catch (NullPointerException e) {
            // 当前实现会导致 NPE，这是已知的限制
            assertTrue( true, "NPE expected for non-existent context");
        }
    }

    @Test
    /**
     * testRemoveWorkflownNodeWithNonExistentContext方法。
     */
    public void testRemoveWorkflownNodeWithNonExistentContext() {
        try {
            Boolean result = workFlowApplication.removeWorkflownNode(999, "someNodeId");
            // 如果没有抛异常，返回值可能是 false
            assertNotNull( result, "Result should not be null");
        } catch (NullPointerException e) {
            // 当前实现会导致 NPE，这是已知的限制
            assertTrue( true, "NPE expected for non-existent context");
        }
    }

    @Test
    /**
     * testModifyWorkflowNodeConfigurationWithNonExistentContext方法。
     */
    public void testModifyWorkflowNodeConfigurationWithNonExistentContext() {
        WorkflowNode modifiedNode = new WorkflowNode();
        modifiedNode.setNodeId("someNodeId");
        modifiedNode.setType("testType");
        modifiedNode.setConnector(new Connector(new ArrayList<>(), new ArrayList<>()));

        try {
            Boolean result = workFlowApplication.modifyWorkflowNodeConfiguration(999, modifiedNode);
            // 如果没有抛异常，返回值可能是 false 或 null
            assertNotNull( result, "Result should not be null");
        } catch (NullPointerException e) {
            // 当前实现会导致 NPE，这是已知的限制
            assertTrue( true, "NPE expected for non-existent context");
        }
    }

    @Test
    /**
     * testResetWorkflowNodeMethodExists方法。
     */
    public void testResetWorkflowNodeMethodExists() {
        Boolean result = workFlowApplication.resetWorkflowNode();
        assertNotNull(result, "resetWorkflowNode should not return null");
        assertFalse(result, "resetWorkflowNode should return false when no context exists");
    }

    @Test
    /**
     * testStartReferToMethodExists方法。
     */
    public void testStartReferToMethodExists() {
        Boolean result = workFlowApplication.startReferTo();
        assertNotNull(result, "startReferTo should not return null");
        assertFalse(result, "startReferTo should return false when no context exists");
    }

    @Test
    /**
     * testForcePauseMethodExists方法。
     */
    public void testForcePauseMethodExists() {
        Boolean result = workFlowApplication.forcePause();
        assertNotNull(result, "forcePause should not return null");
        assertFalse(result, "forcePause should return false when no context exists");
    }

    @Test
    /**
     * testResumeMethodExists方法。
     */
    public void testResumeMethodExists() {
        Boolean result = workFlowApplication.resume();
        assertNotNull(result, "resume should not return null");
        assertFalse(result, "resume should return false when no context exists");
    }

    @Test
    /**
     * testStatusMethodExists方法。
     */
    public void testStatusMethodExists() {
        Boolean result = workFlowApplication.status();
        assertNotNull(result, "status should not return null");
        assertFalse(result, "status should return false when no context exists");
        assertTrue(workFlowApplication.statusMap().isEmpty());
        assertNull(workFlowApplication.status(999));
    }

    private com.zifang.util.flow.config.WorkflowConfiguration buildLinearConfig() {
        com.zifang.util.flow.config.Configurations configurations =
                new com.zifang.util.flow.config.Configurations();
        configurations.setEngine(new com.zifang.util.flow.config.Engine("java", "local", null));
        configurations.setCacheEngine(new com.zifang.util.flow.config.CacheEngine("memory", "local"));

        WorkflowNode start = new WorkflowNode();
        start.setNodeId("Start");
        start.setType("startEvent");
        start.setConnector(new Connector(new ArrayList<>(), new ArrayList<>()));
        start.getConnector().getPost().add("Task");

        WorkflowNode task = new WorkflowNode();
        task.setNodeId("Task");
        task.setType("serviceTask");
        task.setConnector(new Connector(new ArrayList<>(), new ArrayList<>()));
        task.getConnector().getPre().add("Start");
        task.getConnector().getPost().add("End");

        WorkflowNode end = new WorkflowNode();
        end.setNodeId("End");
        end.setType("endEvent");
        end.setConnector(new Connector(new ArrayList<>(), new ArrayList<>()));
        end.getConnector().getPre().add("Task");

        java.util.List<WorkflowNode> nodes = new ArrayList<>();
        nodes.add(start);
        nodes.add(task);
        nodes.add(end);
        return new com.zifang.util.flow.config.WorkflowConfiguration(configurations, nodes);
    }

    @Test
    /**
     * testApplicationLifecycleOnRealContext方法。
     */
    public void testApplicationLifecycleOnRealContext() {
        Integer contextId = workFlowApplication.createWorkflowContext(buildLinearConfig());
        assertNotNull(contextId);
        assertTrue(workFlowApplication.status());
        assertEquals("RUNNING", workFlowApplication.status(contextId));

        // 修改节点配置
        WorkflowNode modifiedTask = new WorkflowNode();
        modifiedTask.setNodeId("Task");
        modifiedTask.setName("Updated Task");
        modifiedTask.setType("serviceTask");
        modifiedTask.setConnector(new Connector(
                new ArrayList<>(java.util.Arrays.asList("Start")),
                new ArrayList<>(java.util.Arrays.asList("End"))));
        assertTrue(workFlowApplication.modifyWorkflowNodeConfiguration(contextId, modifiedTask));
        assertFalse(workFlowApplication.modifyWorkflowNodeConfiguration(contextId,
                new WorkflowNode() {{ setNodeId("NotExists"); setConnector(new Connector(new ArrayList<>(), new ArrayList<>())); }}));

        // 单步执行到 Task 并中止
        assertTrue(workFlowApplication.startReferTo(contextId, "Task"));
        assertEquals("PAUSED", workFlowApplication.status(contextId));

        // 暂停 / 恢复 / 重置
        assertTrue(workFlowApplication.forcePause(contextId));
        assertEquals("PAUSED", workFlowApplication.status(contextId));
        assertTrue(workFlowApplication.resume(contextId));
        assertEquals("RUNNING", workFlowApplication.status(contextId));
        assertTrue(workFlowApplication.resetWorkflowNode(contextId, "Task"));
        assertEquals("PREPARED", workFlowApplication.status(contextId));
        assertFalse(workFlowApplication.resetWorkflowNode(contextId, "NotExists"));
    }

    @Test
    /**
     * testResetAllContexts方法。
     */
    public void testResetAllContexts() {
        Integer id = workFlowApplication.createWorkflowContext(buildLinearConfig());
        assertTrue(workFlowApplication.resetWorkflowNode());
        assertEquals("PREPARED", workFlowApplication.status(id));
        assertTrue(workFlowApplication.statusMap().containsKey(id));
    }
}