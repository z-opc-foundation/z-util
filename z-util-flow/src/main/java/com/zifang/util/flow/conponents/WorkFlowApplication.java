package com.zifang.util.flow.conponents;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;


import com.zifang.util.flow.config.WorkflowConfiguration;
import com.zifang.util.flow.config.WorkflowNode;







/**
 * 工作流应用入口类。
 * <p>
 * 整个处理流的应用，负责创建和管理工作流上下文。
 * 提供工作流上下文的创建、节点管理（增删改）、执行控制等功能。
 * <p>
 * 主要功能：
 * <ul>
 *   <li>创建工作流上下文</li>
 *   <li>管理工作流节点（增加、删除、修改）</li>
 *   <li>控制工作流执行（暂停、恢复、状态查询）</li>
 *   <li>获取工作流上下文</li>
 * </ul>
 *
 * @see WorkFlowApplicationContext
 * @see com.zifang.util.flow.WorkflowConfiguration
 */
public class WorkFlowApplication {

    /**
     * HashMap<>方法。
     *
     * @return static Map<Integer, WorkFlowApplicationContext> workFlowContextMap = new类型返回值
     */
    public static Map<Integer, WorkFlowApplicationContext> workFlowContextMap = new HashMap<>();

    /**
     * Executors.newFixedThreadPool方法。
     * * @param 100 Object类型参数
     *
     * @return static ExecutorService threadPool =类型返回值
     */
    public static ExecutorService threadPool = Executors.newFixedThreadPool(100);

    /**
     * AtomicInteger方法。
     * * @param 0 Object类型参数
     *
     * @return static AtomicInteger workflowContextId = new类型返回值
     */
    public static AtomicInteger workflowContextId = new AtomicInteger(0);

    /**
     * 通过一个workflowConfiguration 主动创造一个workflow的上下文
     * <p>
     * return WorkFlowApplicationContextId
     */
    public synchronized Integer createWorkflowContext(WorkflowConfiguration workflowConfiguration) {

        //更新得到最新的Id值
        Integer currentWorkflowContextId = workflowContextId.incrementAndGet();

        //新建一个上下文
        WorkFlowApplicationContext workFlowApplicationContext = new WorkFlowApplicationContext();
        workFlowApplicationContext.setWorkFlowApplicationContextId(currentWorkflowContextId);

        //元数据赋值标识号
        workflowConfiguration.getConfigurations().setWorkflowConfigurationId(currentWorkflowContextId);

        //初始化上下文
        workFlowApplicationContext.initialByWorkflowConfigurationInstance(workflowConfiguration);

        //上下文进入内存缓存
        workFlowContextMap.put(currentWorkflowContextId, workFlowApplicationContext);

        //返回上下文id
        return currentWorkflowContextId;
    }

    /**
     * 增加一个游离节点
     * <p>
     * 参数需要提供全量
     */
    public synchronized Boolean addSimpleWorkflowNode(Integer workFlowApplicationContextId, WorkflowNode workflowNode) {

        //从共享上下文池内得到缓存
        WorkFlowApplicationContext workFlowApplicationContext = workFlowContextMap.get(workFlowApplicationContextId);
        if (workFlowApplicationContext == null || workflowNode == null) {
            return false;
        }

        //如果workflowNode传入已经有nodeId的情况下，就沿用，但必须校验与已有节点不冲突
        if (workflowNode.getNodeId() != null) {
            for (WorkflowNode existing : workFlowApplicationContext.getWorkflowConfiguration().getWorkflowNodeList()) {
                if (workflowNode.getNodeId().equals(existing.getNodeId())) {
                    throw new IllegalArgumentException("节点ID冲突: " + workflowNode.getNodeId());
                }
            }
        }
        String nodeId = workflowNode.getNodeId() == null ? workFlowApplicationContext.produceNodeId() : workflowNode.getNodeId();

        //上下文自行分配nodeID
        workflowNode.setNodeId(nodeId);

        //上下文的 元配置信息内部增加 节点信息
        workFlowApplicationContext.getWorkflowConfiguration().getWorkflowNodeList().add(workflowNode);

        //通过上下文内的更新方法，更新源信息
        workFlowApplicationContext.refreshWorkflowConfiguration();

        //根据更新了的元信息，更新整个可执行workflow
        workFlowApplicationContext.refreshExecutableNodeByWorkflowConfiguration();

        return true;
    }

