package com.zifang.util.flow.engine.runtime;

import com.zifang.util.core.state.StateMachine;
import com.zifang.util.json.JsonUtil;
import com.zifang.util.flow.config.Connector;
import com.zifang.util.flow.config.ExecutableWorkflowNode;
import com.zifang.util.flow.config.NodeLifeCycle;
import com.zifang.util.flow.config.WorkflowConfiguration;
import com.zifang.util.flow.config.WorkflowNode;
import com.zifang.util.flow.engine.interfaces.AbstractEngine;
import com.zifang.util.flow.engine.interfaces.AbstractEngineService;
import com.zifang.util.flow.engine.interfaces.EngineFactory;
import com.zifang.util.flow.persistence.WorkflowPersistencePlugin;
import com.zifang.util.flow.persistence.WorkflowSnapshot;
import com.zifang.util.flow.engine.runtime.WorkflowExecutionStateMachine.NodeEvent;
import com.zifang.util.flow.engine.runtime.WorkflowExecutionStateMachine.NodeState;
import com.zifang.util.flow.engine.runtime.WorkflowExecutionStateMachine.ProcessEvent;
import com.zifang.util.flow.engine.runtime.WorkflowExecutionStateMachine.ProcessState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 工作流运行时执行引擎。
 * <p>
 * 以显式状态机 + token 队列驱动执行：
 * <ul>
 *   <li>流程/节点生命周期由 {@link WorkflowExecutionStateMachine} 约束，不再散落字符串赋值</li>
 *   <li>每条执行路径是一个 {@link WorkflowToken}，并行/包容网关通过 token 上的分叉帧汇合</li>
 *   <li>支持排他网关默认流、包容网关多分支、用户任务正确暂停/恢复、失败态与快照恢复</li>
 * </ul>
 *
 * @see ExecutionResult
 * @see GatewayEvaluator
 * @see ExecutableWorkflowNode
 */
public class WorkflowRuntimeEngine {

    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_PAUSED = "PAUSED";
    private static final int DEFAULT_MAX_TRANSITIONS = 100000;

    private WorkflowConfiguration configuration;
    private Map<String, ExecutableWorkflowNode> nodeMap;
    private Map<String, Object> variables;
    private ExecutionResult currentResult;
    private String processId;
    private AtomicInteger nodeIdGenerator;
    private AbstractEngine abstractEngine;
    private WorkflowPersistencePlugin persistencePlugin;
    private com.zifang.util.flow.components.WorkFlowApplicationContext applicationContext;

    // -------- 状态机运行时 --------
    private StateMachine<ProcessState, ProcessEvent, Object> processMachine;
    private Map<String, StateMachine<NodeState, NodeEvent, Object>> nodeMachines;
    private Deque<WorkflowToken> tokenQueue;
    private List<WorkflowToken> waitingTokens;
    private Map<String, Integer> joinArrivalCounts;
    private int tokenSequence;
    private int forkSequence;
    private int transitionCount;
    private int maxTransitions = DEFAULT_MAX_TRANSITIONS;
    private String stopAtNodeId;

    /**
     * 构造函数，初始化运行时引擎。
     */
    public WorkflowRuntimeEngine() {
        this.nodeMap = new HashMap<>();
        this.variables = new HashMap<>();
        this.currentResult = new ExecutionResult();
        this.nodeIdGenerator = new AtomicInteger(0);
        this.nodeMachines = new HashMap<>();
        this.tokenQueue = new ArrayDeque<>();
        this.waitingTokens = new ArrayList<>();
        this.joinArrivalCounts = new HashMap<>();
        this.processMachine = WorkflowExecutionStateMachine.newProcessMachine();
    }

    /**
     * 使用工作流配置初始化运行时引擎。
     *
     * @param configuration 工作流配置
     */
    public void initialize(WorkflowConfiguration configuration) {
        this.configuration = configuration;
        this.processId = "process-" + nodeIdGenerator.getAndIncrement();
        this.nodeMap.clear();
        this.variables.clear();
        this.nodeMachines.clear();
        this.tokenQueue.clear();
        this.waitingTokens.clear();
        this.joinArrivalCounts.clear();
        this.transitionCount = 0;
        this.processMachine = WorkflowExecutionStateMachine.newProcessMachine();

        buildNodeMap();
        wireConnections();
        initializeCountDownLatches();
        initializeExecutionResult();
    }

