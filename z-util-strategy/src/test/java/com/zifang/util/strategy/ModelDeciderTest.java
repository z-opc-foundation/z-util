package com.zifang.util.strategy;

import com.zifang.util.strategy.rule.MatchSpec;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;


class ModelDeciderTest {

    private static ModelDecider.ModelQuestion q(String id, Map<String, Object> spec) {
        return ModelDecider.ModelQuestion.of(id, spec);
    }

    @Test
    void choiceAnswerHighConfidencePassesLowConfidenceReviews() {
        Map<String, Object> triage = Map.of(
                "type", "choice",
                "instructions", "哪个部门处理？",
                "criteria", Map.of("billing", "扣费", "technical", "故障"));
        ModelDecider d = new ModelDecider("laya", "ckpt-7", RunMode.TRIAL,
                (state, questions) -> Map.of("dept", Map.of("choice", "billing", "confidence", 0.92)),
                List.of(q("dept", triage)), null, null);
        assertEquals(RunMode.TRIAL, d.runMode());
        Decision ok = d.evaluate(new StrategyContext().fact("text", "重复扣费"));
        assertEquals(DecisionOutcome.PASS, ok.outcome());
        assertEquals("dept:billing", ok.code());

        ModelDecider lowConf = new ModelDecider("laya", "ckpt-7", RunMode.ACTIVE,
                (state, questions) -> Map.of("dept", Map.of("choice", "review", "confidence", 0.31)),
                List.of(q("dept", triage)), ModelAnswerPolicy.of(0.6, 2.0, 0.8), null);
        Decision reviewed = lowConf.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.REVIEW, reviewed.outcome());
    }

    @Test
    void scoreAnswerAccumulatesAndReviewsAtThreshold() {
        ModelDecider d = new ModelDecider("laya", "ckpt-7", RunMode.ACTIVE,
                (state, questions) -> Map.of("urgency", Map.of("score", 2.4, "confidence", 0.8)),
                List.of(q("urgency", Map.of("type", "score"))), null, null);
        Decision hot = d.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.REVIEW, hot.outcome(), "score 2.4 >= 默认 scoreReviewAt=2 应给 REVIEW");
        assertEquals(2.4, hot.score(), 1e-9);

        ModelDecider mild = new ModelDecider("laya", "ckpt-7", RunMode.ACTIVE,
                (state, questions) -> Map.of("urgency", Map.of("score", 1.1)),
                List.of(q("urgency", Map.of("type", "score"))), null, null);
        Decision calm = mild.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.SCORE, calm.outcome(), "低分答案与 RuleEvaluator 一致：保留 SCORE 结论");
        assertEquals(1.1, calm.score(), 1e-9);
    }

    @Test
    void noulAnswerTranslatesByCalibratedProbability() {
        ModelDecider pass = new ModelDecider("laya", "ckpt-7", RunMode.ACTIVE,
                (state, questions) -> Map.of("isAnswer", Map.of("p", 0.97)),
                List.of(q("isAnswer", Map.of("type", "noul"))), null, null);
        assertEquals(DecisionOutcome.PASS, pass.evaluate(new StrategyContext()).outcome());

        ModelDecider unsure = new ModelDecider("laya", "ckpt-7", RunMode.ACTIVE,
                (state, questions) -> Map.of("isAnswer", Map.of("p", 0.4)),
                List.of(q("isAnswer", Map.of("type", "noul"))), null, null);
        assertEquals(DecisionOutcome.REVIEW, unsure.evaluate(new StrategyContext()).outcome());
    }

    @Test
    void modelFailureDegradesByOnErrorSemantics() {
        ModelDecider.ModelClient broken = (state, questions) -> {
            throw new IllegalStateException("laya down");
        };
        ModelDecider failOpen = new ModelDecider("laya", "ckpt-7", RunMode.ACTIVE, broken,
                List.of(q("q", Map.of())), ModelAnswerPolicy.defaults(),
                MatchSpec.collectAll().onError(MatchSpec.OnError.FAIL_OPEN));
        Decision open = failOpen.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.PASS, open.outcome());
        assertEquals(1, open.hits().size());

        ModelDecider failClosed = new ModelDecider("laya", "ckpt-7", RunMode.ACTIVE, broken,
                List.of(q("q", Map.of())), null,
                MatchSpec.collectAll().onError(MatchSpec.OnError.FAIL_CLOSED));
        Decision closed = failClosed.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.REJECT, closed.outcome());
        assertEquals("MODEL_FAIL_CLOSED", closed.code());
    }

    @Test
    void missingAnswerKeepsHitRecordWithoutConclusion() {
        AtomicInteger calls = new AtomicInteger();
        ModelDecider d = new ModelDecider("laya", "ckpt-7", RunMode.ACTIVE,
                (state, questions) -> {
                    calls.incrementAndGet();
                    return new HashMap<>();
                },
                List.of(q("q1", Map.of())), null, null);
        Decision decision = d.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.PASS, decision.outcome());
        assertEquals(1, decision.hits().size(), "缺答案要留痕，否则无法解释为什么放行");
        assertEquals(1, calls.get());
    }

    @Test
    void nullClientResponseAndThrowingPolicyDegradeWithoutNpe() {
        ModelDecider nullResponse = new ModelDecider("laya", "ckpt-1", RunMode.ACTIVE,
                (state, questions) -> null,
                List.of(q("dept", Map.of())), null, null);
        Decision d1 = nullResponse.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.PASS, d1.outcome());
        assertEquals(1, d1.hits().size(), "空响应仍保留缺答案留痕");

        ModelAnswerPolicy throwingPolicy = ModelAnswerPolicy.of((question, answer) -> {
            throw new IllegalStateException("bad answer");
        });
        ModelDecider badPolicy = new ModelDecider("laya", "ckpt-2", RunMode.ACTIVE,
                (state, questions) -> Map.of("dept", Map.of("choice", "x")),
                List.of(q("dept", Map.of())), throwingPolicy, null);
        Decision d2 = badPolicy.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.PASS, d2.outcome());
        assertEquals(1, d2.hits().size());
        assertTrue(d2.hits().get(0).ruleName().contains("模型答案翻译失败"));
    }

    @Test
    void thresholdModeStopsAtThresholdLikeRuleEvaluator() {
        ModelDecider d = new ModelDecider("laya", "ckpt-3", RunMode.ACTIVE,
                (state, questions) -> Map.of(
                        "q1", Map.of("score", 2),
                        "q2", Map.of("score", 2),
                        "q3", Map.of("score", 2)),
                List.of(q("q1", Map.of("type", "score")),
                        q("q2", Map.of("type", "score")),
                        q("q3", Map.of("type", "score"))),
                null, MatchSpec.threshold(3));
        Decision decision = d.evaluate(new StrategyContext());
        assertEquals(DecisionOutcome.REVIEW, decision.outcome());
        assertEquals(4d, decision.score(), 1e-9);
        assertEquals(2, decision.hits().size(), "达到 threshold 后应停止后续问题");
    }

    @Test
    void engineRunsModelDeciderAsTrialShadowThenGray() {
        ModelDecider shadowModel = new ModelDecider("laya-shadow", "ckpt-8", RunMode.TRIAL,
                (state, questions) -> Map.of("dept", Map.of("choice", "billing", "confidence", 0.9)),
                List.of(q("dept", Map.of())), null, null);

        com.zifang.util.strategy.rule.Rule rule = com.zifang.util.strategy.rule.Rule.builder("R")
                .condition(com.zifang.util.strategy.rule.Conditions.isNotNull("vip"))
                .effect(com.zifang.util.strategy.rule.Effect.of(DecisionOutcome.REJECT, "VIP_ONLY"))
                .build();
        DecisionPackage current = DecisionPackage.builder("rules", "1")
                .runMode(RunMode.ACTIVE)
                .rule(rule)
                .build();

        DecisionEngine engine = DecisionEngine.create().install(current);
        engine.promote(shadowModel, com.zifang.util.strategy.TrafficPolicy.none());

        // 无 vip：规则放行；TRIAL 影子全流量跑模型但不生效
        DecisionResult noVip = engine.evaluate(new StrategyContext(), "u1");
        assertEquals(DecisionOutcome.PASS, noVip.decision().outcome());
        assertEquals(DecisionOutcome.PASS, noVip.shadow().outcome(), "TRIAL 下 shadow 必须是模型结论");
        assertEquals("rules", noVip.packageName());
        assertEquals("1", noVip.appliedVersion());
    }

    @Test
    void modelDeciderAsCurrentServesDecision() {
        ModelDecider model = new ModelDecider("laya", "ckpt-9", RunMode.ACTIVE,
                (state, questions) -> Map.of("dept", Map.of("choice", "technical", "confidence", 0.95)),
                List.of(q("dept", Map.of())), null, null);
        DecisionResult r = DecisionEngine.create()
                .install(model)
                .evaluate(Map.of("text", "接口 500"), "u1");
        assertEquals("laya", r.packageName());
        assertEquals("ckpt-9", r.appliedVersion());
        assertEquals(DecisionOutcome.PASS, r.decision().outcome());
    }

    @Test
    void validationAndEquality() {
        ModelDecider.ModelClient noop = (s, q) -> Map.of();
        assertThrows(IllegalArgumentException.class, () -> new ModelDecider(" ", "1", RunMode.ACTIVE,
                noop, List.of(q("q", Map.of())), null, null));
        assertThrows(IllegalArgumentException.class, () -> new ModelDecider("m", " ", RunMode.ACTIVE,
                noop, List.of(q("q", Map.of())), null, null));
        assertThrows(IllegalArgumentException.class, () -> new ModelDecider("m", "1", null,
                noop, List.of(q("q", Map.of())), null, null));
        assertThrows(IllegalArgumentException.class, () -> new ModelDecider("m", "1", RunMode.DRAFT,
                noop, List.of(q("q", Map.of())), null, null));
        assertThrows(IllegalArgumentException.class, () -> new ModelDecider("m", "1", RunMode.ACTIVE,
                null, List.of(q("q", Map.of())), null, null));
        assertThrows(IllegalArgumentException.class, () -> new ModelDecider("m", "1", RunMode.ACTIVE,
                noop, List.of(), null, null));

        ModelDecider a = new ModelDecider("m", "1", RunMode.ACTIVE, noop,
                List.of(q("q", Map.of())), null, null);
        ModelDecider b = new ModelDecider("m", "1", RunMode.TRIAL, noop,
                List.of(q("q2", Map.of())), null, null);
        assertEquals(a, b, "相等性只看 name+version");
        assertEquals(a.hashCode(), b.hashCode());
    }
}