    /**
     * removeWorkflownNode方法。
     * * @param workFlowApplicationContextId int类型参数
     *
     * @param nodeId String类型参数
     * @return synchronized Boolean类型返回值
     */
    public synchronized Boolean removeWorkflownNode(Integer workFlowApplicationContextId, String nodeId) {
        //从共享上下文池内得到缓存
        WorkFlowApplicationContext workFlowApplicationContext = workFlowContextMap.get(workFlowApplicationContextId);
        if (workFlowApplicationContext == null || nodeId == null) {
            return false;
        }

        //挑选出将要被移除的nodeId
        WorkflowNode workflowNodePrepareToRemove = null;
        for (WorkflowNode workflowNode : workFlowApplicationContext.getWorkflowConfiguration().getWorkflowNodeList()) {
            if (nodeId.equals(workflowNode.getNodeId())) {
                workflowNodePrepareToRemove = workflowNode;
                break;
            }
        }
        if (workflowNodePrepareToRemove == null) {
            return false;
        }

        //清理这个Id相关的连接信息
        if (workflowNodePrepareToRemove.getConnector() != null) {
            List<String> preList = workflowNodePrepareToRemove.getConnector().getPre();
            if (preList != null) {
                for (String preNodeId : preList) {
                    WorkflowNode preNode = workFlowApplicationContext.getWorkflowNodeMap().get(preNodeId);
                    if (preNode != null && preNode.getConnector() != null && preNode.getConnector().getPost() != null) {
                        preNode.getConnector().getPost().remove(nodeId);
                    }
                }
            }
            List<String> postList = workflowNodePrepareToRemove.getConnector().getPost();
            if (postList != null) {
                for (String postNodeId : postList) {
                    WorkflowNode postNode = workFlowApplicationContext.getWorkflowNodeMap().get(postNodeId);
                    if (postNode != null && postNode.getConnector() != null && postNode.getConnector().getPre() != null) {
                        postNode.getConnector().getPre().remove(nodeId);
                    }
                }
            }
        }

        //删除这个节点
        workFlowApplicationContext.getWorkflowConfiguration().getWorkflowNodeList().remove(workflowNodePrepareToRemove);

        //通过上下文内的更新方法，更新源信息
        workFlowApplicationContext.refreshWorkflowConfiguration();

        //根据更新了的元信息，更新整个可执行workflow
        workFlowApplicationContext.refreshExecutableNodeByWorkflowConfiguration();

        return true;
    }

    /**
     * 更新某一个节点的配置 配置包含 执行单元，执行单元所需参数，上下游连接情况
     */
    public synchronized Boolean modifyWorkflowNodeConfiguration(Integer workFlowApplicationContextId, WorkflowNode workflowNode) {
        if (workflowNode == null || workflowNode.getNodeId() == null) {
            return false;
        }
        //从共享上下文池内得到缓存
        WorkFlowApplicationContext workFlowApplicationContext = workFlowContextMap.get(workFlowApplicationContextId);
        if (workFlowApplicationContext == null) {
            return false;
        }
        if (!workFlowApplicationContext.containsWorkflowNode(workflowNode.getNodeId())) {
            return false;
        }

        workFlowApplicationContext.replaceWorkflowNode(workflowNode);

        //通过上下文内的更新方法，更新源信息
        workFlowApplicationContext.refreshWorkflowConfiguration();

        //根据更新了的元信息，更新整个可执行workflow
        workFlowApplicationContext.refreshExecutableNodeByWorkflowConfiguration();

        return true;
    }


    /**
     * 重置某个节点的状态，连带的所有的后续的节点全部回滚到初始状态
     */
    public synchronized Boolean resetWorkflowNode(Integer workFlowApplicationContextId, String nodeId) {
        WorkFlowApplicationContext context = workFlowContextMap.get(workFlowApplicationContextId);
        if (context == null) {
            return false;
        }
        return context.resetNodeAndDownstream(nodeId);
    }

