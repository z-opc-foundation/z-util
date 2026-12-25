package com.zifang.util.strategy.center;

import com.zifang.util.strategy.DecisionPackage;
import com.zifang.util.strategy.loader.DecisionPackageLoader;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 场景登记处：scene → DecisionScenario。
 *
 * <p>总决策中心的入口面：业务方按场景判（{@code decide(scene, facts, splitKey)}），
 * 运维按场景装卸包（JSON 一次装一个场景或一批场景）。
 * 场景懒创建：首次 decide 自动建空场景（无 current 包时引擎会抛 IllegalStateException，
 * 这是有意的——没装包就出决策属于配置事故，宁可fail-fast）。</p>
 */
public class DecisionCenter {

    private final ConcurrentHashMap<String, DecisionScenario> scenarios;
    private final DecisionDispatcher dispatcher;

    public DecisionCenter() {
        this(new DecisionDispatcher());
    }

    public DecisionCenter(DecisionDispatcher dispatcher) {
        this.scenarios = DecisionScenario.newRegistry();
        this.dispatcher = dispatcher == null ? new DecisionDispatcher() : dispatcher;
    }

    public DecisionDispatcher dispatcher() {
        return dispatcher;
    }

    /** 场景懒创建。 */
    public DecisionScenario scenario(String scene) {
        return scenarios.computeIfAbsent(scene, s -> new DecisionScenario(s, dispatcher));
    }

    public DecisionScenario get(String scene) {
        return scenarios.get(scene);
    }

    public Map<String, Map<String, Object>> status() {
        Map<String, Map<String, Object>> view = new LinkedHashMap<>();
        scenarios.forEach((k, v) -> view.put(k, v.status()));
        return view;
    }

    public int size() {
        return scenarios.size();
    }

    /** 判定 + 分发（场景懒创建）。 */
    public com.zifang.util.strategy.DecisionResult decide(String scene, Map<String, Object> facts, Object splitKey) {
        return scenario(scene).decide(facts, splitKey);
    }

    /** 装一个场景的生效包（JSON spec）。 */
    public DecisionPackage installJson(String scene, String json) {
        DecisionPackage pkg = DecisionPackageLoader.fromJson(json);
        scenario(scene).install(pkg);
        return pkg;
    }

    /**
     * 批量装载：{@code {"scenes": {"sceneA": {packageSpec}, "sceneB": {…}}}}。
     *
     * @return 已装载场景名 -> 包
     */
    public Map<String, DecisionPackage> installBatchJson(String batchJson) {
        Map<String, Object> root = com.zifang.util.json.JsonUtil.fromJson(
                batchJson, new com.zifang.util.json.define.TypeReference<Map<String, Object>>() {
                });
        if (root == null || !(root.get("scenes") instanceof Map<?, ?> scenes)) {
            throw new IllegalArgumentException("batch spec must be {\"scenes\": {scene: packageSpec}}");
        }
        Map<String, DecisionPackage> installed = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : scenes.entrySet()) {
            String scene = String.valueOf(e.getKey());
            Map<String, Object> spec = cast(e.getValue());
            DecisionPackage pkg = DecisionPackageLoader.load(spec);
            scenario(scene).install(pkg);
            installed.put(scene, pkg);
        }
        return installed;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object value) {
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("package spec must be an object");
        }
        return (Map<String, Object>) value;
    }
}
