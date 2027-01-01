package com.zifang.util.strategy.center;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;


class RetrievalRouterTest {

    @Test
    void routesByFactConditionAndHonorsRegistrationOrder() {
        List<String> served = new ArrayList<>();
        RetrievalRouter router = new RetrievalRouter(
                (channel, query, facts) -> {
                    served.add(channel);
                    return channel + ":" + query;
                },
                RetrievalRouter.COGNITION);
        router.route("hasRelations = true", RetrievalRouter.GRAPH,
                List.of(RetrievalRouter.VECTOR, RetrievalRouter.INDEXER));
        router.route("needsCode = true", RetrievalRouter.INDEXER, List.of(RetrievalRouter.VECTOR));
        router.route("needsCode = false", RetrievalRouter.VECTOR, List.of());

        RetrievalRouter.RoutedSearch r1 = router.search("依赖图", Map.of("hasRelations", true));
        assertEquals(RetrievalRouter.GRAPH, r1.requestedChannel());
        assertEquals(RetrievalRouter.GRAPH, r1.servedChannel());
        assertFalse(r1.degraded());
        assertEquals(List.of("graph"), r1.attempts());

        RetrievalRouter.RoutedSearch r2 = router.search("某方法实现", Map.of("needsCode", true));
        assertEquals(RetrievalRouter.INDEXER, r2.requestedChannel());
        assertEquals(List.of("indexer"), r2.attempts());

        RetrievalRouter.RoutedSearch r3 = router.search("闲聊", Map.of());
        assertEquals(RetrievalRouter.COGNITION, r3.requestedChannel(), "无命中走默认通道");
    }

    @Test
    void primaryFailureFallsBackAlongChainAndMarksDegraded() {
        AtomicInteger indexerCalls = new AtomicInteger();
        RetrievalRouter router = new RetrievalRouter((channel, query, facts) -> {
            if (RetrievalRouter.INDEXER.equals(channel)) {
                indexerCalls.incrementAndGet();
                throw new IllegalStateException("indexer down");
            }
            return "ok-" + channel;
        }, RetrievalRouter.COGNITION);
        router.route("needsCode = true", RetrievalRouter.INDEXER, List.of(RetrievalRouter.VECTOR));

        RetrievalRouter.RoutedSearch r = router.search("找实现", Map.of("needsCode", true));
        assertEquals(RetrievalRouter.INDEXER, r.requestedChannel());
        assertEquals(RetrievalRouter.VECTOR, r.servedChannel(), "主通道挂了沿降级链落到 vector");
        assertTrue(r.degraded());
        assertEquals(List.of("indexer", "vector"), r.attempts());
        assertEquals(1, indexerCalls.get());
    }

    @Test
    void allChannelsDownThrowsLastFailure() {
        RetrievalRouter router = new RetrievalRouter((channel, query, facts) -> {
            throw new IllegalStateException(channel + " down");
        }, RetrievalRouter.VECTOR);
        router.route("a = 1", RetrievalRouter.GRAPH, List.of(RetrievalRouter.INDEXER));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> router.search("q", Map.of("a", 1)));
        assertEquals("indexer down", e.getMessage(), "全败抛降级链最后一个异常");
    }

    @Test
    void brokenConditionTreatedAsNoMatch() {
        RetrievalRouter router = new RetrievalRouter((channel, query, facts) -> "ok", RetrievalRouter.VECTOR);
        router.route("amount >>>>> 1", RetrievalRouter.GRAPH, List.of());
        RetrievalRouter.RoutedSearch r = router.search("q", Map.of("amount", 5));
        assertEquals(RetrievalRouter.VECTOR, r.servedChannel(), "条件语法错按不命中走默认");
    }

    @Test
    void routesViewExposed() {
        RetrievalRouter router = new RetrievalRouter((c, q, f) -> "ok", RetrievalRouter.COGNITION);
        router.route("hasRelations = true", RetrievalRouter.GRAPH, List.of("vector"));
        assertEquals(1, router.routesView().size());
        assertEquals("graph", router.routesView().get(0).get("channel"));
        assertEquals(RetrievalRouter.COGNITION, router.defaultChannel());
    }

    @Test
    void higherPriorityRouteWinsRegardlessOfRegistrationOrder() {
        RetrievalRouter router = new RetrievalRouter((c, q, f) -> c, RetrievalRouter.COGNITION);
        router.route(RetrievalRouter.Route.of(RetrievalRouter.VECTOR, "hasRelations = true", 1, List.of()));
        router.route(RetrievalRouter.Route.of(RetrievalRouter.GRAPH, "hasRelations = true", 10, List.of()));
        RetrievalRouter.RoutedSearch r = router.search("q", Map.of("hasRelations", true));
        assertEquals(RetrievalRouter.GRAPH, r.requestedChannel(), "高 priority 路由应优先命中");
    }
}
