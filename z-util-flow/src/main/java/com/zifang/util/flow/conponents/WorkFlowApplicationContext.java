package com.zifang.util.flow.conponents;
import com.zifang.util.core.io.file.FileContentUtil;
import com.zifang.util.json.JsonUtil;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;




import com.zifang.util.flow.bpmn.BpmnDiagram;
import com.zifang.util.flow.bpmn.BpmnModelConverter;
import com.zifang.util.flow.bpmn.BpmnXmlParser;
import com.zifang.util.flow.config.CacheEngine;
import com.zifang.util.flow.config.Connector;
import com.zifang.util.flow.config.Engine;
import com.zifang.util.flow.config.ExecutableWorkflowNode;
import com.zifang.util.flow.config.WorkflowConfiguration;
import com.zifang.util.flow.config.WorkflowNode;
import com.zifang.util.flow.engine.interfaces.AbstractEngine;
import com.zifang.util.flow.engine.interfaces.AbstractEngineService;
import com.zifang.util.flow.engine.interfaces.EngineFactory;
import com.zifang.util.flow.engine.runtime.ExecutionResult;
import com.zifang.util.flow.engine.runtime.WorkflowRuntimeEngine;





import java.util.*;



/**
 * 工作流应用上下文。
 * <p>
 * 每个工作流的上下文，是工作引擎的工作子单元。
 * 工作引擎只负责发布命令，调度资源，调度任务相关功能。
 * <p>
 * 主要职责：
 * <ul>
 *   <li>管理工作流配置和节点</li>
 *   <li>初始化执行引擎和缓存引擎</li>
 *   <li>转换和连接工作流节点</li>
 *   <li>生成可执行任务</li>
 *   <li>支持从BPMN XML加载工作流配置</li>
 * </ul>
 *
 * @see WorkFlowApplication
 * @see com.zifang.util.flow.WorkflowConfiguration
 * @see com.zifang.util.flow.ExecutableWorkflowNode
 */
public class WorkFlowApplicationContext {

    private static final Logger log = LoggerFactory.getLogger(WorkFlowApplicationContext.class);
    /**
     * Random方法。
     * * @param System.currentTimeMillis( Object类型参数
     *
     * @return static Random random = new类型返回值
     */
    public static Random random = new Random(System.currentTimeMillis());
    private volatile AtomicInteger nodeId = new AtomicInteger(0);
    private Integer workFlowApplicationContextId;

    //执行引擎
    private AbstractEngine abstractEngine;

    //存储元配置节点信息映射表
    private Map<String, WorkflowNode> workflowNodeMap;

    //存储所有的执行节点
    private List<ExecutableWorkflowNode> executableWorkNodes = new ArrayList<>();

    //存储所有的执行单元，id:执行单元
    private Map<String, ExecutableWorkflowNode> executableWorkNodeIdMap = new LinkedHashMap<>();

    //工作流的配置文件地址
    private String filePath;

    //执行单元
    private Task task = new Task();

    //当前的配置信息,最重要的核心元配置，所有的与执行节点相关的信息全部包裹在执行单元内
    private WorkflowConfiguration workflowConfiguration;

    //缓存引擎配置（缺省使用本地内存实现）
    private CacheEngine cacheEngine;

    //上下文级本地缓存存储，供内存缓存引擎/节点缓存读写
    private final Map<String, Object> cacheStore =
            java.util.Collections.synchronizedMap(new LinkedHashMap<>());

    //运行期状态机引擎，驱动执行/暂停/恢复/状态查询
    private volatile WorkflowRuntimeEngine runtimeEngine;

    //上下文当前的运行状态
    private volatile String status = "INITIALIZED";

    /**
     * WorkFlowApplicationContext方法。
     */
    public WorkFlowApplicationContext() {
    }

    /**
     * WorkFlowApplicationContext方法。
     * * @param filePath String类型参数
     */
    public WorkFlowApplicationContext(String filePath) {
        this.filePath = filePath;
        initial();
    }

    // -------- Getter and Setter --------

    /**
     * getNodeId方法。
     *
     * @return AtomicInteger类型返回值
     */
    public AtomicInteger getNodeId() {
        return nodeId;
    }

