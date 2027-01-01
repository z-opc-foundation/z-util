package com.zifang.util.flow.executor.java;

import com.zifang.util.flow.engine.interfaces.AbstractEngine;
import com.zifang.util.flow.engine.interfaces.AbstractEngineService;
import com.zifang.util.flow.engine.interfaces.EngineFactory;

import java.util.LinkedHashMap;
import java.util.Map;



/**
 * Java执行引擎实现类。
 * 负责在Java环境下执行工作流节点，提供纯Java的计算能力。
 * 当前为占位实现，具体功能待扩展。
 *
 * @see AbstractEngine
 */
public class JavaEngine extends AbstractEngine {

    static {
        // 自注册：避免 kernel 强依赖 executor 子模块以打破 reactor cycle。
        EngineFactory.register("java", JavaEngine.class);
    }


    /**
     * 获取已注册的引擎服务映射表。
     *
     * @return 服务单元名称到服务类类型的映射
     */
    @Override
    /**
     * getRegisteredEngineServiceMap方法。
     * @return Map<String, Class<? extends AbstractEngineService>>类型返回值
     */
    public Map<String, Class<? extends AbstractEngineService>> getRegisteredEngineServiceMap() {
        Map<String, Class<? extends AbstractEngineService>> map = new LinkedHashMap<>();
        map.put("default", NoopEngineService.class);
        return map;
    }

    /**
     * 根据服务单元名称获取对应的引擎服务实例。
     *
     * @param serviceUnit 服务单元名称
     * @return 引擎服务实例
     */
    @Override
    /**
     * getRegisteredEngineService方法。
     *      * @param serviceUnit String类型参数
     * @return AbstractEngineService类型返回值
     */
    public AbstractEngineService getRegisteredEngineService(String serviceUnit) {
        return new NoopEngineService();
    }

    /**
     * 注册引擎服务。
     *
     * @param name          服务单元名称
     * @param engineService 服务类类型
     */
    @Override
    /**
     * register方法。
     *      * @param name String类型参数
     * @param engineService Class?类型参数
     */
    public void register(String name, Class<? extends AbstractEngineService> engineService) {

    }

    /**
     * 引擎初始化方法。
     */
    @Override
    /**
     * doInitial方法。
     */
    public void doInitial() {

    }

    /**
     * 测试用空操作引擎服务：仅用于驱动工作流状态机流转。
     */
    public static class NoopEngineService extends AbstractEngineService {
        @Override
        public void exec(com.zifang.util.flow.config.ExecutableWorkflowNode executableWorkflowNode) {
            // no-op for tests
        }
    }
}
