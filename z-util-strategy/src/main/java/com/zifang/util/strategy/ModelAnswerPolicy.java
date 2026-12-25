package com.zifang.util.strategy;

import com.zifang.util.strategy.rule.Effect;

import java.util.Map;
import java.util.function.BiFunction;

/**
 * 模型答案 → 内核结论的翻译策略。
 *
 * <p>翻译是<b>决策面自己的口径</b>，不藏在模型里：同一个 checkpoint，
 * 风控场景把低置信度翻译成 REVIEW，派单场景翻译成 PASS——换口径不换模型。
 * 缺省实现覆盖 laya 三原语的常见形状：</p>
 *
 * <ul>
 *     <li>choice：{@code {choice: billing, confidence: 0.9, probabilities: {...}}} ——
 *         置信度低于 {@code choiceReviewBelow} 给 REVIEW，否则 PASS；code/questionId 带上答案</li>
 *     <li>score：{@code {score: 2, confidence: 0.8, legend: {…}}} —— score ≥ {@code scoreReviewAt} 给 REVIEW</li>
 *     <li>noul / 布尔：{@code {p: 0.97}} 或裸数值 —— p ≥ {@code noulPassAbove} 判 PASS，否则 REVIEW</li>
 * </ul>
 */
public interface ModelAnswerPolicy {

    /** @return 命中效果；返回 null 或 empty 表示该答案不产生结论（仅留痕） */
    Effect effect(ModelDecider.ModelQuestion question, Object answer);

    /* ---------------- 缺省实现的可调参数 ---------------- */

    double choiceReviewBelow();

    double scoreReviewAt();

    double noulPassAbove();

    static ModelAnswerPolicy defaults() {
        return of(0.6, 2.0, 0.8);
    }

    static ModelAnswerPolicy of(double choiceReviewBelow, double scoreReviewAt, double noulPassAbove) {
        return new ModelAnswerPolicy() {
            @Override
            public Effect effect(ModelDecider.ModelQuestion question, Object answer) {
                return translate(question, answer, choiceReviewBelow, scoreReviewAt, noulPassAbove);
            }

            @Override
            public double choiceReviewBelow() {
                return choiceReviewBelow;
            }

            @Override
            public double scoreReviewAt() {
                return scoreReviewAt;
            }

            @Override
            public double noulPassAbove() {
                return noulPassAbove;
            }
        };
    }

    /** 自定义翻译（完全接管）。 */
    static ModelAnswerPolicy of(BiFunction<ModelDecider.ModelQuestion, Object, Effect> translator) {
        if (translator == null) {
            throw new IllegalArgumentException("translator must not be null");
        }
        return new ModelAnswerPolicy() {
            @Override
            public Effect effect(ModelDecider.ModelQuestion question, Object answer) {
                return translator.apply(question, answer);
            }

            @Override
            public double choiceReviewBelow() {
                return 0;
            }

            @Override
            public double scoreReviewAt() {
                return Double.MAX_VALUE;
            }

            @Override
            public double noulPassAbove() {
                return 0;
            }
        };
    }

    /* ---------------- laya 三原语的缺省翻译 ---------------- */

    static Effect translate(ModelDecider.ModelQuestion question, Object answer,
                            double choiceReviewBelow, double scoreReviewAt, double noulPassAbove) {
        Map<?, ?> map = answer instanceof Map ? (Map<?, ?>) answer : null;
        if (map != null && map.containsKey("choice")) {
            double confidence = number(map.get("confidence"), 0);
            String choice = String.valueOf(map.get("choice"));
            if (confidence < choiceReviewBelow) {
                return Effect.of(DecisionOutcome.REVIEW, question.id() + ":" + choice, 0, null);
            }
            return Effect.of(DecisionOutcome.PASS, question.id() + ":" + choice, 0, null);
        }
        if (map != null && map.containsKey("score")) {
            double score = number(map.get("score"), 0);
            if (score >= scoreReviewAt) {
                return Effect.of(DecisionOutcome.REVIEW, question.id() + ":score", score, null);
            }
            return Effect.score(score);
        }
        if (map != null && map.containsKey("p")) {
            double p = number(map.get("p"), 0);
            if (p >= noulPassAbove) {
                return Effect.of(DecisionOutcome.PASS, question.id() + ":true", 0, null);
            }
            return Effect.of(DecisionOutcome.REVIEW, question.id() + ":uncertain", 0, null);
        }
        // 裸值兜底：数值当 score，其余当 choice 文本
        if (answer instanceof Number) {
            double v = ((Number) answer).doubleValue();
            if (v >= scoreReviewAt) {
                return Effect.of(DecisionOutcome.REVIEW, question.id() + ":score", v, null);
            }
            return Effect.score(v);
        }
        return Effect.of(DecisionOutcome.PASS, question.id() + ":" + answer, 0, null);
    }

    static double number(Object v, double fallback) {
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }
}