    /**
     * setNodeId方法。
     * * @param nodeId AtomicInteger类型参数
     */
    public void setNodeId(AtomicInteger nodeId) {
        this.nodeId = nodeId;
    }

    /**
     * getWorkFlowApplicationContextId方法。
     *
     * @return int类型返回值
     */
    public Integer getWorkFlowApplicationContextId() {
        return workFlowApplicationContextId;
    }

    /**
     * setWorkFlowApplicationContextId方法。
     * * @param workFlowApplicationContextId int类型参数
     */
    public void setWorkFlowApplicationContextId(Integer workFlowApplicationContextId) {
        this.workFlowApplicationContextId = workFlowApplicationContextId;
    }

    /**
     * getAbstractEngine方法。
     *
     * @return AbstractEngine类型返回值
     */
    public AbstractEngine getAbstractEngine() {
        return abstractEngine;
    }

    /**
     * setAbstractEngine方法。
     * * @param abstractEngine AbstractEngine类型参数
     */
    public void setAbstractEngine(AbstractEngine abstractEngine) {
        this.abstractEngine = abstractEngine;
    }

    /**
     * getWorkflowNodeMap方法。
     *
     * @return Map<String, WorkflowNode>类型返回值
     */
    public Map<String, WorkflowNode> getWorkflowNodeMap() {
        return workflowNodeMap;
    }

    /**
     * setWorkflowNodeMap方法。
     * * @param workflowNodeMap MapString,类型参数
     */
    public void setWorkflowNodeMap(Map<String, WorkflowNode> workflowNodeMap) {
        this.workflowNodeMap = workflowNodeMap;
    }

    /**
     * getExecutableWorkNodes方法。
     *
     * @return List<ExecutableWorkflowNode>类型返回值
     */
    public List<ExecutableWorkflowNode> getExecutableWorkNodes() {
        return executableWorkNodes;
    }

    /**
     * setExecutableWorkNodes方法。
     * * @param executableWorkNodes ListExecutableWorkflowNode类型参数
     */
    public void setExecutableWorkNodes(List<ExecutableWorkflowNode> executableWorkNodes) {
        this.executableWorkNodes = executableWorkNodes;
    }

    /**
     * getExecutableWorkNodeIdMap方法。
     *
     * @return Map<String, ExecutableWorkflowNode>类型返回值
     */
    public Map<String, ExecutableWorkflowNode> getExecutableWorkNodeIdMap() {
        return executableWorkNodeIdMap;
    }

    /**
     * setExecutableWorkNodeIdMap方法。
     * * @param executableWorkNodeIdMap MapString,类型参数
     */
    public void setExecutableWorkNodeIdMap(Map<String, ExecutableWorkflowNode> executableWorkNodeIdMap) {
        this.executableWorkNodeIdMap = executableWorkNodeIdMap;
    }

    /**
     * getFilePath方法。
     *
     * @return String类型返回值
     */
    public String getFilePath() {
        return filePath;
    }

    /**
     * setFilePath方法。
     * * @param filePath String类型参数
     */
    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    /**
     * getTask方法。
     *
     * @return Task类型返回值
     */
    public Task getTask() {
        return task;
    }

    /**
     * setTask方法。
     * * @param task Task类型参数
     */
    public void setTask(Task task) {
        this.task = task;
    }

    /**
     * getWorkflowConfiguration方法。
     *
     * @return WorkflowConfiguration类型返回值
     */
    public WorkflowConfiguration getWorkflowConfiguration() {
        return workflowConfiguration;
    }

    /**
     * setWorkflowConfiguration方法。
     * * @param workflowConfiguration WorkflowConfiguration类型参数
     */
    public void setWorkflowConfiguration(WorkflowConfiguration workflowConfiguration) {
        this.workflowConfiguration = workflowConfiguration;
    }

    // -------- toString, equals, hashCode --------
    @Override
    /**
     * toString方法。
     * @return String类型返回值
     */
    public String toString() {
        return "WorkFlowApplicationContext{nodeId=" + nodeId + ", workFlowApplicationContextId=" + workFlowApplicationContextId + ", abstractEngine=" + abstractEngine + ", workflowNodeMap=" + workflowNodeMap + ", executableWorkNodes=" + executableWorkNodes + ", executableWorkNodeIdMap=" + executableWorkNodeIdMap + ", filePath=" + filePath + ", task=" + task + ", workflowConfiguration=" + workflowConfiguration + "}";
    }

