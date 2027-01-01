package com.zifang.util.strategy.center;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 统一检索路由（011 ⑧ 并入 ②）：graph / vector / indexer / cognition 四件检索能力并存，
 * 按「问题特征 → 通道」路由，一条降级链兜底。
 *
 * <p>路由口径是显式的通道配置（不藏启发式）：每条 {@link Route} 给出
 * 通道名、命中条件（事实字段断言，如 {@code hasRelations=true} 走 graph）、
 * 优先级序（先配先试）与降级链（主通道失败按 fallback 序重试）。
 * 条件求值复用 z-util-strategy 的规则内核（DSL 文本），与决策包同一套表达。</p>
 */
public final class RetrievalRouter {

    private static final Logger log = LoggerFactory.getLogger(RetrievalRouter.class);

    /** 四条标准通道（也允许业务自加）。 */
    public static final String GRAPH = "graph";
    public static final String VECTOR = "vector";
    public static final String INDEXER = "indexer";
    public static final String COGNITION = "cognition";

    /** 单条路由：通道 + 命中条件 DSL + 降级链。 */
    public static final class Route {

        private final String channel;
        private final String conditionDsl;
        private final int priority;
        private final List<String> fallbacks;
        /** 命中判定 = 单规则包 evaluate 出 tag「route-hit」（复用决策内核编译与求值，同一套 DSL）。 */
        private final com.zifang.util.strategy.DecisionPackage probe;

        Route(String channel, String conditionDsl, int priority, List<String> fallbacks) {
            if (channel == null || channel.trim().isEmpty()) {
                throw new IllegalArgumentException("route channel must not be blank");
            }
            this.channel = channel.trim();
            this.priority = priority;
            this.conditionDsl = conditionDsl == null || conditionDsl.trim().isEmpty()
                    ? null : conditionDsl.trim();
            com.zifang.util.strategy.DecisionPackage.Builder builder =
                    com.zifang.util.strategy.DecisionPackage.builder("route:" + this.channel, "1")
                            .runMode(com.zifang.util.strategy.RunMode.ACTIVE)
                            .matchSpec(com.zifang.util.strategy.rule.MatchSpec.firstMatch());
            builder.rule(com.zifang.util.strategy.rule.Rule.builder("R-" + this.channel)
                    .condition(this.conditionDsl == null
                            ? com.zifang.util.strategy.rule.Condition.alwaysTrue()
                            : com.zifang.util.strategy.rule.Conditions.dsl(this.conditionDsl))
                    .effect(com.zifang.util.strategy.rule.Effect.tag("route-hit"))
                    .build());
            this.probe = builder.build();
            this.fallbacks = fallbacks == null ? List.of() : List.copyOf(fallbacks);
        }

        public static Route of(String channel, String conditionDsl, List<String> fallbacks) {
            return new Route(channel, conditionDsl, 0, fallbacks);
        }

        public static Route of(String channel, String conditionDsl, int priority, List<String> fallbacks) {
            return new Route(channel, conditionDsl, priority, fallbacks);
        }

        public int priority() {
            return priority;
        }

        public static Route of(String channel, List<String> fallbacks) {
            return new Route(channel, null, 0, fallbacks);
        }

        public String channel() {
            return channel;
        }

        public String conditionDsl() {
            return conditionDsl;
        }

        public List<String> fallbacks() {
            return fallbacks;
        }

        boolean matches(Map<String, Object> facts) {
            try {
                return !probe.evaluate(
                        new com.zifang.util.strategy.StrategyContext().facts(facts)).hits().isEmpty();
            } catch (RuntimeException e) {
                // 条件本身求值失败按不命中处理：路由选错通道比不路由更糟
                log.warn("route condition failed on channel {}: {}", channel, e.toString());
                return false;
            }
        }

        Map<String, Object> toView() {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("channel", channel);
            view.put("condition", conditionDsl);
            view.put("priority", priority);
            view.put("fallbacks", fallbacks);
            return view;
        }
    }

