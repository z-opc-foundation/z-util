package com.zifang.util.strategy.center;

import com.zifang.util.strategy.DecisionOutcome;
import com.zifang.util.strategy.DecisionPackage;
import com.zifang.util.strategy.DecisionResult;
import com.zifang.util.strategy.ModelDecider;
import com.zifang.util.strategy.RunMode;
import com.zifang.util.strategy.TrafficPolicy;
import com.zifang.util.strategy.loader.DecisionPackageLoader;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecisionCenterTest {

    private static final String BIG = """
            {
              "name": "大额异常", "version": "3", "runMode": "ACTIVE",
              "rules": [
                {"id": "R1", "priority": 10, "condition": "amount > 10000",
                 "effect": {"outcome": "REVIEW", "code": "BIG_AMOUNT"}}
              ]
            }""";

    private static final String BIG2 = BIG.replace("\"version\": \"3\"", "\"version\": \"4\"");

    @Test
    void installDecideAndDispatch() {
        List<DecisionDispatcher.DispatchedDecision> dispatched = new ArrayList<>();
        DecisionCenter center = new DecisionCenter(new DecisionDispatcher()
                .register(DecisionDispatcher.collecting(dispatched)));
        center.installJson("fund-risk", BIG);

        DecisionResult r = center.decide("fund-risk", Map.of("amount", 50000), "u1");
        assertEquals(DecisionOutcome.REVIEW, r.decision().outcome());
        assertEquals("BIG_AMOUNT", r.decision().code());
        assertEquals("3", r.appliedVersion());
        assertEquals(1, dispatched.size());
        assertEquals("fund-risk", dispatched.get(0).scene());

        DecisionResult pass = center.decide("fund-risk", Map.of("amount", 100), "u2");
        assertEquals(DecisionOutcome.PASS, pass.decision().outcome());
        assertEquals(2, dispatched.size());
    }

    @Test
    void batchInstallMultipleScenes() {
        DecisionCenter center = new DecisionCenter();
        Map<String, DecisionPackage> installed = center.installBatchJson("""
                {"scenes": {
                   "fund-risk": %s,
                   "content-audit": {"name": "审核", "version": "1", "runMode": "ACTIVE",
                     "rules": [{"id": "C1", "condition": "hits >= 3",
                                "effect": {"outcome": "REJECT", "code": "SPAM"}}]}
                }}
                """.formatted(BIG));
        assertEquals(2, installed.size());
        assertEquals(DecisionOutcome.REJECT, center.decide("content-audit", Map.of("hits", 5), "x").decision().outcome());
        assertThrows(IllegalArgumentException.class, () -> center.installBatchJson("{\"nope\": 1}"));
    }

    @Test
    void rollbackRollsBackToLastThenToVersion() {
        DecisionCenter center = new DecisionCenter();
        center.installJson("fund-risk", BIG);
        center.installJson("fund-risk", BIG2);
        assertEquals("4", center.decide("fund-risk", Map.of("amount", 50000), "u").appliedVersion());

        DecisionPackage rolled = center.get("fund-risk").rollback();
        assertEquals("3", rolled.version());
        assertEquals("3", center.decide("fund-risk", Map.of("amount", 50000), "u").appliedVersion());

        assertNull(center.get("fund-risk").rollbackTo("9"), "不存在的版本回滚失败且历史不被破坏");
        assertEquals(0, center.get("fund-risk").historySnapshot().size(), "上一步 rollback 已把历史清空");

        center.installJson("fund-risk", BIG2);
        assertEquals("3", center.get("fund-risk").rollbackTo("3").version());
        assertEquals("3", center.decide("fund-risk", Map.of("amount", 50000), "u").appliedVersion());
    }

    @Test
    void sinkFailureIsIsolatedFromOtherSinksAndDecision() {
        AtomicInteger brokenCalls = new AtomicInteger();
        List<DecisionDispatcher.DispatchedDecision> good = new ArrayList<>();
        DecisionDispatcher dispatcher = new DecisionDispatcher()
                .register(d -> {
                    brokenCalls.incrementAndGet();
                    throw new IllegalStateException("kafka down");
                })
                .register(DecisionDispatcher.collecting(good));
        DecisionCenter center = new DecisionCenter(dispatcher);
        center.installJson("fund-risk", BIG);

        DecisionResult r = center.decide("fund-risk", Map.of("amount", 50000), "u");
        assertEquals(DecisionOutcome.REVIEW, r.decision().outcome(), "出口故障不影响判定");
        assertEquals(1, brokenCalls.get());
        assertEquals(1, good.size(), "一个出口挂不影响其余出口");
    }

    @Test
    void scenarioStatusExposesCurrentCandidateAndHistory() {
        DecisionCenter center = new DecisionCenter();
        center.installJson("fund-risk", BIG);
        center.get("fund-risk").promote(DecisionPackageLoader.fromJson(BIG2),
                TrafficPolicy.of(10, "userId"));

        Map<String, Object> status = center.status().get("fund-risk");
        assertEquals("大额异常", status.get("currentName"));
        assertEquals("3", status.get("currentVersion"));
        assertEquals("4", status.get("candidateVersion"));
        assertEquals("ACTIVE", status.get("candidateRunMode"), "BIG2 spec 是 ACTIVE：灰度切流");
        assertEquals(10, status.get("trafficPercent"));
        assertEquals(List.of(), status.get("historyVersions"), "首次 install 无旧包可入历史");
    }

    @Test
    void modelDeciderPromotedAsCandidateShadow() {
        DecisionCenter center = new DecisionCenter();
        center.installJson("task-dispatch", """
                {"name": "派单", "version": "1", "runMode": "ACTIVE",
                 "rules": [{"id": "D1", "condition": "vipLevel >= 3",
                            "effect": {"outcome": "PASS", "code": "VIP_FAST"}}]}
                """);
        ModelDecider shadow = new ModelDecider("laya", "ckpt-2", RunMode.TRIAL,
                (state, questions) -> Map.of("dept", Map.of("choice", "billing", "confidence", 0.9)),
                List.of(ModelDecider.ModelQuestion.of("dept", Map.of("type", "choice"))),
                null, null);
        center.get("task-dispatch").promoteModel(shadow, TrafficPolicy.none());

        DecisionResult r = center.decide("task-dispatch", Map.of("vipLevel", 1), "u9");
        assertEquals(DecisionOutcome.PASS, r.decision().outcome(), "TRIAL 影子不生效");
        assertEquals("dept:billing", r.shadow().code(), "影子结论来自模型答案翻译");
        assertEquals("派单", r.packageName(), "packageName 是包名而非场景名");
        assertEquals("1", r.appliedVersion());
    }
}