    private void buildNodeMap() {
        if (configuration == null) {
            return;
        }
        if (configuration.getConfigurations() != null) {
            this.abstractEngine = EngineFactory.getEngine(configuration.getConfigurations().getEngine());
        } else {
            this.abstractEngine = null;
        }
        if (configuration.getWorkflowNodeList() == null) {
            return;
        }
        for (WorkflowNode workflowNode : configuration.getWorkflowNodeList()) {
            ExecutableWorkflowNode executableNode = new ExecutableWorkflowNode(workflowNode);
            executableNode.setAbstractEngine(abstractEngine);
            executableNode.setStatus(NodeLifeCycle.PREPARED);
            nodeMap.put(workflowNode.getNodeId(), executableNode);
            nodeMachines.put(workflowNode.getNodeId(), WorkflowExecutionStateMachine.newNodeMachine());
        }
    }

    private void wireConnections() {
        for (ExecutableWorkflowNode node : nodeMap.values()) {
            Connector connector = node.getConnector();
            if (connector == null) {
                continue;
            }
            List<String> preList = connector.getPre();
            List<String> postList = connector.getPost();

            if (preList != null) {
                for (String preId : preList) {
                    ExecutableWorkflowNode preNode = nodeMap.get(preId);
                    if (preNode != null) {
                        node.putPre(preNode);
                        preNode.putPost(node);
                    }
                }
            }
            if (postList != null) {
                for (String postId : postList) {
                    ExecutableWorkflowNode postNode = nodeMap.get(postId);
                    if (postNode != null) {
                        node.putPost(postNode);
                        postNode.putPre(node);
                    }
                }
            }
        }
    }

    private void initializeCountDownLatches() {
        for (ExecutableWorkflowNode node : nodeMap.values()) {
            CountDownLatch latch = new CountDownLatch(node.getPre().size());
            node.setCountDownLatch(latch);
        }
        for (ExecutableWorkflowNode node : nodeMap.values()) {
            for (ExecutableWorkflowNode postNode : node.getPost()) {
                node.getPostCountDownLatchList().add(postNode.getCountDownLatch());
            }
        }
    }

    private void initializeExecutionResult() {
        currentResult = ExecutionResult.builder()
                .processId(processId)
                .status(STATUS_RUNNING)
                .variables(new HashMap<>(variables))
                .completedNodes(new ArrayList<>())
                .pendingNodes(new ArrayList<>(nodeMap.keySet()))
                .pendingUserTaskNodes(new ArrayList<>())
                .build();
    }

    /**
     * 启动工作流执行，从没有前置节点的起始节点开始。
     *
     * @return 执行结果
     */
    public ExecutionResult start() {
        if (STATUS_COMPLETED.equals(currentResult.getStatus())) {
            // 已完成流程 start 幂等：不重置节点状态、不重复执行
            return currentResult;
        }
        this.stopAtNodeId = null;
        return doStart();
    }

