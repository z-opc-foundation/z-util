package com.zifang.util.wf.kernel.engine.runtime;

import java.util.ArrayList;
import java.util.List;

/**
 * 流程执行 token：表示一条活动执行路径当前所在的节点。
 * <p>
 * 并行/包容网关分叉时在 token 上压入 {@link ForkFrame}，汇合网关据此判断
 * 本轮分叉的所有分支是否都已到达，避免用 CountDownLatch 去猜前置节点是否执行完。
 */
public class WorkflowToken {

    private String tokenId;
    private String nodeId;
    private List<ForkFrame> forks = new ArrayList<>();

    public WorkflowToken() {
    }

    public WorkflowToken(String tokenId, String nodeId) {
        this.tokenId = tokenId;
        this.nodeId = nodeId;
    }

    public WorkflowToken copyForNode(String nextNodeId) {
        WorkflowToken copy = new WorkflowToken(tokenId, nextNodeId);
        for (ForkFrame frame : forks) {
            copy.forks.add(frame.copy());
        }
        return copy;
    }

    public String getTokenId() {
        return tokenId;
    }

    public void setTokenId(String tokenId) {
        this.tokenId = tokenId;
    }

    public String getNodeId() {
        return nodeId;
    }

    public void setNodeId(String nodeId) {
        this.nodeId = nodeId;
    }

    public List<ForkFrame> getForks() {
        if (forks == null) {
            forks = new ArrayList<>();
        }
        return forks;
    }

    public void setForks(List<ForkFrame> forks) {
        this.forks = forks == null ? new ArrayList<>() : forks;
    }

    public void pushFork(String groupId, int branchCount) {
        getForks().add(new ForkFrame(groupId, branchCount));
    }

    public ForkFrame peekFork() {
        List<ForkFrame> frames = getForks();
        return frames.isEmpty() ? null : frames.get(frames.size() - 1);
    }

    public void popFork() {
        List<ForkFrame> frames = getForks();
        if (!frames.isEmpty()) {
            frames.remove(frames.size() - 1);
        }
    }

    @Override
    public String toString() {
        return "WorkflowToken{tokenId='" + tokenId + "', nodeId='" + nodeId + "', forks=" + forks + '}';
    }

    /**
     * 分叉帧：groupId 标识一次分叉，branchCount 是该次分叉放出的分支数。
     */
    public static class ForkFrame {
        private String groupId;
        private int branchCount;

        public ForkFrame() {
        }

        public ForkFrame(String groupId, int branchCount) {
            this.groupId = groupId;
            this.branchCount = branchCount;
        }

        public ForkFrame copy() {
            return new ForkFrame(groupId, branchCount);
        }

        public String getGroupId() {
            return groupId;
        }

        public void setGroupId(String groupId) {
            this.groupId = groupId;
        }

        public int getBranchCount() {
            return branchCount;
        }

        public void setBranchCount(int branchCount) {
            this.branchCount = branchCount;
        }

        @Override
        public String toString() {
            return "ForkFrame{groupId='" + groupId + "', branchCount=" + branchCount + '}';
        }
    }
}
