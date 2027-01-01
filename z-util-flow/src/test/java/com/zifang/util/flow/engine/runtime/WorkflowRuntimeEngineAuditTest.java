package com.zifang.util.flow.engine.runtime;

import com.zifang.util.flow.bpmn.BpmnModelConverter;
import com.zifang.util.flow.bpmn.BpmnXmlParser;
import com.zifang.util.flow.config.ExecutableWorkflowNode;
import com.zifang.util.flow.config.WorkflowConfiguration;
import com.zifang.util.flow.engine.interfaces.AbstractEngine;
import com.zifang.util.flow.engine.interfaces.AbstractEngineService;
import com.zifang.util.flow.engine.interfaces.EngineFactory;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 工作流运行时审计项回归：缺少引擎/服务显式失败、已完成流程 start 幂等。
 */
public class WorkflowRuntimeEngineAuditTest {

    private static final String LINEAR_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">\n" +
            "  <process id=\"Audit_Proc\">\n" +
            "    <startEvent id=\"Start\"/>\n" +
            "    <serviceTask id=\"Task\"/>\n" +
            "    <endEvent id=\"End\"/>\n" +
            "    <sequenceFlow id=\"F1\" sourceRef=\"Start\" targetRef=\"Task\"/>\n" +
            "    <sequenceFlow id=\"F2\" sourceRef=\"Task\" targetRef=\"End\"/>\n" +
            "  </process>\n" +
            "</definitions>";

    private WorkflowConfiguration convert(String xml) {
        return new BpmnModelConverter().convert(new BpmnXmlParser().parse(xml));
    }

    @Test
    public void missingEngineFailsProcessInsteadOfSilentSuccess() {
        WorkflowConfiguration config = convert(LINEAR_XML);
        config.getConfigurations().getEngine().setType("missing-engine-type");
        WorkflowRuntimeEngine engine = new WorkflowRuntimeEngine();
        engine.initialize(config);
        ExecutionResult result = engine.start();

        assertEquals("FAILED", result.getStatus());
        assertFalse(result.getCompletedNodes().contains("Task"));
        assertNotNull(result.getErrorMessage());
        assertTrue(result.getErrorMessage().contains("No engine registered"));
    }

    public static class CountingEngine extends AbstractEngine {
        @Override
        public Map<String, Class<? extends AbstractEngineService>> getRegisteredEngineServiceMap() {
            Map<String, Class<? extends AbstractEngineService>> map = new LinkedHashMap<>();
            map.put("default", CountingService.class);
            return map;
        }

        @Override
        public AbstractEngineService getRegisteredEngineService(String serviceUnit) {
            return new CountingService();
        }

        @Override
        public void register(String name, Class<? extends AbstractEngineService> engineService) {
        }

        @Override
        public void doInitial() {
        }
    }

    public static class CountingService extends AbstractEngineService {
        static final AtomicInteger INVOCATIONS = new AtomicInteger();

        @Override
        public void exec(ExecutableWorkflowNode node) {
            INVOCATIONS.incrementAndGet();
        }
    }

    @Test
    public void startOnCompletedProcessIsIdempotent() {
        CountingService.INVOCATIONS.set(0);
        EngineFactory.register("counting-audit", CountingEngine.class);
        WorkflowConfiguration config = convert(LINEAR_XML);
        config.getConfigurations().getEngine().setType("counting-audit");
        WorkflowRuntimeEngine engine = new WorkflowRuntimeEngine();
        engine.initialize(config);

        ExecutionResult first = engine.start();
        assertEquals("COMPLETED", first.getStatus());
        assertTrue(CountingService.INVOCATIONS.get() > 0);
        int invocationsAfterFirst = CountingService.INVOCATIONS.get();

        ExecutionResult second = engine.start();
        assertEquals("COMPLETED", second.getStatus());
        assertEquals(invocationsAfterFirst, CountingService.INVOCATIONS.get(),
                "已完成流程再次 start 不应重置并重复执行节点");
    }
}
