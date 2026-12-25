package com.zifang.util.strategy;

/**
 * 模型背书的判定器抽象（裁定 12：概率快脑进 decision 面）。
 *
 * <p>规则白盒（{@code DecisionPackage}）与概率模型（如 z-laya checkpoint）都实现本接口，
 * 于是引擎的 current/candidate 双槽位对两种背书一视同仁：
 * 新 checkpoint 以 candidate 槽位 TRIAL 影子运行 → 灰度切流，与规则包完全同一套代码路径。</p>
 *
 * <p>实现必须无状态可并发调用；一次实现故障不允许拖垮决策主链路
 * （引擎按 {@code MatchSpec.OnError} 语义处理，见 {@code DecisionPackage.evaluate}）。</p>
 */
public interface Decider {

    /** 决策单元名（如决策包名或模型服务名）。 */
    String name();

    /** 版本（决策包 version 或 checkpoint 标识）。 */
    String version();

    /** 运行模式：DRAFT 不执行；TRIAL 影子；ACTIVE 生效（灰度由引擎流量策略决定）。 */
    RunMode runMode();

    /** 给定事实集出结论。实现自行决定同步/异步；引擎同步等待结果。 */
    Decision evaluate(StrategyContext context);
}
