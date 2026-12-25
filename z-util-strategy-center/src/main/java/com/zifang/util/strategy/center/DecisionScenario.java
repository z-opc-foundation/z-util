package com.zifang.util.strategy.center;

import com.zifang.util.strategy.DecisionEngine;
import com.zifang.util.strategy.DecisionMetrics;
import com.zifang.util.strategy.DecisionPackage;
import com.zifang.util.strategy.DecisionResult;
import com.zifang.util.strategy.ModelDecider;
import com.zifang.util.strategy.StrategyContext;
import com.zifang.util.strategy.TrafficPolicy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 单个决策场景：一个引擎 + 一条分发链 + 一份安装历史。
 *
 * <p>场景是总决策中心的编排单元 —— agent 执行 / 流水线闸门 / 资金风控 / 内容审核 / 任务派发
 * 各占一个场景，互不共享引擎与历史。安装历史支持「版本回滚」：回滚 = 重新 install 上一快照
 * （引擎语义：换引用即原子切换），历史栈只留最近 {@value #HISTORY_LIMIT} 个。</p>
 */
public final class DecisionScenario {

    static final int HISTORY_LIMIT = 20;

    private final String name;
    private final DecisionEngine engine;
    private final DecisionDispatcher dispatcher;
    private final Deque<DecisionPackage> history = new ArrayDeque<>();
    private DecisionMetrics metricsRef;

    public DecisionScenario(String name, DecisionDispatcher dispatcher) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("scenario name must not be blank");
        }
        this.name = name.trim();
        this.engine = DecisionEngine.create();
        this.dispatcher = dispatcher == null ? new DecisionDispatcher() : dispatcher;
    }

    public String name() {
        return name;
    }

    public DecisionDispatcher dispatcher() {
        return dispatcher;
    }

    public DecisionEngine engine() {
        return engine;
    }

    /** 装载生效包（清灰度），旧包进历史栈。 */
    public synchronized void install(DecisionPackage pkg) {
        DecisionPackage prev = engine.currentPackage();
        engine.install(pkg);
        if (prev != null) {
            history.addFirst(prev);
            while (history.size() > HISTORY_LIMIT) {
                history.removeLast();
            }
        }
    }

    /** 开启试运行/灰度。 */
    public synchronized void promote(DecisionPackage pkg, TrafficPolicy policy) {
        engine.promote(pkg, policy);
    }

    /** 模型背书（如 z-laya checkpoint）进 candidate 槽位：TRIAL 影子 → 灰度切流。 */
    public synchronized void promoteModel(ModelDecider decider, TrafficPolicy policy) {
        engine.promote(decider, policy);
    }

    public synchronized void clearCandidate() {
        engine.clearCandidate();
    }

    /**
     * 版本回滚：重新装载上一快照。
     *
     * @return 回滚后的当前包；没有历史可回滚时返回 null
     */
    public synchronized DecisionPackage rollback() {
        DecisionPackage prev = history.pollFirst();
        if (prev == null) {
            return null;
        }
        engine.install(prev);
        return prev;
    }

    /** 回滚到指定版本（在历史栈里找）。 */
    public synchronized DecisionPackage rollbackTo(String version) {
        if (version == null || version.trim().isEmpty()) {
            return rollback();
        }
        String target = version.trim();
        List<DecisionPackage> drained = new ArrayList<>();
        DecisionPackage found = null;
        DecisionPackage p;
        while ((p = history.pollFirst()) != null) {
            drained.add(p);
            if (target.equals(p.version())) {
                found = p;
                break;
            }
        }
        if (found == null) {
            // 没找到：原样放回，保持历史顺序
            for (int i = drained.size() - 1; i >= 0; i--) {
                history.addFirst(drained.get(i));
            }
            return null;
        }
        DecisionPackage prev = engine.currentPackage();
        engine.install(found);
        if (prev != null) {
            history.addFirst(prev);
            while (history.size() > HISTORY_LIMIT) {
                history.removeLast();
            }
        }
        return found;
    }

    /** 判定 + 分发。 */
    public DecisionResult decide(Map<String, Object> facts, Object splitKey) {
        DecisionResult result = engine.evaluate(
                facts instanceof StrategyContext ? (StrategyContext) facts : StrategyContext.of(facts),
                splitKey);
        dispatcher.dispatch(name, result,
                facts instanceof StrategyContext ? ((StrategyContext) facts).asMap() : facts);
        return result;
    }

    /** 设置指标出口（引擎无 getter，场景自存引用）。 */
    public void metrics(DecisionMetrics metrics) {
        this.metricsRef = metrics;
        engine.metrics(metrics);
    }

    /** @return 最近一次设置的指标出口；未设置过返回 null。 */
    public DecisionMetrics metricsRef() {
        return metricsRef;
    }

    /** 场景状态视图（给 admin/status 用）。 */
    public synchronized Map<String, Object> status() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("name", name);
        com.zifang.util.strategy.Decider cur = engine.currentDecider();
        view.put("currentName", cur == null ? null : cur.name());
        view.put("currentVersion", cur == null ? null : cur.version());
        view.put("currentRunMode", cur == null ? null : cur.runMode().name());
        com.zifang.util.strategy.Decider cand = engine.candidateDecider();
        view.put("candidateName", cand == null ? null : cand.name());
        view.put("candidateVersion", cand == null ? null : cand.version());
        view.put("candidateRunMode", cand == null ? null : cand.runMode().name());
        view.put("trafficPercent", engine.trafficPolicy().percent());
        view.put("hashKey", engine.trafficPolicy().hashKey());
        view.put("historyVersions", history.stream().map(DecisionPackage::version).toList());
        return view;
    }

    public List<DecisionPackage> historySnapshot() {
        synchronized (this) {
            return List.copyOf(history);
        }
    }

    public static Map<String, Object> emptyStatus(String name) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("name", name);
        view.put("historyVersions", Collections.emptyList());
        return view;
    }

    public static ConcurrentHashMap<String, DecisionScenario> newRegistry() {
        return new ConcurrentHashMap<>();
    }
}
