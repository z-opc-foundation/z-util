package com.zifang.util.wf.kernel.engine.runtime;

import com.zifang.util.core.state.StateMachine;
import com.zifang.util.core.state.StateMachineException;
import com.zifang.util.wf.kernel.config.NodeLifeCycle;
import com.zifang.util.wf.kernel.engine.runtime.WorkflowExecutionStateMachine.NodeEvent;
import com.zifang.util.wf.kernel.engine.runtime.WorkflowExecutionStateMachine.NodeState;
import com.zifang.util.wf.kernel.engine.runtime.WorkflowExecutionStateMachine.ProcessEvent;
import com.zifang.util.wf.kernel.engine.runtime.WorkflowExecutionStateMachine.ProcessState;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class WorkflowExecutionStateMachineTest {

    @Test
    public void processStateMachineSupportsPauseAndResumeLifecycle() {
        StateMachine<ProcessState, ProcessEvent, Object> machine =
                WorkflowExecutionStateMachine.newProcessMachine();
        assertEquals(ProcessState.RUNNING, machine.getCurrentState());

        machine.fire(ProcessEvent.SUSPEND, null);
        assertEquals(ProcessState.PAUSED, machine.getCurrentState());

        machine.fire(ProcessEvent.RESUME, null);
        assertEquals(ProcessState.RUNNING, machine.getCurrentState());

        machine.fire(ProcessEvent.COMPLETE, null);
        assertEquals(ProcessState.COMPLETED, machine.getCurrentState());

        machine.fire(ProcessEvent.RESET, null);
        assertEquals(ProcessState.RUNNING, machine.getCurrentState());

        machine.fire(ProcessEvent.FAIL, null);
        assertEquals(ProcessState.FAILED, machine.getCurrentState());
    }

    @Test(expected = StateMachineException.class)
    public void processStateMachineRejectsInvalidTransition() {
        StateMachine<ProcessState, ProcessEvent, Object> machine =
                WorkflowExecutionStateMachine.newProcessMachine();
        machine.fire(ProcessEvent.SUSPEND, null);
        machine.fire(ProcessEvent.SUSPEND, null);
    }

    @Test
    public void nodeStateMachineSupportsWaitAndResume() {
        StateMachine<NodeState, NodeEvent, Object> machine =
                WorkflowExecutionStateMachine.newNodeMachine();
        assertEquals(NodeState.PREPARED, machine.getCurrentState());

        machine.fire(NodeEvent.START, null);
        machine.fire(NodeEvent.WAIT, null);
        assertEquals(NodeState.WAITING, machine.getCurrentState());
        assertEquals(NodeLifeCycle.WAITING, WorkflowExecutionStateMachine.toStatus(NodeState.WAITING));

        machine.fire(NodeEvent.RESUME, null);
        machine.fire(NodeEvent.COMPLETE, null);
        assertEquals(NodeState.COMPLETED, machine.getCurrentState());
        assertEquals(NodeLifeCycle.EXECUTED, WorkflowExecutionStateMachine.toStatus(NodeState.COMPLETED));

        machine.fire(NodeEvent.RESET, null);
        assertEquals(NodeState.PREPARED, machine.getCurrentState());
    }

    @Test
    public void statusRoundTripCoversAllNodeStates() {
        for (NodeState state : NodeState.values()) {
            String status = WorkflowExecutionStateMachine.toStatus(state);
            assertEquals(state, WorkflowExecutionStateMachine.fromNodeStatus(status));
        }
        for (ProcessState state : ProcessState.values()) {
            String status = WorkflowExecutionStateMachine.toStatus(state);
            assertEquals(state, WorkflowExecutionStateMachine.fromStatus(status));
        }
    }
}