    /**
     * 重置所有上下文内所有节点的状态。
     */
    public synchronized Boolean resetWorkflowNode() {
        if (workFlowContextMap.isEmpty()) {
            return false;
        }
        boolean allReset = true;
        for (WorkFlowApplicationContext context : workFlowContextMap.values()) {
            allReset &= context.resetAllNodes();
        }
        return allReset;
    }

    /***
     * 单步执行，执行到指定位置的node,中止
     * */
    public synchronized Boolean startReferTo(Integer workFlowApplicationContextId, String nodeId) {
        WorkFlowApplicationContext context = workFlowContextMap.get(workFlowApplicationContextId);
        if (context == null) {
            return false;
        }
        try {
            String resultStatus = context.startReferTo(nodeId).getStatus();
            return !"FAILED".equals(resultStatus);
        } catch (IllegalArgumentException e) {
            throw e;
        }
    }

    /**
     * 所有上下文执行到底（或到等待点），返回是否全部未失败。
     */
    public synchronized Boolean startReferTo() {
        if (workFlowContextMap.isEmpty()) {
            return false;
        }
        boolean allOk = true;
        for (WorkFlowApplicationContext context : workFlowContextMap.values()) {
            try {
                allOk &= !"FAILED".equals(context.startReferTo(null).getStatus());
            } catch (RuntimeException e) {
                allOk = false;
            }
        }
        return allOk;
    }

    /**
     * 强制这个上下文暂停，并返回状态
     */
    public synchronized Boolean forcePause(Integer workFlowApplicationContextId) {
        WorkFlowApplicationContext context = workFlowContextMap.get(workFlowApplicationContextId);
        if (context == null) {
            return false;
        }
        return context.forcePause();
    }

    /**
     * 强制暂停所有上下文。
     */
    public synchronized Boolean forcePause() {
        if (workFlowContextMap.isEmpty()) {
            return false;
        }
        boolean allPaused = true;
        for (WorkFlowApplicationContext context : workFlowContextMap.values()) {
            allPaused &= context.forcePause();
        }
        return allPaused;
    }

    /**
     * 再重新启动这个 工作流的上下文
     */
    public synchronized Boolean resume(Integer workFlowApplicationContextId) {
        WorkFlowApplicationContext context = workFlowContextMap.get(workFlowApplicationContextId);
        if (context == null) {
            return false;
        }
        return context.resume();
    }

    /**
     * 恢复所有上下文。
     */
    public synchronized Boolean resume() {
        if (workFlowContextMap.isEmpty()) {
            return false;
        }
        boolean allResumed = true;
        for (WorkFlowApplicationContext context : workFlowContextMap.values()) {
            allResumed &= context.resume();
        }
        return allResumed;
    }

    /**
     * 所有的上下文的状态情况：存在至少一个上下文且全部未处于 FAILED 时返回 true。
     */
    public Boolean status() {
        if (workFlowContextMap.isEmpty()) {
            return false;
        }
        for (WorkFlowApplicationContext context : workFlowContextMap.values()) {
            if ("FAILED".equals(context.getStatus())) {
                return false;
            }
        }
        return true;
    }

    /**
     * 获取指定上下文的真实状态字符串，上下文不存在时返回 null。
     */
    public String status(Integer workFlowApplicationContextId) {
        WorkFlowApplicationContext context = workFlowContextMap.get(workFlowApplicationContextId);
        return context == null ? null : context.getStatus();
    }

    /**
     * 获取所有上下文的状态映射（contextId -> status）。
     */
    public Map<Integer, String> statusMap() {
        Map<Integer, String> statusMap = new HashMap<>();
        for (Map.Entry<Integer, WorkFlowApplicationContext> entry : workFlowContextMap.entrySet()) {
            statusMap.put(entry.getKey(), entry.getValue().getStatus());
        }
        return statusMap;
    }

    /**
     * 根据workflowContextId 得到对应的 WorkFlowApplicationContext
     */
    public WorkFlowApplicationContext getWorkFlowApplicationContext(Integer workflowContextId) {
        return workFlowContextMap.get(workflowContextId);
    }


}