    /**
     * 绑定所属应用上下文（执行期传递给共享的引擎服务实例）。
     */
    public void setApplicationContext(com.zifang.util.flow.components.WorkFlowApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    /**
     * 执行至指定节点后中止（该节点进入等待态，可通过 resume(nodeId) 继续）。
     *
     * @param nodeId 中止节点ID
     * @return 执行结果
     */
    public ExecutionResult startTo(String nodeId) {
        if (nodeId == null || !nodeMap.containsKey(nodeId)) {
            throw new IllegalArgumentException("Node not found: " + nodeId);
        }
        this.stopAtNodeId = nodeId;
        return doStart();
    }

    /**
     * 强制暂停当前流程状态机。
     */
    public void pause() {
        ProcessState state = processMachine.getCurrentState();
        if (state == ProcessState.RUNNING) {
            processMachine.fire(ProcessEvent.SUSPEND, null, false);
        }
        if (currentResult.getStatus() == null || STATUS_RUNNING.equals(currentResult.getStatus())) {
            currentResult.setStatus(STATUS_PAUSED);
        }
    }

    /**
     * 恢复已暂停的流程状态机。
     */
    public void resumePaused() {
        ProcessState state = processMachine.getCurrentState();
        if (state == ProcessState.PAUSED) {
            processMachine.fire(ProcessEvent.RESUME, null, false);
        }
        if (STATUS_PAUSED.equals(currentResult.getStatus())) {
            currentResult.setStatus(STATUS_RUNNING);
        }
    }

    private ExecutionResult doStart() {
        if (tokenQueue == null) {
            tokenQueue = new ArrayDeque<>();
        }
        if (isFailed()) {
            return currentResult;
        }
        List<ExecutableWorkflowNode> startNodes = findStartNodes();
        if (startNodes.isEmpty()) {
            processMachine.fire(ProcessEvent.COMPLETE, null, false);
            currentResult.setStatus(STATUS_COMPLETED);
            currentResult.setCurrentNodeId(null);
            return currentResult;
        }

        ensureProcessRunning();
        currentResult.setStatus(STATUS_RUNNING);
        for (ExecutableWorkflowNode startNode : startNodes) {
            tokenQueue.add(new WorkflowToken(nextTokenId(), startNode.getNodeId()));
        }
        runTokenQueue();
        finalizeProcessState();
        return currentResult;
    }

    /**
     * 恢复指定等待节点的执行（例如用户完成任务后）。
     *
     * @param nodeId 要恢复执行的节点ID
     * @return 执行结果
     */
    public ExecutionResult resume(String nodeId) {
        ExecutableWorkflowNode node = nodeMap.get(nodeId);
        if (node == null) {
            failProcess("Node not found: " + nodeId);
            saveSnapshotQuietly();
            return currentResult;
        }

        WorkflowToken waiting = removeWaitingToken(nodeId);
        if (waiting == null) {
            // 不合成无 ForkFrame 的 token：那会让并行/包容汇聚计数失配
            failProcess(currentResult.getPendingUserTaskNodes().contains(nodeId)
                    ? "Waiting token missing for node: " + nodeId
                    : "Node is not waiting for resume: " + nodeId);
            saveSnapshotQuietly();
            return currentResult;
        }

        ProcessState ps = processMachine.getCurrentState();
        if (ps == ProcessState.PAUSED) {
            processMachine.fire(ProcessEvent.RESUME, null, false);
        } else if (ps == ProcessState.FAILED || ps == ProcessState.COMPLETED) {
            failProcess("Process is not resumable in state " + ps);
            return currentResult;
        }
        currentResult.setStatus(WorkflowExecutionStateMachine.toStatus(processMachine.getCurrentState()));
        currentResult.setErrorMessage(null);

        NodeState nodeState = getNodeState(nodeId);
        if (nodeState == NodeState.PREPARED) {
            fireNode(nodeId, NodeEvent.START);
        }
        completeNode(node);
        currentResult.removePendingUserTaskNode(nodeId);

        emitOutgoing(node, waiting, postNodes(node));
        runTokenQueue();
        finalizeProcessState();
        return currentResult;
    }

    private List<ExecutableWorkflowNode> findStartNodes() {
        List<ExecutableWorkflowNode> startNodes = new ArrayList<>();
        for (ExecutableWorkflowNode node : nodeMap.values()) {
            if (node.getPre().isEmpty()) {
                startNodes.add(node);
            }
        }
        return startNodes;
    }

    private void runTokenQueue() {
        while (!tokenQueue.isEmpty() && !isFailed()) {
            WorkflowToken token = tokenQueue.pollFirst();
            if (stopAtNodeId != null && stopAtNodeId.equals(token.getNodeId())) {
                stopAtToken(token);
                break;
            }
            processToken(token);
        }
    }

    private void stopAtToken(WorkflowToken token) {
        ExecutableWorkflowNode node = nodeMap.get(token.getNodeId());
        if (node == null) {
            return;
        }
        prepareNodeForStart(node);
        waitNode(node);
        waitingTokens.add(token);
        currentResult.setCurrentNodeId(node.getNodeId());
        currentResult.setStatus(STATUS_PAUSED);
        ProcessState state = processMachine.getCurrentState();
        if (state == ProcessState.RUNNING) {
            processMachine.fire(ProcessEvent.SUSPEND, null, false);
        }
    }

    private void processToken(WorkflowToken token) {
        if (token == null || token.getNodeId() == null) {
            return;
        }
        ExecutableWorkflowNode node = nodeMap.get(token.getNodeId());
        if (node == null) {
            failProcess("Node not found: " + token.getNodeId());
            return;
        }
        if (++transitionCount > maxTransitions) {
            failNode(node);
            failProcess("Maximum transitions exceeded: " + maxTransitions);
            return;
        }

        if (isJoinGateway(node)) {
            if (!awaitJoin(node, token)) {
                return;
            }
        } else {
            prepareNodeForStart(node);
        }

        String nodeId = node.getNodeId();
        String type = node.getType() == null ? "" : node.getType();
        String lowerType = type.toLowerCase();
        currentResult.setCurrentNodeId(nodeId);

        try {
            if ("exclusivegateway".equals(lowerType)) {
                executeExclusiveGateway(node, token);
            } else if ("parallelgateway".equals(lowerType)) {
                completeNode(node);
                emitOutgoing(node, token, postNodes(node));
            } else if ("inclusivegateway".equals(lowerType)) {
                executeInclusiveGateway(node, token);
            } else if ("userTask".equalsIgnoreCase(type)) {
                if (!invokeEngineService(node)) {
                    return;
                }
                waitNode(node);
                waitingTokens.add(token);
                currentResult.addPendingUserTaskNode(nodeId);
            } else if ("endEvent".equalsIgnoreCase(type)) {
                if (!invokeEngineService(node)) {
                    return;
                }
                completeNode(node);
            } else {
                if (!invokeEngineService(node)) {
                    return;
                }
                completeNode(node);
                emitOutgoing(node, token, postNodes(node));
            }
        } catch (Exception e) {
            failNode(node);
            failProcess("Node execution failed: " + nodeId + " - " + e.getMessage());
        }
    }

    private boolean isJoinGateway(ExecutableWorkflowNode node) {
        if (node.getPre().size() <= 1) {
            return false;
        }
        String type = node.getType();
        return "parallelGateway".equalsIgnoreCase(type) || "inclusiveGateway".equalsIgnoreCase(type);
    }

    /**
     * 分叉分支到达汇合网关。未到齐返回 false（token 被汇合点吸收等待）；
     * 到齐时弹出分叉帧并把节点从 waiting 推回 active，返回 true 继续执行网关。
     */
    private boolean awaitJoin(ExecutableWorkflowNode node, WorkflowToken token) {
        WorkflowToken.ForkFrame frame = token.peekFork();
        boolean useFrame = frame != null;
        int expected = useFrame ? frame.getBranchCount() : node.getPre().size();
        if (expected < 1) {
            expected = 1;
        }
        String bucketKey = node.getNodeId() + "|" + (useFrame ? frame.getGroupId() : "__default__");
        int arrived = joinArrivalCounts.getOrDefault(bucketKey, 0) + 1;
        joinArrivalCounts.put(bucketKey, arrived);

        NodeState state = getNodeState(node.getNodeId());
        if (state == NodeState.COMPLETED || state == NodeState.FAILED || state == NodeState.SKIPPED) {
            fireNode(node.getNodeId(), NodeEvent.RESET);
            state = NodeState.PREPARED;
        }
        if (state == NodeState.PREPARED) {
            fireNode(node.getNodeId(), NodeEvent.START);
            fireNode(node.getNodeId(), NodeEvent.WAIT);
        } else if (state == NodeState.ACTIVE) {
            fireNode(node.getNodeId(), NodeEvent.WAIT);
        }

        if (arrived < expected) {
            return false;
        }
        if (useFrame) {
            token.popFork();
        }
        joinArrivalCounts.remove(bucketKey);
        fireNode(node.getNodeId(), NodeEvent.RESUME);
        return true;
    }

    private void executeExclusiveGateway(ExecutableWorkflowNode gatewayNode, WorkflowToken token) {
        List<ExecutableWorkflowNode> postNodes = postNodes(gatewayNode);
        String defaultTarget = defaultFlowTarget(gatewayNode);
        GatewayEvaluator evaluator = new GatewayEvaluator();
        ExecutableWorkflowNode selected = null;

        for (ExecutableWorkflowNode postNode : postNodes) {
            if (defaultTarget != null && defaultTarget.equals(postNode.getNodeId())) {
                continue;
            }
            String condition = conditionOf(gatewayNode, postNode);
            if (evaluator.evaluate(condition, variables)) {
                selected = postNode;
                break;
            }
        }
        if (selected == null && defaultTarget != null) {
            for (ExecutableWorkflowNode postNode : postNodes) {
                if (defaultTarget.equals(postNode.getNodeId())) {
                    selected = postNode;
                    break;
                }
            }
        }

        if (selected == null && !postNodes.isEmpty()) {
            throw new IllegalStateException("No outgoing sequence flow matched for exclusive gateway: "
                    + gatewayNode.getNodeId());
        }
        completeNode(gatewayNode);
        if (selected != null) {
            emitOutgoing(gatewayNode, token, Collections.singletonList(selected), postNodes.size() > 1);
        }
    }

    private void executeInclusiveGateway(ExecutableWorkflowNode gatewayNode, WorkflowToken token) {
        List<ExecutableWorkflowNode> postNodes = postNodes(gatewayNode);
        String defaultTarget = defaultFlowTarget(gatewayNode);
        GatewayEvaluator evaluator = new GatewayEvaluator();
        List<ExecutableWorkflowNode> selected = new ArrayList<>();

        for (ExecutableWorkflowNode postNode : postNodes) {
            if (defaultTarget != null && defaultTarget.equals(postNode.getNodeId())) {
                continue;
            }
            String condition = conditionOf(gatewayNode, postNode);
            if (evaluator.evaluate(condition, variables)) {
                selected.add(postNode);
            }
        }
        if (selected.isEmpty() && defaultTarget != null) {
            for (ExecutableWorkflowNode postNode : postNodes) {
                if (defaultTarget.equals(postNode.getNodeId())) {
                    selected.add(postNode);
                    break;
                }
            }
        }

        completeNode(gatewayNode);
        emitOutgoing(gatewayNode, token, selected, postNodes.size() > 1);
    }

    private String defaultFlowTarget(ExecutableWorkflowNode gatewayNode) {
        Map<String, String> cache = gatewayNode.getCache();
        if (cache == null) {
            return null;
        }
        String target = cache.get("defaultFlow");
        return target == null || target.trim().isEmpty() ? null : target.trim();
    }

    /**
     * 读取 source→target 这条出线的条件表达式。
     * 优先级：按源分键 conditionExpression:&lt;sourceId&gt; &gt; 单值 conditionExpression &gt; invokeParameter。
     */
    private String conditionOf(ExecutableWorkflowNode source, ExecutableWorkflowNode target) {
        Map<String, String> cache = target.getCache();
        if (cache != null) {
            String key = "conditionExpression:" + source.getNodeId();
            if (cache.containsKey(key)) {
                String value = cache.get(key);
                return value == null ? "" : value;
            }
            if (cache.containsKey("conditionExpression")) {
                String value = cache.get("conditionExpression");
                return value == null ? "" : value;
            }
        }
        Object parameter = target.getInvokeParameter();
        return parameter instanceof String ? (String) parameter : "";
    }

    private void prepareNodeForStart(ExecutableWorkflowNode node) {
        String nodeId = node.getNodeId();
        NodeState state = getNodeState(nodeId);
        if (state == NodeState.WAITING || state == NodeState.COMPLETED
                || state == NodeState.FAILED || state == NodeState.SKIPPED) {
            fireNode(nodeId, NodeEvent.RESET);
            state = NodeState.PREPARED;
        }
        if (state == NodeState.PREPARED) {
            fireNode(nodeId, NodeEvent.START);
        }
        node.setStatus(WorkflowExecutionStateMachine.toStatus(getNodeState(nodeId)));
    }

    private boolean invokeEngineService(ExecutableWorkflowNode node) {
        try {
            if (node.getAbstractEngineService() == null && abstractEngine != null) {
                AbstractEngineService engineService = abstractEngine.getRegisteredEngineService(node.getServiceUnit());
                node.setAbstractEngineService(engineService);
            }
            AbstractEngineService engineService = node.getAbstractEngineService();
            if (engineService == null) {
                // 服务/引擎缺失必须显式失败，不能把未执行的节点标记为完成
                String reason = abstractEngine == null
                        ? "No engine registered for node " + node.getNodeId()
                        : "No engine service for node " + node.getNodeId()
                        + " (serviceUnit=" + node.getServiceUnit() + ")";
                failNode(node);
                failProcess(reason);
                return false;
            }
            if (applicationContext != null) {
                engineService.setWorkFlowApplicationContext(applicationContext);
            }
            engineService.setInvokeParameter(node.getInvokeParameter());
            engineService.exec(node);
            return true;
        } catch (Exception e) {
            failNode(node);
            failProcess("Node execution failed: " + node.getNodeId() + " - " + e.getMessage());
            return false;
        }
    }

    private void waitNode(ExecutableWorkflowNode node) {
        if (getNodeState(node.getNodeId()) == NodeState.ACTIVE) {
            fireNode(node.getNodeId(), NodeEvent.WAIT);
        }
    }

    private void completeNode(ExecutableWorkflowNode node) {
        String nodeId = node.getNodeId();
        NodeState state = getNodeState(nodeId);
        if (state == NodeState.WAITING) {
            fireNode(nodeId, NodeEvent.RESUME);
            state = getNodeState(nodeId);
        }
        if (state == NodeState.ACTIVE) {
            fireNode(nodeId, NodeEvent.COMPLETE);
        } else if (state != NodeState.COMPLETED) {
            fireNode(nodeId, NodeEvent.RESET);
            fireNode(nodeId, NodeEvent.START);
            fireNode(nodeId, NodeEvent.COMPLETE);
        }
        currentResult.addCompletedNode(nodeId);
        currentResult.removePendingNode(nodeId);
        currentResult.removePendingUserTaskNode(nodeId);
    }

    private void failNode(ExecutableWorkflowNode node) {
        String nodeId = node.getNodeId();
        NodeState state = getNodeState(nodeId);
        if (state == NodeState.ACTIVE || state == NodeState.WAITING) {
            fireNode(nodeId, NodeEvent.FAIL);
        } else {
            fireNode(nodeId, NodeEvent.RESET);
            fireNode(nodeId, NodeEvent.START);
            fireNode(nodeId, NodeEvent.FAIL);
        }
    }

    private void emitOutgoing(ExecutableWorkflowNode node, WorkflowToken token,
                              List<ExecutableWorkflowNode> targets) {
        emitOutgoing(node, token, targets, false);
    }

    private void emitOutgoing(ExecutableWorkflowNode node, WorkflowToken token,
                              List<ExecutableWorkflowNode> targets, boolean forceForkFrame) {
        if (targets == null || targets.isEmpty()) {
            return;
        }
        if (targets.size() == 1 && !forceForkFrame) {
            tokenQueue.addLast(token.copyForNode(targets.get(0).getNodeId()));
            return;
        }
        String groupId = "fork@" + node.getNodeId() + "#" + (++forkSequence);
        int branchCount = targets.size();
        for (ExecutableWorkflowNode target : targets) {
            WorkflowToken child = token.copyForNode(target.getNodeId());
            child.pushFork(groupId, branchCount);
            tokenQueue.addLast(child);
        }
    }

    private List<ExecutableWorkflowNode> postNodes(ExecutableWorkflowNode node) {
        return node.getPost() == null ? Collections.<ExecutableWorkflowNode>emptyList() : node.getPost();
    }

    private String nextTokenId() {
        return processId + "-token-" + (++tokenSequence);
    }

    private WorkflowToken removeWaitingToken(String nodeId) {
        for (int i = 0; i < waitingTokens.size(); i++) {
            WorkflowToken token = waitingTokens.get(i);
            if (nodeId.equals(token.getNodeId())) {
                waitingTokens.remove(i);
                return token;
            }
        }
        return null;
    }

    private void finalizeProcessState() {
        if (isFailed()) {
            currentResult.setStatus(STATUS_FAILED);
            saveSnapshotQuietly();
            return;
        }
        if (!waitingTokens.isEmpty()) {
            if (processMachine.getCurrentState() == ProcessState.RUNNING) {
                processMachine.fire(ProcessEvent.SUSPEND, null, false);
            }
            currentResult.setStatus(STATUS_PAUSED);
            saveSnapshotQuietly();
            return;
        }
        if (tokenQueue.isEmpty()) {
            if (!joinArrivalCounts.isEmpty()) {
                failProcess("Join gateway is still waiting for unresolved branches");
                saveSnapshotQuietly();
                return;
            }
            processMachine.fire(ProcessEvent.COMPLETE, null, false);
            currentResult.setStatus(STATUS_COMPLETED);
            currentResult.setCurrentNodeId(null);
            saveSnapshotQuietly();
        } else {
            currentResult.setStatus(STATUS_RUNNING);
        }
    }

    private void ensureProcessRunning() {
        ProcessState state = processMachine.getCurrentState();
        if (state == ProcessState.PAUSED) {
            processMachine.fire(ProcessEvent.RESUME, null, false);
        } else if (state == ProcessState.COMPLETED || state == ProcessState.FAILED) {
            processMachine.fire(ProcessEvent.RESET, null, false);
        }
    }

    private boolean isFailed() {
        return processMachine.getCurrentState() == ProcessState.FAILED
                || STATUS_FAILED.equals(currentResult.getStatus());
    }

    private void failProcess(String message) {
        ProcessState state = processMachine.getCurrentState();
        if (state == ProcessState.PAUSED) {
            processMachine.fire(ProcessEvent.FAIL, null, false);
        } else if (state == ProcessState.RUNNING) {
            processMachine.fire(ProcessEvent.FAIL, null, false);
        } else if (state == ProcessState.COMPLETED) {
            processMachine.fire(ProcessEvent.RESET, null, false);
            processMachine.fire(ProcessEvent.FAIL, null, false);
        }
        currentResult.setStatus(STATUS_FAILED);
        currentResult.setErrorMessage(message);
    }

    // -------- 节点状态机辅助 --------

    private StateMachine<NodeState, NodeEvent, Object> nodeMachine(String nodeId) {
        StateMachine<NodeState, NodeEvent, Object> machine = nodeMachines.get(nodeId);
        if (machine == null) {
            machine = WorkflowExecutionStateMachine.newNodeMachine();
            nodeMachines.put(nodeId, machine);
        }
        return machine;
    }

    private NodeState getNodeState(String nodeId) {
        return nodeMachine(nodeId).getCurrentState();
    }

    private void fireNode(String nodeId, NodeEvent event) {
        StateMachine<NodeState, NodeEvent, Object> machine = nodeMachine(nodeId);
        machine.fire(event, null, false);
        ExecutableWorkflowNode node = nodeMap.get(nodeId);
        if (node != null) {
            node.setStatus(WorkflowExecutionStateMachine.toStatus(machine.getCurrentState()));
        }
    }

    private void forceNodeState(ExecutableWorkflowNode node, NodeState state) {
        StateMachine<NodeState, NodeEvent, Object> machine = WorkflowExecutionStateMachine.newNodeMachine();
        machine.forceState(state);
        nodeMachines.put(node.getNodeId(), machine);
        node.setStatus(WorkflowExecutionStateMachine.toStatus(state));
    }

    // -------- 公共查询 / 变量 --------

    /**
     * 获取当前执行结果。
     */
    public ExecutionResult getCurrentResult() {
        return currentResult;
    }

    /**
     * 获取待处理的用户任务节点列表。
     */
    public List<String> getPendingUserTasks() {
        return currentResult.getPendingUserTaskNodes();
    }

    /**
     * 获取当前等待恢复的 token 数量（含并行等待用户任务）。
     */
    public int getWaitingTokenCount() {
        return waitingTokens == null ? 0 : waitingTokens.size();
    }

    /**
     * 设置运行时变量。
     */
    public void setVariable(String key, Object value) {
        variables.put(key, value);
        if (currentResult.getVariables() != null) {
            currentResult.getVariables().put(key, value);
        }
    }

    /**
     * 获取运行时变量。
     */
    public Object getVariable(String key) {
        return variables.get(key);
    }

    /**
     * 获取所有运行时变量副本。
     */
    public Map<String, Object> getVariables() {
        return new HashMap<>(variables);
    }

    /**
     * 设置最大状态转移步数，防止环路导致无限执行。
     */
    public void setMaxTransitions(int maxTransitions) {
        if (maxTransitions <= 0) {
            throw new IllegalArgumentException("maxTransitions must be positive");
        }
        this.maxTransitions = maxTransitions;
    }

    public int getMaxTransitions() {
        return maxTransitions;
    }

    // -------- Persistence Plugin Methods --------

    public void setPersistencePlugin(WorkflowPersistencePlugin plugin) {
        this.persistencePlugin = plugin;
    }

    /**
     * 保存当前流程状态快照。未设置持久化插件时不做任何事。
     */
    public void saveSnapshot() {
        if (persistencePlugin == null) {
            return;
        }
        WorkflowSnapshot snapshot = buildSnapshot();
        persistencePlugin.save(snapshot);
    }

    private void saveSnapshotQuietly() {
        if (persistencePlugin != null) {
            saveSnapshot();
        }
    }

    /**
     * 从快照恢复流程状态，包括节点状态、变量、等待 token 与流程状态机状态。
     *
     * @param processId the process ID to restore
     */
    public void restoreFromSnapshot(String processId) {
        if (persistencePlugin == null) {
            throw new IllegalStateException("Persistence plugin is not set");
        }
        WorkflowSnapshot snapshot = persistencePlugin.load(processId);
        if (snapshot == null) {
            throw new IllegalArgumentException("No snapshot found for process: " + processId);
        }

        this.processId = snapshot.getProcessId();
        this.variables = new HashMap<>();
        if (snapshot.getVariables() != null) {
            this.variables.putAll(snapshot.getVariables());
        }

        if (snapshot.getWorkflowConfigurationJson() != null) {
            try {
                this.configuration = JsonUtil.fromJson(snapshot.getWorkflowConfigurationJson(), WorkflowConfiguration.class);
            } catch (Exception e) {
                throw new RuntimeException("Failed to deserialize workflow configuration for process: " + processId, e);
            }
        }

        this.nodeMap.clear();
        this.nodeMachines.clear();
        this.tokenQueue = new ArrayDeque<>();
        this.waitingTokens = new ArrayList<>();
        this.joinArrivalCounts = new HashMap<>();
        if (snapshot.getJoinArrivalCounts() != null) {
            this.joinArrivalCounts.putAll(snapshot.getJoinArrivalCounts());
        }
        this.transitionCount = 0;
        this.forkSequence = snapshot.getForkSequence() == null ? 0 : snapshot.getForkSequence();
        buildNodeMap();
        wireConnections();
        initializeCountDownLatches();

        if (snapshot.getCompletedNodes() != null) {
            for (String nodeId : snapshot.getCompletedNodes()) {
                ExecutableWorkflowNode node = nodeMap.get(nodeId);
                if (node != null) {
                    forceNodeState(node, NodeState.COMPLETED);
                }
            }
        }
        if (snapshot.getPendingUserTaskNodes() != null) {
            for (String nodeId : snapshot.getPendingUserTaskNodes()) {
                ExecutableWorkflowNode node = nodeMap.get(nodeId);
                if (node != null && getNodeState(nodeId) != NodeState.COMPLETED) {
                    forceNodeState(node, NodeState.WAITING);
                }
            }
        }

        if (snapshot.getActiveTokens() != null) {
            for (WorkflowToken token : snapshot.getActiveTokens()) {
                if (token == null || token.getNodeId() == null) {
                    continue;
                }
                ExecutableWorkflowNode node = nodeMap.get(token.getNodeId());
                if (node == null) {
                    continue;
                }
                NodeState state = getNodeState(node.getNodeId());
                if (state == NodeState.WAITING) {
                    waitingTokens.add(token);
                } else if (state == NodeState.PREPARED) {
                    if (snapshot.getPendingUserTaskNodes() != null
                            && snapshot.getPendingUserTaskNodes().contains(token.getNodeId())) {
                        forceNodeState(node, NodeState.WAITING);
                        waitingTokens.add(token);
                    } else {
                        tokenQueue.addLast(token);
                    }
                } else {
                    tokenQueue.addLast(token);
                }
            }
        } else if (snapshot.getPendingUserTaskNodes() != null) {
            for (String nodeId : snapshot.getPendingUserTaskNodes()) {
                if (nodeMap.containsKey(nodeId)) {
                    waitingTokens.add(new WorkflowToken(nextTokenId(), nodeId));
                }
            }
        }

        this.currentResult = new ExecutionResult();
        this.currentResult.setProcessId(snapshot.getProcessId());
        this.currentResult.setStatus(snapshot.getStatus());
        this.currentResult.setCurrentNodeId(snapshot.getCurrentNodeId());
        this.currentResult.setErrorMessage(snapshot.getErrorMessage());
        this.currentResult.setCompletedNodes(new ArrayList<>());
        this.currentResult.setPendingNodes(new ArrayList<>());
        this.currentResult.setPendingUserTaskNodes(new ArrayList<>());
        if (snapshot.getCompletedNodes() != null) {
            this.currentResult.getCompletedNodes().addAll(snapshot.getCompletedNodes());
        }
        if (snapshot.getPendingNodes() != null) {
            this.currentResult.getPendingNodes().addAll(snapshot.getPendingNodes());
        }
        if (snapshot.getPendingUserTaskNodes() != null) {
            this.currentResult.getPendingUserTaskNodes().addAll(snapshot.getPendingUserTaskNodes());
        }
        this.currentResult.setVariables(new HashMap<>(variables));

        this.processMachine = WorkflowExecutionStateMachine.newProcessMachine();
        this.processMachine.forceState(WorkflowExecutionStateMachine.fromStatus(snapshot.getStatus()));
    }

    private WorkflowSnapshot buildSnapshot() {
        WorkflowSnapshot snapshot = new WorkflowSnapshot();
        snapshot.setProcessId(processId);
        snapshot.setStatus(currentResult.getStatus());
        snapshot.setCompletedNodes(new ArrayList<>(currentResult.getCompletedNodes()));
        snapshot.setPendingNodes(new ArrayList<>(currentResult.getPendingNodes()));
        snapshot.setPendingUserTaskNodes(new ArrayList<>(currentResult.getPendingUserTaskNodes()));
        snapshot.setVariables(new HashMap<>(variables));
        snapshot.setCurrentNodeId(currentResult.getCurrentNodeId());
        snapshot.setErrorMessage(currentResult.getErrorMessage());
        List<WorkflowToken> activeTokens = new ArrayList<>();
        if (waitingTokens != null) {
            activeTokens.addAll(waitingTokens);
        }
        if (tokenQueue != null) {
            activeTokens.addAll(tokenQueue);
        }
        snapshot.setActiveTokens(activeTokens);
        snapshot.setJoinArrivalCounts(new HashMap<>(joinArrivalCounts));
        snapshot.setForkSequence(forkSequence);
        snapshot.setLastUpdatedTime(System.currentTimeMillis());

        if (configuration != null) {
            try {
                snapshot.setWorkflowConfigurationJson(JsonUtil.toJson(configuration));
            } catch (Exception e) {
                throw new RuntimeException("Failed to serialize workflow configuration for process: " + processId, e);
            }
        }
        return snapshot;
    }

    // -------- Getters --------

    public WorkflowConfiguration getConfiguration() {
        return configuration;
    }

    public Map<String, ExecutableWorkflowNode> getNodeMap() {
        return nodeMap;
    }

    public String getProcessId() {
        return processId;
    }
}
