package com.zifang.util.flow.engine.runtime;

import com.zifang.util.core.state.StateMachine;
import com.zifang.util.core.state.StateMachineFactory;
import com.zifang.util.flow.config.NodeLifeCycle;

/**
 * 工作流运行期的显式状态机定义。
 * <p>
 * 把原先散落在执行代码里的字符串状态赋值收口成两张状态机：
 * <ul>
 *   <li>流程状态机：RUNNING / PAUSED / COMPLETED / FAILED</li>
 *   <li>节点状态机：prepared / started / waiting / executed / failed / skipped</li>
 * </ul>
 *
 * @see StateMachine
 */
public final class WorkflowExecutionStateMachine {

    private WorkflowExecutionStateMachine() {
    }

    public enum ProcessState {
        RUNNING, PAUSED, COMPLETED, FAILED
    }

    public enum ProcessEvent {
        SUSPEND, RESUME, COMPLETE, FAIL, RESET
    }

    public enum NodeState {
        PREPARED, ACTIVE, WAITING, COMPLETED, FAILED, SKIPPED
    }

    public enum NodeEvent {
        START, WAIT, RESUME, COMPLETE, FAIL, SKIP, RESET
    }

    private static final StateMachineFactory<ProcessState, ProcessEvent, Object> PROCESS_FACTORY =
            StateMachine.<ProcessState, ProcessEvent, Object>builder()
                    .initial(ProcessState.RUNNING)
                    .from(ProcessState.RUNNING).on(ProcessEvent.SUSPEND).to(ProcessState.PAUSED)
                    .from(ProcessState.RUNNING).on(ProcessEvent.COMPLETE).to(ProcessState.COMPLETED)
                    .from(ProcessState.RUNNING).on(ProcessEvent.FAIL).to(ProcessState.FAILED)
                    .from(ProcessState.PAUSED).on(ProcessEvent.RESUME).to(ProcessState.RUNNING)
                    .from(ProcessState.PAUSED).on(ProcessEvent.COMPLETE).to(ProcessState.COMPLETED)
                    .from(ProcessState.PAUSED).on(ProcessEvent.FAIL).to(ProcessState.FAILED)
                    .from(ProcessState.COMPLETED).on(ProcessEvent.RESET).to(ProcessState.RUNNING)
                    .from(ProcessState.FAILED).on(ProcessEvent.RESET).to(ProcessState.RUNNING)
                    .buildFactory();

    private static final StateMachineFactory<NodeState, NodeEvent, Object> NODE_FACTORY =
            StateMachine.<NodeState, NodeEvent, Object>builder()
                    .initial(NodeState.PREPARED)
                    .from(NodeState.PREPARED).on(NodeEvent.START).to(NodeState.ACTIVE)
                    .from(NodeState.PREPARED).on(NodeEvent.SKIP).to(NodeState.SKIPPED)
                    .from(NodeState.ACTIVE).on(NodeEvent.WAIT).to(NodeState.WAITING)
                    .from(NodeState.ACTIVE).on(NodeEvent.COMPLETE).to(NodeState.COMPLETED)
                    .from(NodeState.ACTIVE).on(NodeEvent.FAIL).to(NodeState.FAILED)
                    .from(NodeState.ACTIVE).on(NodeEvent.SKIP).to(NodeState.SKIPPED)
                    .from(NodeState.ACTIVE).on(NodeEvent.RESET).to(NodeState.PREPARED)
                    .from(NodeState.WAITING).on(NodeEvent.RESUME).to(NodeState.ACTIVE)
                    .from(NodeState.WAITING).on(NodeEvent.COMPLETE).to(NodeState.COMPLETED)
                    .from(NodeState.WAITING).on(NodeEvent.FAIL).to(NodeState.FAILED)
                    .from(NodeState.WAITING).on(NodeEvent.SKIP).to(NodeState.SKIPPED)
                    .from(NodeState.WAITING).on(NodeEvent.RESET).to(NodeState.PREPARED)
                    .from(NodeState.COMPLETED).on(NodeEvent.RESET).to(NodeState.PREPARED)
                    .from(NodeState.FAILED).on(NodeEvent.RESET).to(NodeState.PREPARED)
                    .from(NodeState.SKIPPED).on(NodeEvent.RESET).to(NodeState.PREPARED)
                    .buildFactory();

    public static StateMachine<ProcessState, ProcessEvent, Object> newProcessMachine() {
        return PROCESS_FACTORY.create();
    }

    public static StateMachine<NodeState, NodeEvent, Object> newNodeMachine() {
        return NODE_FACTORY.create();
    }

    public static String toStatus(ProcessState state) {
        return state == null ? null : state.name();
    }

    public static ProcessState fromStatus(String status) {
        if (status == null) {
            return ProcessState.RUNNING;
        }
        for (ProcessState state : ProcessState.values()) {
            if (state.name().equalsIgnoreCase(status)) {
                return state;
            }
        }
        throw new IllegalArgumentException("Unknown process status: " + status);
    }

    public static String toStatus(NodeState state) {
        if (state == null) {
            return null;
        }
        switch (state) {
            case PREPARED:
                return NodeLifeCycle.PREPARED;
            case ACTIVE:
                return NodeLifeCycle.STARTED;
            case WAITING:
                return NodeLifeCycle.WAITING;
            case COMPLETED:
                return NodeLifeCycle.EXECUTED;
            case FAILED:
                return NodeLifeCycle.FAILED;
            case SKIPPED:
                return NodeLifeCycle.SKIPPED;
            default:
                throw new IllegalStateException("Unknown node state: " + state);
        }
    }

    public static NodeState fromNodeStatus(String status) {
        if (status == null) {
            return NodeState.PREPARED;
        }
        for (NodeState state : NodeState.values()) {
            if (toStatus(state).equalsIgnoreCase(status)) {
                return state;
            }
        }
        throw new IllegalArgumentException("Unknown node status: " + status);
    }
}
