package com.zifang.util.strategy;

import com.zifang.util.strategy.rule.Effect;
import com.zifang.util.strategy.rule.HitRecord;
import com.zifang.util.strategy.rule.MatchMode;
import com.zifang.util.strategy.rule.MatchSpec;
import com.zifang.util.strategy.rule.Rule;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * 模型背书的判定器：把一次概率模型调用（如 z-laya {@code POST /v1/systemone}）包装成
 * {@link Decider}，使其能装进决策引擎的 current/candidate 槽位。
 *
 * <p>模型返回的「问题答案」（choice/score/noul）经 {@link ModelAnswerPolicy} 翻译成内核结论，
 * 再走与规则包完全一致的 {@code RuleEvaluator}/{@code MatchSpec} 编排；
 * 模型调用失败按 {@code MatchSpec.OnError} 语义降级（FAIL_OPEN 放行 / FAIL_CLOSED 给 REJECT）。</p>
 *
 * <p>适配器本身无状态：{@code client} 必须线程安全（并发请求各自独立调用模型）。</p>
 */
public final class ModelDecider implements Decider {

    private final String name;
    private final String version;
    private final RunMode runMode;
    private final ModelClient client;
    private final List<ModelQuestion> questions;
    private final ModelAnswerPolicy policy;
    private final MatchSpec spec;

    public ModelDecider(String name, String version, RunMode runMode, ModelClient client,
                        List<ModelQuestion> questions, ModelAnswerPolicy policy, MatchSpec spec) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("decider name must not be blank");
        }
        if (version == null || version.trim().isEmpty()) {
            throw new IllegalArgumentException("decider version must not be blank");
        }
        if (runMode == null || runMode == RunMode.DRAFT) {
            throw new IllegalArgumentException("model decider runMode must be TRIAL or ACTIVE");
        }
        if (client == null) {
            throw new IllegalArgumentException("model client must not be null");
        }
        if (questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("at least one model question is required");
        }
        this.name = name.trim();
        this.version = version.trim();
        this.runMode = runMode;
        this.client = client;
        this.questions = List.copyOf(questions);
        this.policy = policy == null ? ModelAnswerPolicy.defaults() : policy;
        this.spec = spec == null ? MatchSpec.collectAll() : spec;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String version() {
        return version;
    }

    @Override
    public RunMode runMode() {
        return runMode;
    }

    @Override
    public Decision evaluate(StrategyContext context) {
        Decision decision = new Decision();
        Map<String, Object> answers;
        try {
            answers = client.ask(context.asMap(), ModelQuestion.specs(questions));
        } catch (RuntimeException e) {
            // 模型侧故障按包级 onError 语义降级，与规则求值失败同一出口
            if (spec.onError() == MatchSpec.OnError.FAIL_OPEN) {
                decision.addHit(new HitRecord("model:" + name, "模型调用失败按 FAIL_OPEN 放行", Effect.none()));
                return decision;
            }
            decision.addHit(new HitRecord("model:" + name, "模型调用失败按 FAIL_CLOSED 拒绝: "
                    + e.getClass().getSimpleName(), Effect.none()));
            decision.mergeOutcome(DecisionOutcome.REJECT);
            decision.code("MODEL_FAIL_CLOSED");
            return decision;
        }

        if (answers == null) {
            answers = java.util.Collections.emptyMap();
        }

        int matched = 0;
        for (ModelQuestion q : questions) {
            Object answer = answers.get(q.id());
            if (answer == null) {
                decision.addHit(new HitRecord("model:" + q.id(), "模型未返回该问题答案", Effect.none()));
                continue;
            }
            Effect effect;
            try {
                effect = policy.effect(q, answer);
            } catch (RuntimeException e) {
                decision.addHit(new HitRecord("model:" + q.id(),
                        "模型答案翻译失败: " + e.getClass().getSimpleName(), Effect.none()));
                continue;
            }
            if (effect == null || effect.isEmpty()) {
                continue;
            }
            matched++;
            decision.addHit(new HitRecord(q.id(), "model:" + name + "@" + version
                            + " answer=" + answer, effect));
            if (!effect.isEmpty()) {
                if (effect.outcome() != null) {
                    decision.mergeOutcome(effect.outcome());
                }
                if (effect.code() != null) {
                    decision.code(effect.code());
                }
                decision.addScore(effect.scoreDelta());
                if (effect.tag() != null) {
                    decision.addTag(effect.tag());
                }
            }
            if (spec.mode() == MatchMode.THRESHOLD && spec.threshold() > 0
                    && decision.score() >= spec.threshold()) {
                break;
            }
        }

        // 与 RuleEvaluator 一致：有分数但结论仍为 PASS 时标记为 SCORE
        if (decision.outcome() == DecisionOutcome.PASS && decision.score() > 0) {
            decision.mergeOutcome(DecisionOutcome.SCORE);
        }
        return decision;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ModelDecider)) {
            return false;
        }
        ModelDecider that = (ModelDecider) o;
        return name.equals(that.name) && version.equals(that.version);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, version);
    }

    @Override
    public String toString() {
        return "ModelDecider{" + name + "@" + version + ", questions=" + questions.size() + '}';
    }

    /** 单个问题的声明（模型侧按 id 批量提问）。 */
    public static final class ModelQuestion {

        private final String id;
        private final Map<String, Object> spec;

        private ModelQuestion(String id, Map<String, Object> spec) {
            if (id == null || id.trim().isEmpty()) {
                throw new IllegalArgumentException("question id must not be blank");
            }
            this.id = id.trim();
            this.spec = spec == null ? Map.of() : Map.copyOf(spec);
        }

        public static ModelQuestion of(String id, Map<String, Object> spec) {
            return new ModelQuestion(id, spec);
        }

        public String id() {
            return id;
        }

        public Map<String, Object> spec() {
            return spec;
        }

        static Map<String, Object> specs(List<ModelQuestion> questions) {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            for (ModelQuestion q : questions) {
                map.put(q.id(), q.spec);
            }
            return map;
        }
    }

    /** 模型调用客户端（如 z-laya 的 /v1/systemone）。实现必须线程安全。 */
    public interface ModelClient {

        /**
         * @param state     事实集（模型侧的 state）
         * @param questions 问题声明（questionId -> spec）
         * @return questionId -> answer（结构由模型定，翻译交给 {@link ModelAnswerPolicy}）
         */
        Map<String, Object> ask(Map<String, Object> state, Map<String, Object> questions);
    }

    /** 兼容旧签名：把一个答案翻译函数包成策略。 */
    public static ModelAnswerPolicy policyOf(Function<ModelAnswer, Effect> translator) {
        return ModelAnswerPolicy.of((question, answer) ->
                translator.apply(new ModelAnswer(question.id(), answer)));
    }

    /** 单条答案的轻量视图（给 {@link #policyOf} 用）。 */
    public static final class ModelAnswer {

        private final String questionId;
        private final Object raw;

        private ModelAnswer(String questionId, Object raw) {
            this.questionId = questionId;
            this.raw = raw;
        }

        public String questionId() {
            return questionId;
        }

        public Object raw() {
            return raw;
        }
    }
}