    @Override
    /**
     * equals方法。
     *      * @param o Object类型参数
     * @return boolean类型返回值
     */
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        WorkFlowApplicationContext that = (WorkFlowApplicationContext) o;
        return Objects.equals(nodeId, that.nodeId) &&
                Objects.equals(workFlowApplicationContextId, that.workFlowApplicationContextId) &&
                Objects.equals(abstractEngine, that.abstractEngine) &&
                Objects.equals(workflowNodeMap, that.workflowNodeMap) &&
                Objects.equals(executableWorkNodes, that.executableWorkNodes) &&
                Objects.equals(executableWorkNodeIdMap, that.executableWorkNodeIdMap) &&
                Objects.equals(filePath, that.filePath) &&
                Objects.equals(task, that.task) &&
                Objects.equals(workflowConfiguration, that.workflowConfiguration);
    }

    @Override
    /**
     * hashCode方法。
     * @return int类型返回值
     */
    public int hashCode() {
        return Objects.hash(nodeId, workFlowApplicationContextId, abstractEngine, workflowNodeMap, executableWorkNodes, executableWorkNodeIdMap, filePath, task, workflowConfiguration);
    }

    // -------- Business Methods --------

    /**
     * initialByLocalFilePath方法。
     * * @param filePath String类型参数
     */
    public void initialByLocalFilePath(String filePath) {

        try {
            String json = FileContentUtil.readString(filePath);
            workflowConfiguration = JsonUtil.fromJson(json, WorkflowConfiguration.class);
        } catch (IOException e) {
            log.error("解析文件出现问题:" + this.filePath, e);
        }
        initial();
    }

    /**
     * initialByWorkflowConfigurationInstance方法。
     * * @param workflowConfiguration WorkflowConfiguration类型参数
     */
    public void initialByWorkflowConfigurationInstance(WorkflowConfiguration workflowConfiguration) {
        this.workflowConfiguration = workflowConfiguration;
        initial();
    }

    /**
     * initialByJsonStream方法。
     * * @param json String类型参数
     */
    public void initialByJsonStream(String json) {
        workflowConfiguration = JsonUtil.fromJson(json, WorkflowConfiguration.class);
        initial();
    }

    //初始化该上下文
    private void initial() {

        // 使用各种规则判断这个入参是否是正常的
        validate();

        //初始化引擎
        initialEngine();

        //初始化缓存引擎
        initialCacheEngine();

        //转换所有的节点定义，生成可执行的松散节点，这个时候节点间没有任何关联
        transformWorkFlowNode();

        //连接已经注册好了的可执行node，这个时候将所有的节点在概念上进行逻辑关联，为后续执行做铺垫
        connectWorkFlowNode();

        //生成可执行task组件
        produceExecutableTask();

        //初始化运行期状态机引擎
        initialRuntimeEngine();
    }

    private void initialRuntimeEngine() {
        this.runtimeEngine = new WorkflowRuntimeEngine();
        this.runtimeEngine.setApplicationContext(this);
        this.runtimeEngine.initialize(workflowConfiguration);
    }

    private void initialCacheEngine() {
        CacheEngine configured = workflowConfiguration.getConfigurations().getCacheEngine();
        if (configured == null) {
            this.cacheEngine = new CacheEngine("memory", "local");
            log.debug("未配置缓存引擎，使用上下文内存缓存");
        } else {
            String type = configured.getEngineType();
            if (type == null || type.trim().isEmpty()) {
                configured.setEngineType("memory");
            }
            if (configured.getCacheEngineService() == null || configured.getCacheEngineService().trim().isEmpty()) {
                configured.setCacheEngineService("local");
            }
            this.cacheEngine = configured;
        }
        cacheStore.clear();
        status = "INITIALIZED";
    }

    private void validate() {
        if (workflowConfiguration == null) {
            throw new IllegalArgumentException("工作流配置不能为空");
        }
        if (workflowConfiguration.getConfigurations() == null) {
            throw new IllegalArgumentException("工作流全局配置 configurations 不能为空");
        }
        Engine engine = workflowConfiguration.getConfigurations().getEngine();
        if (engine == null || engine.getType() == null || engine.getType().trim().isEmpty()) {
            throw new IllegalArgumentException("执行引擎配置 engine.type 不能为空");
        }
        CacheEngine configuredCache = workflowConfiguration.getConfigurations().getCacheEngine();
        if (configuredCache != null && configuredCache.getEngineType() != null
                && configuredCache.getEngineType().trim().isEmpty()) {
            throw new IllegalArgumentException("缓存引擎类型不能为空白字符串");
        }
        List<WorkflowNode> nodeList = workflowConfiguration.getWorkflowNodeList();
        if (nodeList == null) {
            throw new IllegalArgumentException("工作流节点列表 workflowNodeList 不能为空");
        }
        Set<String> ids = new HashSet<>();
        for (WorkflowNode node : nodeList) {
            if (node == null) {
                throw new IllegalArgumentException("工作流节点列表包含 null 节点");
            }
            String nodeId = node.getNodeId();
            if (nodeId == null || nodeId.trim().isEmpty()) {
                throw new IllegalArgumentException("节点 nodeId 不能为空");
            }
            if (!ids.add(nodeId)) {
                throw new IllegalArgumentException("存在重名节点: " + nodeId);
            }
            Connector connector = node.getConnector();
            if (connector != null) {
                checkConnections(nodeId, connector.getPre(), ids, nodeList, "pre");
                checkConnections(nodeId, connector.getPost(), ids, nodeList, "post");
            }
        }
    }

    private void checkConnections(String nodeId, List<String> targets, Set<String> knownIds,
                                  List<WorkflowNode> nodeList, String direction) {
        if (targets == null) {
            return;
        }
        Set<String> allIds = new HashSet<>(knownIds);
        for (WorkflowNode n : nodeList) {
            allIds.add(n.getNodeId());
        }
        for (String target : targets) {
            if (target == null || target.trim().isEmpty()) {
                throw new IllegalArgumentException("节点 " + nodeId + " 的 " + direction + " 连接包含空节点ID");
            }
            if (target.equals(nodeId)) {
                throw new IllegalArgumentException("节点 " + nodeId + " 的 " + direction + " 连接不能指向自身");
            }
            if (!allIds.contains(target)) {
                throw new IllegalArgumentException("节点 " + nodeId + " 的 " + direction + " 连接引用了不存在的节点: " + target);
            }
        }
    }

    private void initialEngine() {
        //初始化引擎,这个方法可能面临更新
        if (abstractEngine == null) {
            abstractEngine = EngineFactory.getEngine(this.workflowConfiguration.getConfigurations().getEngine());
        }
    }

    private void produceExecutableTask() {
        task.setWorkFlowApplicationContext(this);
        task.setStart(executableWorkNodeIdMap.get("start"));
        task.setExecutableWorkNodes(executableWorkNodes);
        task.setExecutableWorkNodeIdMap(executableWorkNodeIdMap);
    }

    /**
     * 1. 初始化每个可执行的 引擎服务
     * 2. 初始化前后关联性
     * 3. 针对每个节点，生成各自的同步处理器
     */
    private void connectWorkFlowNode() {

        // 初始化每个工作节点的执行服务单元
        initialEngineService();

        // 初始化工作节点的逻辑关联
        initialConnectionNetWord();

        // 初始化每个执行单元的同步器
        initialCountDownLatchConfiguration();

    }

    private void initialCountDownLatchConfiguration() {
        for (ExecutableWorkflowNode executableWorkNode : executableWorkNodes) {

            //定义 负责处理前置节点的处理器
            CountDownLatch latch = new CountDownLatch(executableWorkNode.getPre().size());

            executableWorkNode.setCountDownLatch(latch);

        }

        for (ExecutableWorkflowNode executableWorkNode : executableWorkNodes) {

            //从每个节点上，得到后置节点的所有同步器存到当前的同步器列表
            for (ExecutableWorkflowNode executableWorkNodePost : executableWorkNode.getPost()) {
                executableWorkNode.getPostCountDownLatchList().add(executableWorkNodePost.getCountDownLatch());
            }

        }
    }

    private void initialConnectionNetWord() {
        for (ExecutableWorkflowNode executableWorkNode : executableWorkNodes) {
            if (executableWorkNode.getConnector() == null) {
                continue;
            }
            List<String> pre = executableWorkNode.getConnector().getPre();

            List<String> post = executableWorkNode.getConnector().getPost();

            //将每个前置节点内的后置节点列表增加自身
            if (pre != null) {
                for (String connectNodeId : pre) {
                    ExecutableWorkflowNode preNode = executableWorkNodeIdMap.get(connectNodeId);
                    if (preNode != null) {
                        preNode.putPost(executableWorkNode);
                    }
                }
            }

            //将每个后置节点的前置节点列表增加自身
            if (post != null) {
                for (String connectNodeId : post) {
                    ExecutableWorkflowNode postNode = executableWorkNodeIdMap.get(connectNodeId);
                    if (postNode != null) {
                        postNode.putPre(executableWorkNode);
                    }
                }
            }
        }
    }

    private void initialEngineService() {
        for (ExecutableWorkflowNode executableWorkNode : executableWorkNodes) {
            if (executableWorkNode.getAbstractEngineService() == null) {
                if (executableWorkNode.getAbstractEngine() == null) {
                    log.warn("节点 {} 没有可用执行引擎，跳过服务绑定", executableWorkNode.getNodeId());
                    continue;
                }
                //通过每个节点自己的引擎与 执行单元， 得到真正的单元执行服务者
                AbstractEngineService abstractEngineService = executableWorkNode
                        .getAbstractEngine()
                        .getRegisteredEngineService(executableWorkNode.getServiceUnit());
                if (abstractEngineService == null) {
                    log.warn("节点 {} 的服务单元 {} 未注册执行服务，跳过服务绑定",
                            executableWorkNode.getNodeId(), executableWorkNode.getServiceUnit());
                    continue;
                }
                //对执行上下文 放入当前的实例
                abstractEngineService.setWorkFlowApplicationContext(this);
                //对执行单元赋予单元执行服务者
                executableWorkNode.setAbstractEngineService(abstractEngineService);
            }
        }
    }

    private void transformWorkFlowNode() {
        if (workflowConfiguration.getWorkflowNodeList() == null) {
            return;
        }
        //遍历nodeList,将每一个节点的信息使用可执行node进行包装
        for (WorkflowNode workflowNode : workflowConfiguration.getWorkflowNodeList()) {

            String nodeId = workflowNode.getNodeId();

            //只有当executableWorkNodeIdMap 不存在 这个可执行Node的情况下，才可以真正地添加 节点到可执行列表内
            if (!executableWorkNodeIdMap.containsKey(nodeId)) {

                ExecutableWorkflowNode executableWorkNode = new ExecutableWorkflowNode(workflowNode);

                executableWorkNode.setAbstractEngine(abstractEngine);

                // 可执行节点的对照表
                executableWorkNodeIdMap.put(workflowNode.getNodeId(), executableWorkNode);

                //可执行节点列表
                executableWorkNodes.add(executableWorkNode);
            }
        }
    }

    /**
     * executeTask方法。
     */
    public void executeTask() {
        task.exec();
    }


    /**
     * 返回当前的上下文的全量信息
     */
    public Object getDescriptionMsg() {
        Map<String, Object> description = new LinkedHashMap<>();
        description.put("workFlowApplicationContextId", workFlowApplicationContextId);
        description.put("filePath", filePath);
        description.put("status", getStatus());
        description.put("cacheEngine", cacheEngine);
        description.put("nodeCount", executableWorkNodes == null ? 0 : executableWorkNodes.size());
        if (workflowConfiguration != null && workflowConfiguration.getConfigurations() != null) {
            Engine engine = workflowConfiguration.getConfigurations().getEngine();
            description.put("engineType", engine == null ? null : engine.getType());
            description.put("engineMode", engine == null ? null : engine.getMode());
            description.put("workflowConfigurationId",
                    workflowConfiguration.getConfigurations().getWorkflowConfigurationId());
        }
        Map<String, String> nodeStatus = new LinkedHashMap<>();
        if (executableWorkNodes != null) {
            for (ExecutableWorkflowNode node : executableWorkNodes) {
                nodeStatus.put(node.getNodeId(), node.getStatus());
            }
        }
        description.put("nodeStatus", nodeStatus);
        if (runtimeEngine != null) {
            description.put("runtimeStatus", runtimeEngine.getCurrentResult().getStatus());
            description.put("pendingUserTasks", new ArrayList<>(runtimeEngine.getPendingUserTasks()));
        }
        return description;
    }

    /**
     * 更新源信息，并相互关联
     */
    public void refreshWorkflowConfiguration() {

        //需要更新一下辅助用的map: nodeId:workflowNode
        refreshHelperMapList();

        // 使用各种规则判断这个入参是否是正常的
        validate();

        for (WorkflowNode workflowNode : workflowConfiguration.getWorkflowNodeList()) {

            if (workflowNode.getConnector() == null) {
                continue;
            }
            List<String> pre = workflowNode.getConnector().getPre();

            List<String> post = workflowNode.getConnector().getPost();

            //将每个前置节点内的后置节点列表增加自身
            if (pre != null) {
                for (String connectNodeId : pre) {
                    WorkflowNode preNode = workflowNodeMap.get(connectNodeId);
                    if (preNode != null && preNode.getConnector() != null) {
                        preNode.putPost(workflowNode.getNodeId());
                    }
                }
            }

            //将每个后置节点的前置节点列表增加自身
            if (post != null) {
                for (String connectNodeId : post) {
                    WorkflowNode postNode = workflowNodeMap.get(connectNodeId);
                    if (postNode != null && postNode.getConnector() != null) {
                        postNode.putPre(workflowNode.getNodeId());
                    }
                }
            }
        }
    }

    private synchronized void refreshHelperMapList() {
        Map<String, WorkflowNode> workflowNodeMap = new LinkedHashMap<>();
        for (WorkflowNode workflowNode : workflowConfiguration.getWorkflowNodeList()) {
            workflowNodeMap.put(workflowNode.getNodeId(), workflowNode);
        }
        this.workflowNodeMap = workflowNodeMap;
    }

    /**
     * produceNodeId方法。
     *
     * @return String类型返回值
     */
    public String produceNodeId() {
        return String.valueOf(nodeId.getAndIncrement());
    }

    /**
     * refreshExecutableNodeByWorkflowConfiguration方法。
     */
    public void refreshExecutableNodeByWorkflowConfiguration() {
        //配置变更后重建可执行节点，避免残留已删除节点或重复的 pre/post 引用
        executableWorkNodes = new ArrayList<>();
        executableWorkNodeIdMap = new LinkedHashMap<>();
        transformWorkFlowNode();
        connectWorkFlowNode();
        produceExecutableTask();
        initialRuntimeEngine();
    }

    /**
     * 判断节点是否存在。
     */
    public boolean containsWorkflowNode(String nodeId) {
        if (nodeId == null || workflowConfiguration == null
                || workflowConfiguration.getWorkflowNodeList() == null) {
            return false;
        }
        for (WorkflowNode node : workflowConfiguration.getWorkflowNodeList()) {
            if (nodeId.equals(node.getNodeId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * replaceWorkflowNode方法。
     * * @param workflowNode WorkflowNode类型参数
     */
    public void replaceWorkflowNode(WorkflowNode workflowNode) {
        if (workflowNode == null || workflowNode.getNodeId() == null) {
            throw new IllegalArgumentException("待替换节点及其 nodeId 不能为空");
        }
        String nodeId = workflowNode.getNodeId();

        List<WorkflowNode> workflowNodes = workflowConfiguration.getWorkflowNodeList();

        int index = -1;
        for (int i = 0; i < workflowNodes.size(); i++) {
            if (nodeId.equals(workflowNodes.get(i).getNodeId())) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            throw new IllegalArgumentException("节点不存在: " + nodeId);
        }
        workflowNodes.set(index, workflowNode);
    }

    // -------- 缓存引擎访问 --------

    public CacheEngine getCacheEngine() {
        return cacheEngine;
    }

    public Map<String, Object> getCacheStore() {
        return cacheStore;
    }

    public Object cacheGet(String key) {
        return cacheStore.get(key);
    }

    public void cachePut(String key, Object value) {
        if (key != null) {
            cacheStore.put(key, value);
        }
    }

    public Object cacheRemove(String key) {
        return cacheStore.remove(key);
    }

    public int cacheSize() {
        return cacheStore.size();
    }

    // -------- 运行控制 --------

    protected WorkflowRuntimeEngine getRuntimeEngine() {
        return runtimeEngine;
    }

    public String getStatus() {
        if (runtimeEngine != null) {
            return runtimeEngine.getCurrentResult().getStatus();
        }
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    /**
     * 执行工作流至结束或等待点。
     */
    public ExecutionResult start() {
        ensureRuntimeEngine();
        ExecutionResult result = runtimeEngine.start();
        status = result.getStatus();
        return result;
    }

    /**
     * 单步执行到指定节点后中止；nodeId 为空时执行至结束/等待点。
     */
    public ExecutionResult startReferTo(String nodeId) {
        ensureRuntimeEngine();
        ExecutionResult result;
        if (nodeId == null || nodeId.trim().isEmpty()) {
            result = runtimeEngine.start();
        } else {
            if (!containsWorkflowNode(nodeId)) {
                throw new IllegalArgumentException("目标节点不存在: " + nodeId);
            }
            result = runtimeEngine.startTo(nodeId);
        }
        status = result.getStatus();
        return result;
    }

    /**
     * 强制暂停当前上下文。
     */
    public boolean forcePause() {
        if (runtimeEngine == null) {
            status = "PAUSED";
            return true;
        }
        runtimeEngine.pause();
        status = runtimeEngine.getCurrentResult().getStatus();
        return "PAUSED".equals(status);
    }

    /**
     * 恢复已暂停的上下文。
     */
    public boolean resume() {
        if (runtimeEngine == null) {
            status = "RUNNING";
            return true;
        }
        runtimeEngine.resumePaused();
        status = runtimeEngine.getCurrentResult().getStatus();
        return "RUNNING".equals(status);
    }

    private void ensureRuntimeEngine() {
        if (runtimeEngine == null) {
            if (workflowConfiguration == null) {
                throw new IllegalStateException("工作流上下文尚未初始化配置");
            }
            initialRuntimeEngine();
        }
    }

    /**
     * 重置指定节点及其所有下游节点回初始状态。
     */
    public boolean resetNodeAndDownstream(String nodeId) {
        if (nodeId == null || !executableWorkNodeIdMap.containsKey(nodeId)) {
            return false;
        }
        Deque<String> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        queue.add(nodeId);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (!visited.add(current)) {
                continue;
            }
            ExecutableWorkflowNode node = executableWorkNodeIdMap.get(current);
            if (node == null) {
                continue;
            }
            node.setStatus(com.zifang.util.flow.config.NodeLifeCycle.PREPARED);
            node.setIsCalled(0);
            for (ExecutableWorkflowNode post : node.getPost()) {
                queue.add(post.getNodeId());
            }
        }
        //清空执行记录，下次执行时按当前配置重建运行时引擎
        runtimeEngine = null;
        status = "PREPARED";
        return true;
    }

    /**
     * 重置上下文内所有节点。
     */
    public boolean resetAllNodes() {
        if (executableWorkNodes != null) {
            for (ExecutableWorkflowNode node : executableWorkNodes) {
                node.setStatus(com.zifang.util.flow.config.NodeLifeCycle.PREPARED);
                node.setIsCalled(0);
            }
        }
        runtimeEngine = null;
        status = "PREPARED";
        return true;
    }

    /**
     * Load workflow configuration from BPMN XML content.
     * Parses the BPMN XML and converts it to WorkflowConfiguration.
     *
     * @param xmlContent BPMN 2.0 XML string
     */
    public void loadFromBpmnXml(String xmlContent) {
        BpmnXmlParser parser = new BpmnXmlParser();
        BpmnDiagram diagram = parser.parse(xmlContent);
        BpmnModelConverter converter = new BpmnModelConverter();
        WorkflowConfiguration config = converter.convert(diagram);
        refreshByWorkflowConfiguration(config);
    }

    /**
     * Refresh the context using a new workflow configuration.
     * Reinitializes engines, transforms nodes, and reconnects.
     *
     * @param config the new workflow configuration
     */
    public void refreshByWorkflowConfiguration(WorkflowConfiguration config) {
        this.workflowConfiguration = config;
        initial();
    }
}
