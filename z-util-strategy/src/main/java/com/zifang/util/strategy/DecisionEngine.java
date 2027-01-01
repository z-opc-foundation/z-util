package com.zifang.util.strategy;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 决策引擎：持有 current 与 candidate 两个背书槽位，按运行模式与流量策略决定本次谁生效。
 *
 * <p>槽位类型是 {@link Decider}：规则白盒（{@link DecisionPackage}）与模型背书
 * （{@link ModelDecider}，如 z-laya checkpoint）都能装——
 * 模型包走 candidate 的 TRIAL 影子运行 → 灰度切流，与规则包完全同一套代码路径（裁定 12）。</p>
 *
 * <pre>
 * candidate == null                   → current 出决策
 * candidate.runMode == TRIAL          → current 出决策；candidate 全流量执行，结论进 shadow（不生效）
 * candidate.runMode == ACTIVE 且命中分片 → candidate 出决策，hitGray = true
 * </pre>
 *
 * 两个槽位都是 {@link AtomicReference}：切换是换引用，天然原子；
 * 回滚就是重新 {@link #install(Decider)} 旧快照，不需要额外的历史栈。
 */
public class DecisionEngine {

    private final AtomicReference<Decider> current = new AtomicReference<>();
    private final AtomicReference<Decider> candidate = new AtomicReference<>();

    private volatile TrafficPolicy trafficPolicy = TrafficPolicy.none();
    private volatile ControlPolicy controlPolicy = ControlPolicy.disabled();
    private volatile DecisionMetrics metrics;

    public static DecisionEngine create() {
        return new DecisionEngine();
    }

    /** 装载生效背书（规则包或模型），同时清掉进行中的灰度 */
    public DecisionEngine install(Decider decider) {
        if (decider == null) {
            throw new IllegalArgumentException("decider must not be null");
        }
        if (decider.runMode() == RunMode.DRAFT) {
            throw new IllegalArgumentException(
                    "cannot install a DRAFT decider as current; a draft does not execute");
        }
        current.set(decider);
        candidate.set(null);
        trafficPolicy = TrafficPolicy.none();
        return this;
    }

    /** 兼容旧调用：装规则包 */
    public DecisionEngine install(DecisionPackage pkg) {
        return install((Decider) pkg);
    }

    /**
     * 开启灰度或试运行。
     *
     * @param decider 待验证的新背书（规则包或模型包）
     * @param policy  放量策略；{@link RunMode#TRIAL} 下不参与判定
     */
    public DecisionEngine promote(Decider decider, TrafficPolicy policy) {
        if (decider == null) {
            throw new IllegalArgumentException("decider must not be null");
        }
        if (current.get() == null) {
            throw new IllegalStateException("install a current decider before promoting a candidate");
        }
        if (decider == current.get()) {
            throw new IllegalArgumentException("candidate must differ from the current decider");
        }
        if (decider.runMode() == RunMode.DRAFT) {
            throw new IllegalArgumentException("a DRAFT decider never executes; use TRIAL or ACTIVE");
        }
        this.trafficPolicy = policy == null ? TrafficPolicy.none() : policy;
        candidate.set(decider);
        return this;
    }

    /** 兼容旧调用：灰度/试运行规则包 */
    public DecisionEngine promote(DecisionPackage pkg, TrafficPolicy policy) {
        return promote((Decider) pkg, policy);
    }

    /** 结束灰度/试运行，回到只用 current */
    public DecisionEngine clearCandidate() {
        candidate.set(null);
        trafficPolicy = TrafficPolicy.none();
        return this;
    }

    public DecisionEngine controlPolicy(ControlPolicy controlPolicy) {
        this.controlPolicy = controlPolicy == null ? ControlPolicy.disabled() : controlPolicy;
        return this;
    }

    public DecisionEngine metrics(DecisionMetrics metrics) {
        this.metrics = metrics;
        return this;
    }

    public Decider currentDecider() {
        return current.get();
    }

    public Decider candidateDecider() {
        return candidate.get();
    }

    /** 兼容旧读取：current 是规则包时返回，否则 null */
    public DecisionPackage currentPackage() {
        return current.get() instanceof DecisionPackage ? (DecisionPackage) current.get() : null;
    }

    /** 兼容旧读取：candidate 是规则包时返回，否则 null */
    public DecisionPackage candidatePackage() {
        return candidate.get() instanceof DecisionPackage ? (DecisionPackage) candidate.get() : null;
    }

    public TrafficPolicy trafficPolicy() {
        return trafficPolicy;
    }

    public DecisionResult evaluate(Map<String, Object> facts, Object splitKey) {
        return evaluate(StrategyContext.of(facts), splitKey);
    }

    public DecisionResult evaluate(StrategyContext context, Object splitKey) {
        Decider cur = current.get();
        if (cur == null) {
            throw new IllegalStateException("no current decider installed");
        }

        Decider cand = candidate.get();
        Decision effective;
        Decision shadow = null;
        String appliedVersion;
        boolean hitGray = false;

        if (cand == null || cand.runMode() == RunMode.DRAFT) {
            effective = cur.evaluate(context);
            appliedVersion = cur.version();
        } else if (cand.runMode() == RunMode.TRIAL) {
            // 试运行：全流量跑新背书但不生效，结论只进 shadow 供新旧差异比对。
            // 候选评估失败必须隔离，不能打断线上 current 的有效决策。
            effective = cur.evaluate(context);
            try {
                shadow = cand.evaluate(context);
            } catch (RuntimeException e) {
                // 影子评估失败不影响当前决策生效，仅记录阴影缺失
                shadow = null;
            }
            appliedVersion = cur.version();
        } else if (trafficPolicy.hit(splitKey)) {
            effective = cand.evaluate(context);
            appliedVersion = cand.version();
            hitGray = true;
        } else {
            effective = cur.evaluate(context);
            appliedVersion = cur.version();
        }

        boolean controlReleased = !effective.isPass() && controlPolicy.inControl(splitKey);

        DecisionResult result = new DecisionResult(effective, shadow, cur.name(),
                cur.version(), appliedVersion, hitGray, controlReleased);

        DecisionMetrics m = metrics;
        if (m != null) {
            m.record(result);
        }

        return result;
    }

    @Override
    public String toString() {
        return "DecisionEngine{current=" + current.get()
                + ", candidate=" + candidate.get()
                + ", " + trafficPolicy + ", " + controlPolicy + '}';
    }
}