    /** 检索执行端：按通道执行一次检索。实现方（graph/vector/indexer/cognition 各自）提供。 */
    public interface ChannelExecutor {

        /**
         * @param channel 通道名
         * @param query   检索意图（自然语言或结构化）
         * @param facts   路由用事实集
         * @return 该通道的检索结果（结构由通道自定）
         */
        Object search(String channel, String query, Map<String, Object> facts);
    }

    /** 路由决策留痕：走了哪条通道、是否降级。 */
    public static final class RoutedSearch {

        private final String requestedChannel;
        private final String servedChannel;
        private final boolean degraded;
        private final List<String> attempts;
        private final Object result;

        RoutedSearch(String requestedChannel, String servedChannel, boolean degraded,
                     List<String> attempts, Object result) {
            this.requestedChannel = requestedChannel;
            this.servedChannel = servedChannel;
            this.degraded = degraded;
            this.attempts = List.copyOf(attempts);
            this.result = result;
        }

        public String requestedChannel() {
            return requestedChannel;
        }

        public String servedChannel() {
            return servedChannel;
        }

        public boolean degraded() {
            return degraded;
        }

        public List<String> attempts() {
            return attempts;
        }

        public Object result() {
            return result;
        }
    }

    private final List<Route> routes = new ArrayList<>();
    private static final java.util.Comparator<Route> PRIORITY_DESC =
            java.util.Comparator.comparingInt(Route::priority).reversed();
    private final ChannelExecutor executor;
    private final String defaultChannel;

    public RetrievalRouter(ChannelExecutor executor, String defaultChannel) {
        if (executor == null) {
            throw new IllegalArgumentException("channel executor must not be null");
        }
        this.executor = executor;
        this.defaultChannel = defaultChannel == null || defaultChannel.trim().isEmpty()
                ? COGNITION : defaultChannel.trim();
    }

    /** 登记路由：按 priority 降序排列，相同优先级保持登记顺序。 */
    public RetrievalRouter route(Route route) {
        if (route != null) {
            routes.add(route);
            routes.sort(PRIORITY_DESC);
        }
        return this;
    }

    /** 便捷登记：DSL 条件 + 通道 + 降级链。 */
    public RetrievalRouter route(String conditionDsl, String channel, List<String> fallbacks) {
        return route(new Route(channel, conditionDsl, 0, fallbacks));
    }

    /**
     * 路由 + 检索：第一条命中的路由为主通道，失败沿降级链重试，全败抛最后一次异常。
     * 无路由命中走 defaultChannel（无降级链）。
     */
    public RoutedSearch search(String query, Map<String, Object> facts) {
        Map<String, Object> safeFacts = facts == null ? Map.of() : facts;
        Route matched = null;
        for (Route r : routes) {
            if (r.matches(safeFacts)) {
                matched = r;
                break;
            }
        }
        String requested = matched == null ? defaultChannel : matched.channel();
        List<String> chain = new ArrayList<>();
        chain.add(requested);
        if (matched != null) {
            chain.addAll(matched.fallbacks());
        }

        List<String> attempts = new ArrayList<>();
        RuntimeException last = null;
        for (String channel : chain) {
            attempts.add(channel);
            try {
                Object result = executor.search(channel, query, safeFacts);
                return new RoutedSearch(requested, channel,
                        !channel.equals(requested), attempts, result);
            } catch (RuntimeException e) {
                last = e;
                log.warn("retrieval channel {} failed, trying fallback: {}", channel, e.toString());
            }
        }
        throw last != null ? last
                : new IllegalStateException("no retrieval channel attempted for query");
    }

    /** 路由表视图（admin/status）。 */
    public List<Map<String, Object>> routesView() {
        List<Map<String, Object>> view = new ArrayList<>();
        for (Route r : routes) {
            view.add(r.toView());
        }
        return view;
    }

    public String defaultChannel() {
        return defaultChannel;
    }
}
