package com.zifang.util.flow.engine.runtime;

import com.zifang.util.flow.bpmn.BpmnDiagram;
import com.zifang.util.flow.engine.interfaces.EngineFactory;
import com.zifang.util.flow.executor.java.JavaEngine;
import com.zifang.util.flow.bpmn.BpmnModelConverter;
import com.zifang.util.flow.bpmn.BpmnXmlParser;
import com.zifang.util.flow.config.WorkflowConfiguration;
import com.zifang.util.flow.persistence.FileWorkflowPersistencePlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class WorkflowRuntimeEngineAdvancedTest {

    @TempDir
    public java.io.File temporaryFolder;

    private BpmnXmlParser parser;
    private BpmnModelConverter converter;

    @BeforeEach
    public void setUp() {
        EngineFactory.register("java", JavaEngine.class);
        parser = new BpmnXmlParser();
        converter = new BpmnModelConverter();
    }

    private WorkflowConfiguration convert(String xml) {
        return converter.convert(parser.parse(xml));
    }

    private WorkflowRuntimeEngine engineFor(String xml) {
        WorkflowRuntimeEngine engine = new WorkflowRuntimeEngine();
        engine.initialize(convert(xml));
        return engine;
    }

    @Test
    public void exclusiveGatewayTakesStandardDefaultFlowWhenNoConditionMatches() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"DefaultFlow_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <exclusiveGateway id=\"GW\" default=\"F_Default\"/>\n" +
                "    <serviceTask id=\"Fast\"/>\n" +
                "    <serviceTask id=\"Fallback\"/>\n" +
                "    <endEvent id=\"End\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"GW\"/>\n" +
                "    <sequenceFlow id=\"F_Fast\" sourceRef=\"GW\" targetRef=\"Fast\">\n" +
                "      <conditionExpression>${amount &gt; 1000}</conditionExpression>\n" +
                "    </sequenceFlow>\n" +
                "    <sequenceFlow id=\"F_Default\" sourceRef=\"GW\" targetRef=\"Fallback\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Fallback\" targetRef=\"End\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        BpmnDiagram diagram = parser.parse(xml);
        boolean defaultParsed = false;
        for (BpmnDiagram.BpmnSequenceFlow flow : diagram.getSequenceFlows()) {
            if ("F_Default".equals(flow.getId())) {
                defaultParsed = flow.isDefault();
            }
        }
        assertTrue(defaultParsed);

        WorkflowRuntimeEngine engine = new WorkflowRuntimeEngine();
        engine.initialize(converter.convert(diagram));
        engine.setVariable("amount", 10);
        ExecutionResult result = engine.start();

        assertEquals("COMPLETED", result.getStatus());
        assertTrue(result.getCompletedNodes().contains("Fallback"));
        assertFalse(result.getCompletedNodes().contains("Fast"));
    }

    @Test
    public void exclusiveGatewayDoesNotTakeDefaultWhenConditionMatches() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"DefaultFlowHit_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <exclusiveGateway id=\"GW\" default=\"F_Default\"/>\n" +
                "    <serviceTask id=\"Fast\"/>\n" +
                "    <serviceTask id=\"Fallback\"/>\n" +
                "    <endEvent id=\"End\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"GW\"/>\n" +
                "    <sequenceFlow id=\"F_Fast\" sourceRef=\"GW\" targetRef=\"Fast\">\n" +
                "      <conditionExpression>${amount &gt; 1000}</conditionExpression>\n" +
                "    </sequenceFlow>\n" +
                "    <sequenceFlow id=\"F_Default\" sourceRef=\"GW\" targetRef=\"Fallback\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Fast\" targetRef=\"End\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        WorkflowRuntimeEngine engine = engineFor(xml);
        engine.setVariable("amount", 5000);
        ExecutionResult result = engine.start();

        assertEquals("COMPLETED", result.getStatus());
        assertTrue(result.getCompletedNodes().contains("Fast"));
        assertFalse(result.getCompletedNodes().contains("Fallback"));
    }

    @Test
    public void inclusiveGatewayActivatesAllMatchingBranchesAndJoins() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"Inclusive_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <inclusiveGateway id=\"Split\"/>\n" +
                "    <serviceTask id=\"Notify\"/>\n" +
                "    <serviceTask id=\"Audit\"/>\n" +
                "    <inclusiveGateway id=\"Join\"/>\n" +
                "    <endEvent id=\"End\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"Split\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Split\" targetRef=\"Notify\">\n" +
                "      <conditionExpression>${notify == true}</conditionExpression>\n" +
                "    </sequenceFlow>\n" +
                "    <sequenceFlow id=\"F3\" sourceRef=\"Split\" targetRef=\"Audit\">\n" +
                "      <conditionExpression>${audit == true}</conditionExpression>\n" +
                "    </sequenceFlow>\n" +
                "    <sequenceFlow id=\"F4\" sourceRef=\"Notify\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F5\" sourceRef=\"Audit\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F6\" sourceRef=\"Join\" targetRef=\"End\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        WorkflowRuntimeEngine engine = engineFor(xml);
        engine.setVariable("notify", true);
        engine.setVariable("audit", true);
        ExecutionResult result = engine.start();

        assertEquals("COMPLETED", result.getStatus());
        assertTrue(result.getCompletedNodes().contains("Notify"));
        assertTrue(result.getCompletedNodes().contains("Audit"));
        assertTrue(result.getCompletedNodes().contains("Join"));
        assertTrue(result.getCompletedNodes().contains("End"));
    }

    @Test
    public void inclusiveGatewaySingleBranchDoesNotDeadlockAtJoin() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"InclusiveSingle_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <inclusiveGateway id=\"Split\"/>\n" +
                "    <serviceTask id=\"Notify\"/>\n" +
                "    <serviceTask id=\"Audit\"/>\n" +
                "    <inclusiveGateway id=\"Join\"/>\n" +
                "    <endEvent id=\"End\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"Split\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Split\" targetRef=\"Notify\">\n" +
                "      <conditionExpression>${notify == true}</conditionExpression>\n" +
                "    </sequenceFlow>\n" +
                "    <sequenceFlow id=\"F3\" sourceRef=\"Split\" targetRef=\"Audit\">\n" +
                "      <conditionExpression>${audit == true}</conditionExpression>\n" +
                "    </sequenceFlow>\n" +
                "    <sequenceFlow id=\"F4\" sourceRef=\"Notify\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F5\" sourceRef=\"Audit\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F6\" sourceRef=\"Join\" targetRef=\"End\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        WorkflowRuntimeEngine engine = engineFor(xml);
        engine.setVariable("notify", true);
        engine.setVariable("audit", false);
        ExecutionResult result = engine.start();

        assertEquals("COMPLETED", result.getStatus());
        assertTrue(result.getCompletedNodes().contains("Notify"));
        assertFalse(result.getCompletedNodes().contains("Audit"));
        assertTrue(result.getCompletedNodes().contains("Join"));
        assertTrue(result.getCompletedNodes().contains("End"));
    }

    @Test
    public void parallelSplitAndJoinCompleteDiamondExactlyOnce() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"Parallel_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <parallelGateway id=\"Split\"/>\n" +
                "    <serviceTask id=\"BranchA\"/>\n" +
                "    <serviceTask id=\"BranchB\"/>\n" +
                "    <parallelGateway id=\"Join\"/>\n" +
                "    <serviceTask id=\"After\"/>\n" +
                "    <endEvent id=\"End\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"Split\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Split\" targetRef=\"BranchA\"/>\n" +
                "    <sequenceFlow id=\"F3\" sourceRef=\"Split\" targetRef=\"BranchB\"/>\n" +
                "    <sequenceFlow id=\"F4\" sourceRef=\"BranchA\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F5\" sourceRef=\"BranchB\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F6\" sourceRef=\"Join\" targetRef=\"After\"/>\n" +
                "    <sequenceFlow id=\"F7\" sourceRef=\"After\" targetRef=\"End\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        WorkflowRuntimeEngine engine = engineFor(xml);
        ExecutionResult result = engine.start();

        assertEquals("COMPLETED", result.getStatus());
        assertTrue(result.getCompletedNodes().contains("BranchA"));
        assertTrue(result.getCompletedNodes().contains("BranchB"));
        assertTrue(result.getCompletedNodes().contains("Join"));
        assertTrue(result.getCompletedNodes().contains("After"));
        assertEquals(1, java.util.Collections.frequency(result.getCompletedNodes(), "Join"));
        assertEquals("executed", engine.getNodeMap().get("Join").getStatus());
    }

    @Test
    public void parallelJoinWaitsForUserTaskBranchAndResumesAfterCompletion() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"ParallelUserTask_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <parallelGateway id=\"Split\"/>\n" +
                "    <userTask id=\"Approve\"/>\n" +
                "    <serviceTask id=\"Auto\"/>\n" +
                "    <parallelGateway id=\"Join\"/>\n" +
                "    <endEvent id=\"End\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"Split\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Split\" targetRef=\"Approve\"/>\n" +
                "    <sequenceFlow id=\"F3\" sourceRef=\"Split\" targetRef=\"Auto\"/>\n" +
                "    <sequenceFlow id=\"F4\" sourceRef=\"Approve\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F5\" sourceRef=\"Auto\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F6\" sourceRef=\"Join\" targetRef=\"End\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        WorkflowRuntimeEngine engine = engineFor(xml);
        ExecutionResult paused = engine.start();

        assertEquals("PAUSED", paused.getStatus());
        assertEquals(java.util.Collections.singletonList("Approve"), engine.getPendingUserTasks());
        assertTrue(paused.getCompletedNodes().contains("Auto"));
        assertFalse(paused.getCompletedNodes().contains("Join"));
        assertFalse(paused.getCompletedNodes().contains("End"));

        ExecutionResult resumed = engine.resume("Approve");
        assertEquals("COMPLETED", resumed.getStatus());
        assertTrue(resumed.getCompletedNodes().contains("Approve"));
        assertTrue(resumed.getCompletedNodes().contains("Join"));
        assertTrue(resumed.getCompletedNodes().contains("End"));
        assertTrue(resumed.getPendingUserTaskNodes().isEmpty());
    }

    @Test
    public void userTaskResumeContinuesDownstream() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"Resume_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <userTask id=\"Review\"/>\n" +
                "    <serviceTask id=\"Publish\"/>\n" +
                "    <endEvent id=\"End\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"Review\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Review\" targetRef=\"Publish\"/>\n" +
                "    <sequenceFlow id=\"F3\" sourceRef=\"Publish\" targetRef=\"End\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        WorkflowRuntimeEngine engine = engineFor(xml);
        ExecutionResult paused = engine.start();
        assertEquals("PAUSED", paused.getStatus());
        assertEquals("waiting", engine.getNodeMap().get("Review").getStatus());

        ExecutionResult resumed = engine.resume("Review");
        assertEquals("COMPLETED", resumed.getStatus());
        assertTrue(resumed.getCompletedNodes().contains("Review"));
        assertTrue(resumed.getCompletedNodes().contains("Publish"));
        assertTrue(resumed.getCompletedNodes().contains("End"));
        assertEquals("executed", engine.getNodeMap().get("Review").getStatus());
        assertTrue(resumed.getPendingUserTaskNodes().isEmpty());
    }

    @Test
    public void snapshotRestoreResumesUserTaskWithNestedForkToken() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"Snapshot_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <parallelGateway id=\"Split\"/>\n" +
                "    <userTask id=\"Approve\"/>\n" +
                "    <serviceTask id=\"Auto\"/>\n" +
                "    <parallelGateway id=\"Join\"/>\n" +
                "    <endEvent id=\"End\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"Split\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Split\" targetRef=\"Approve\"/>\n" +
                "    <sequenceFlow id=\"F3\" sourceRef=\"Split\" targetRef=\"Auto\"/>\n" +
                "    <sequenceFlow id=\"F4\" sourceRef=\"Approve\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F5\" sourceRef=\"Auto\" targetRef=\"Join\"/>\n" +
                "    <sequenceFlow id=\"F6\" sourceRef=\"Join\" targetRef=\"End\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        FileWorkflowPersistencePlugin plugin =
                new FileWorkflowPersistencePlugin(java.nio.file.Files.createDirectories(new java.io.File(temporaryFolder, "snapshots").toPath()).toString());
        WorkflowRuntimeEngine engine = engineFor(xml);
        engine.setPersistencePlugin(plugin);
        engine.setVariable("operator", "alice");
        ExecutionResult paused = engine.start();
        assertEquals("PAUSED", paused.getStatus());
        String processId = engine.getProcessId();
        assertNotNull(plugin.load(processId));

        WorkflowRuntimeEngine restored = new WorkflowRuntimeEngine();
        restored.setPersistencePlugin(plugin);
        restored.restoreFromSnapshot(processId);
        assertEquals("alice", restored.getVariable("operator"));
        assertEquals("PAUSED", restored.getCurrentResult().getStatus());
        assertEquals(java.util.Collections.singletonList("Approve"), restored.getPendingUserTasks());
        assertEquals(1, restored.getWaitingTokenCount());

        ExecutionResult resumed = restored.resume("Approve");
        assertEquals("COMPLETED", resumed.getStatus());
        assertTrue(resumed.getCompletedNodes().contains("Approve"));
        assertTrue(resumed.getCompletedNodes().contains("Join"));
        assertTrue(resumed.getCompletedNodes().contains("End"));
    }

    @Test
    public void loopIsStoppedByMaxTransitionsGuard() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
                "  <process id=\"Loop_Proc\">\n" +
                "    <startEvent id=\"Start\"/>\n" +
                "    <serviceTask id=\"Loop\"/>\n" +
                "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"Loop\"/>\n" +
                "    <sequenceFlow id=\"F2\" sourceRef=\"Loop\" targetRef=\"Loop\"/>\n" +
                "  </process>\n" +
                "</definitions>";

        WorkflowRuntimeEngine engine = engineFor(xml);
        engine.setMaxTransitions(10);
        ExecutionResult result = engine.start();

        assertEquals("FAILED", result.getStatus());
        assertNotNull(result.getErrorMessage());
        assertTrue(result.getErrorMessage().contains("Maximum transitions"));
        assertEquals("failed", engine.getNodeMap().get("Loop").getStatus());
    }
}
