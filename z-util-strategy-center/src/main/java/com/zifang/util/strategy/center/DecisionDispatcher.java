package com.zifang.util.strategy.center;

import com.zifang.util.strategy.DecisionOutcome;
import com.zifang.util.strategy.DecisionResult;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 判定结论分发（裁定 12：结论分发全流程）。
 *
 * <p>出站口按「场景 + 结论」过滤登记；一个判定可能触发多个出口
 * （如 agent 执行 + 任务派发），出口自己决定快慢路径 ——
 * 分发器同步逐个调用并隔离故障：一个出口抛异常不影响其余出口，更不影响判定本身。</p>
 *
 * <p>内置 {@code toLog} 出口把结论落 slf4j（INFO 放行 / WARN 其余），
 * 作为没有业务出口时的兜底留痕。</p>
 */
public class DecisionDispatcher {

    /** 分发出站口：场景匹配时把结论送出去。实现必须容错快返。 */
    public interface Sink {

        /** 关心的场景；null/空 = 全场景。 */
        default List<String> scenes() {
            return null;
        }

        /** 关心的结论；null/空 = 全结论。 */
        default List<DecisionOutcome> outcomes() {
            return null;
        }

        void send(DispatchedDecision decision);
    }

    /** 分发载荷：判定结果 + 原始事实快照。 */
    public record DispatchedDecision(String scene, DecisionResult result,
                                     Map<String, Object> facts) {
    }

    private final List<Sink> sinks = new CopyOnWriteArrayList<>();

    public DecisionDispatcher register(Sink sink) {
        if (sink != null) {
            sinks.add(sink);
        }
        return this;
    }

    public DecisionDispatcher unregister(Sink sink) {
        sinks.remove(sink);
        return this;
    }

    public List<Sink> sinks() {
        return List.copyOf(sinks);
    }

    public void dispatch(String scene, DecisionResult result, Map<String, Object> facts) {
        if (result == null) {
            return;
        }
        DispatchedDecision d = new DispatchedDecision(scene, result, facts);
        for (Sink sink : sinks) {
            if (!interested(sink.scenes(), scene) || !interested(sink.outcomes(), result.decision().outcome())) {
                continue;
            }
            try {
                sink.send(d);
            } catch (RuntimeException e) {
                // 出口故障只记日志：分发不能反过来拖垮判定主链路
                org.slf4j.LoggerFactory.getLogger(DecisionDispatcher.class)
                        .warn("decision sink {} failed on scene {}: {}",
                                sink.getClass().getSimpleName(), scene, e.toString());
            }
        }
    }

    private static boolean interested(List<?> filters, String value) {
        return filters == null || filters.isEmpty()
                || (value != null && filters.contains(value));
    }

    private static boolean interested(List<DecisionOutcome> filters, DecisionOutcome value) {
        return filters == null || filters.isEmpty() || filters.contains(value);
    }

    /** 兜底留痕出口：结论落日志。 */
    public static Sink toLog(org.slf4j.Logger log) {
        return new Sink() {
            @Override
            public List<String> scenes() {
                return null;
            }

            @Override
            public List<DecisionOutcome> outcomes() {
                return null;
            }

            @Override
            public void send(DispatchedDecision d) {
                String line = "decision scene=" + d.scene()
                        + " outcome=" + d.result().decision().outcome()
                        + (d.result().decision().code() != null ? "/" + d.result().decision().code() : "")
                        + " pkg=" + d.result().packageName() + "@" + d.result().appliedVersion()
                        + (d.result().hitGray() ? " GRAY" : "")
                        + (d.result().controlReleased() ? " CONTROL" : "");
                if (d.result().decision().isPass()) {
                    log.info(line);
                } else {
                    log.warn(line);
                }
            }
        };
    }

    /** 进程内收集出口（测试/排障用）。 */
    public static Sink collecting(List<DispatchedDecision> into) {
        return new Sink() {
            @Override
            public List<String> scenes() {
                return null;
            }

            @Override
            public List<DecisionOutcome> outcomes() {
                return null;
            }

            @Override
            public void send(DispatchedDecision decision) {
                into.add(decision);
            }
        };
    }

    /** 函数式出口（业务侧最省事的接法）。 */
    public static Sink of(Consumer<DispatchedDecision> fn) {
        return new Sink() {
            @Override
            public List<String> scenes() {
                return null;
            }

            @Override
            public List<DecisionOutcome> outcomes() {
                return null;
            }

            @Override
            public void send(DispatchedDecision decision) {
                fn.accept(decision);
            }
        };
    }
}
