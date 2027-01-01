package com.zifang.util.expr.el;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 全面审计缺陷回归（z-util-expr-el）：
 * P2-8 EL 编译结果按表达式字符串缓存后，不同 root / 不同变量 / 并发线程之间不得串值。
 * 同一表达式在 OBJ 的行循环里会被反复求值，缓存必须对每次上下文求值保持独立。
 */
public class ElCacheAuditTest {

    @Test
    public void cachedExpressionEvaluatesFreshlyPerRoot() {
        ElEvaluator evaluator = new ElEvaluator();
        for (int i = 1; i <= 50; i++) {
            Map<String, Object> row = new HashMap<>();
            row.put("amount", i);
            row.put("qty", 2);
            Object out = evaluator.eval("amount / qty * 2", row);
            assertEquals((double) i, ((Number) out).doubleValue(), 1e-9, "第 " + i + " 次求值被缓存污染");
        }
    }

    @Test
    public void cachedExpressionEvaluatesFreshlyPerVariables() {
        ElEvaluator evaluator = new ElEvaluator();
        for (int i = 1; i <= 20; i++) {
            Map<String, Object> vars = new HashMap<>();
            vars.put("a", i);
            Object out = evaluator.eval("#a * 10", vars);
            assertEquals(i * 10, ((Number) out).intValue());
        }
    }

    @Test
    public void cachedExpressionConcurrentEvaluationIsIsolated() throws Exception {
        ElEvaluator shared = new ElEvaluator();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<AssertionError>> tasks = new ArrayList<>();
            for (int t = 0; t < 8; t++) {
                final int base = t * 1000;
                tasks.add(() -> {
                    ElEvaluator local = new ElEvaluator();
                    for (int i = 1; i <= 200; i++) {
                        Map<String, Object> row = new HashMap<>();
                        row.put("amount", base + i);
                        Object r1 = local.eval("amount * 2", row);
                        if (((Number) r1).intValue() != (base + i) * 2) {
                            return new AssertionError("本地求值串值: " + r1 + " vs " + (base + i) * 2);
                        }
                        Object r2 = shared.eval("amount + 1", row);
                        if (((Number) r2).intValue() != base + i + 1) {
                            return new AssertionError("共享求值串值: " + r2 + " vs " + (base + i + 1));
                        }
                    }
                    return null;
                });
            }
            for (Future<AssertionError> f : pool.invokeAll(tasks)) {
                AssertionError e = f.get();
                if (e != null) {
                    throw e;
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void failedCompileIsNotCachedAsSuccess() {
        ElEvaluator evaluator = new ElEvaluator();
        boolean firstFailed = false;
        try {
            evaluator.eval("1 + not_a_valid_expression_here((", new HashMap<>());
        } catch (RuntimeException e) {
            firstFailed = true;
        }
        assertTrue(firstFailed, "首次非法表达式应报错");
        // 同一文本仍应报错（失败不污染成可求值的结果）
        boolean secondFailed = false;
        try {
            evaluator.eval("1 + not_a_valid_expression_here((", new HashMap<>());
        } catch (RuntimeException e) {
            secondFailed = true;
        }
        assertTrue(secondFailed, "非法表达式重试仍应报错");
    }
}
