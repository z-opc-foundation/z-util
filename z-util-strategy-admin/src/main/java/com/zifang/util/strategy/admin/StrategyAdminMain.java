package com.zifang.util.strategy.admin;

import com.zifang.util.strategy.center.DecisionCenter;
import com.zifang.util.strategy.center.DecisionDispatcher;
import com.zifang.util.strategy.center.RetrievalRouter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * 总决策中心可执行入口。
 *
 * <pre>
 * java -jar z-util-strategy-admin-1.2.22.jar \
 *   --port 8320 \
 *   --token "$DECISION_ADMIN_TOKEN" \
 *   --package fund-risk=/path/fund-risk.json \
 *   --package content-audit=/path/content-audit.json \
 *   --route "hasRelations = true" graph vector,indexer \
 *   --route "needsCode = true" indexer vector \
 *   --retrieval-default cognition
 * </pre>
 *
 * <p>判定结论默认落日志（DecisionDispatcher.toLog）；业务出口由消费方
 * 以 {@code DecisionDispatcher.Sink} 接线（agent 执行 / 流水线闸门 / 资金风控 /
 * 内容审核 / 任务派发），REST 面只管判定与装卸。</p>
 */
public final class StrategyAdminMain {

    private static final Logger log = LoggerFactory.getLogger(StrategyAdminMain.class);

    public static void main(String[] args) throws Exception {
        int port = 8320;
        String token = null;
        List<String> packages = new ArrayList<>();
        List<String[]> routes = new ArrayList<>();
        String retrievalDefault = RetrievalRouter.COGNITION;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port" -> port = Integer.parseInt(args[++i]);
                case "--token" -> token = args[++i];
                case "--package" -> packages.add(args[++i]);
                case "--route" -> routes.add(new String[]{args[++i], args[++i], args[++i]});
                case "--retrieval-default" -> retrievalDefault = args[++i];
                default -> throw new IllegalArgumentException("unknown arg: " + args[i]);
            }
        }

        DecisionCenter center = new DecisionCenter(
                new DecisionDispatcher().register(DecisionDispatcher.toLog(log)));
        for (String spec : packages) {
            int eq = spec.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("--package expects scene=path, got: " + spec);
            }
            String scene = spec.substring(0, eq);
            String json = java.nio.file.Files.readString(java.nio.file.Path.of(spec.substring(eq + 1)));
            center.installJson(scene, json);
            log.info("installed package for scene {} from file", scene);
        }

        RetrievalRouter router = new RetrievalRouter((channel, query, facts) -> {
            throw new IllegalStateException("channel executor not wired: " + channel
                    + "（检索执行由各通道服务提供，REST 面只做路由决策时用 /api/retrieval/search 的路由视图）");
        }, retrievalDefault);
        for (String[] r : routes) {
            router.route(r[0], r[1], List.of(r[2].split(",")));
        }

        DecisionCenterHttpServer server = new DecisionCenterHttpServer(port, center, router, token);
        server.start();
        log.info("[z-decision] decision center up on port {} (scenes={}, routes={})",
                server.boundPort(), center.size(), router.routesView().size());

        CountDownLatch latch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("[z-decision] shutting down");
            server.stop();
            latch.countDown();
        }));
        latch.await();
    }

    private StrategyAdminMain() {
    }

    /** 供测试/嵌入方快速起一个无参实例。 */
    public static DecisionCenterHttpServer startEmbedded(int port, Map<String, String> packages) {
        DecisionCenter center = new DecisionCenter(
                new DecisionDispatcher().register(DecisionDispatcher.toLog(log)));
        packages.forEach((scene, json) -> center.installJson(scene, json));
        DecisionCenterHttpServer server = new DecisionCenterHttpServer(
                port, center, new RetrievalRouter((c, q, f) -> {
            throw new IllegalStateException("no executor wired");
        }, RetrievalRouter.COGNITION), null);
        server.start();
        return server;
    }
}
