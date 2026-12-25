package com.zifang.util.strategy.admin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zifang.util.json.JsonUtil;
import com.zifang.util.strategy.ModelAnswerPolicy;
import com.zifang.util.strategy.ModelDecider;
import com.zifang.util.strategy.RunMode;
import com.zifang.util.strategy.TrafficPolicy;
import com.zifang.util.strategy.admin.laya.LayaModelClient;
import com.zifang.util.strategy.center.DecisionCenter;
import com.zifang.util.strategy.center.DecisionDispatcher;
import com.zifang.util.strategy.center.RetrievalRouter;
import com.zifang.util.strategy.loader.DecisionPackageLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * 总决策中心 REST 面（JDK 内置 HttpServer，零 Web 栈，家风同 z-coord-admin）。
 *
 * <p>判定面（业务方）：</p>
 * <ul>
 *   <li>{@code POST /api/decision/decide} — body {@code {scene, facts, splitKey}}</li>
 *   <li>{@code POST /api/retrieval/search} — body {@code {query, facts}}（011 ⑧ 检索路由）</li>
 * </ul>
 * <p>管理面（运维）：</p>
 * <ul>
 *   <li>{@code GET  /health}、{@code GET /status}（场景 + 路由表全量状态）</li>
 *   <li>{@code POST /api/decision/install} — body {@code {scene, package}} 装生效包</li>
 *   <li>{@code POST /api/decision/install-batch} — body {@code {"scenes": {…}}}</li>
 *   <li>{@code POST /api/decision/promote} — body {@code {scene, package, percent, hashKey}} 灰度</li>
 *   <li>{@code POST /api/decision/promote-model} — body {@code {scene, name, version, runMode,
 *       baseUrl, checkpoint, questions, choiceReviewBelow?, scoreReviewAt?, noulPassAbove?}}
 *       —— laya checkpoint 进 candidate 槽位（TRIAL 影子 → 灰度切流）</li>
 *   <li>{@code POST /api/decision/clear-candidate} — body {@code {scene}}</li>
 *   <li>{@code POST /api/decision/rollback} — body {@code {scene, version?}}（缺省回滚上一版）</li>
 * </ul>
 *
 * <p>鉴权：可选 bearer（{@code --token} 配置后所有 /api/* 请求必须带
 * {@code Authorization: Bearer <token>}；/health /status 免鉴权供探活）。</p>
 */
public class DecisionCenterHttpServer {

    private static final Logger log = LoggerFactory.getLogger(DecisionCenterHttpServer.class);

    private final DecisionCenter center;
    private final RetrievalRouter retrievalRouter;
    private final HttpServer server;
    private final String token;

    public DecisionCenterHttpServer(int port, DecisionCenter center,
                                    RetrievalRouter retrievalRouter, String token) {
        this.center = center;
        this.retrievalRouter = retrievalRouter;
        this.token = token == null || token.trim().isEmpty() ? null : token.trim();
        try {
            this.server = HttpServer.create(new InetSocketAddress(port), 0);
        } catch (IOException e) {
            throw new IllegalStateException("bind decision center port " + port + " failed", e);
        }
        this.server.setExecutor(Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "z-decision-http");
            t.setDaemon(true);
            return t;
        }));

        server.createContext("/health", ex -> respond(ex, 200, Map.of("status", "UP")));
        server.createContext("/status", ex -> {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("scenarios", center.status());
            view.put("retrievalRoutes", retrievalRouter == null ? List.of() : retrievalRouter.routesView());
            view.put("retrievalDefault", retrievalRouter == null ? null : retrievalRouter.defaultChannel());
            view.put("dispatcherSinks", center.dispatcher().sinks().size());
            respond(ex, 200, view);
        });
        server.createContext("/api/decision/decide", ex -> guard(ex, () -> {
            Map<String, Object> body = readBody(ex);
            String scene = str(body, "scene");
            Object splitKey = body.get("splitKey");
            Map<String, Object> facts = castMap(body.get("facts"));
            com.zifang.util.strategy.DecisionResult r = center.decide(scene, facts, splitKey);
            respond(ex, 200, toView(scene, r));
        }));
        server.createContext("/api/retrieval/search", ex -> guard(ex, () -> {
            if (retrievalRouter == null) {
                throw new IllegalStateException("retrieval router not configured");
            }
            Map<String, Object> body = readBody(ex);
            RetrievalRouter.RoutedSearch s = retrievalRouter.search(
                    str(body, "query"), castMap(body.get("facts")));
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("requestedChannel", s.requestedChannel());
            view.put("servedChannel", s.servedChannel());
            view.put("degraded", s.degraded());
            view.put("attempts", s.attempts());
            view.put("result", s.result());
            respond(ex, 200, view);
        }));
        server.createContext("/api/decision/install", ex -> guard(ex, () -> {
            Map<String, Object> body = readBody(ex);
            var pkg = center.installJson(str(body, "scene"), JsonUtil.toJson(body.get("package")));
            respond(ex, 200, Map.of("installed", pkg.name() + "@" + pkg.version()));
        }));
        server.createContext("/api/decision/install-batch", ex -> guard(ex, () -> {
            Map<String, Object> body = readBody(ex);
            var installed = center.installBatchJson(JsonUtil.toJson(body));
            respond(ex, 200, Map.of("installedScenes", installed.keySet().stream().toList()));
        }));
        server.createContext("/api/decision/promote", ex -> guard(ex, () -> {
            Map<String, Object> body = readBody(ex);
            var pkg = DecisionPackageLoader.fromJson(JsonUtil.toJson(body.get("package")));
            TrafficPolicy policy = TrafficPolicy.of(
                    (int) number(body.get("percent"), 0), optStr(body, "hashKey"));
            center.scenario(str(body, "scene")).promote(pkg, policy);
            respond(ex, 200, Map.of("promoted", pkg.name() + "@" + pkg.version(),
                    "percent", policy.percent()));
        }));
        server.createContext("/api/decision/promote-model", ex -> guard(ex, () -> {
            Map<String, Object> body = readBody(ex);
            ModelDecider decider = buildModelDecider(body);
            TrafficPolicy policy = TrafficPolicy.of(
                    (int) number(body.get("percent"), 0), optStr(body, "hashKey"));
            center.scenario(str(body, "scene")).promoteModel(decider, policy);
            respond(ex, 200, Map.of("promotedModel", decider.name() + "@" + decider.version(),
                    "runMode", decider.runMode().name(), "percent", policy.percent()));
        }));
        server.createContext("/api/decision/clear-candidate", ex -> guard(ex, () -> {
            Map<String, Object> body = readBody(ex);
            center.scenario(str(body, "scene")).clearCandidate();
            respond(ex, 200, Map.of("cleared", str(body, "scene")));
        }));
        server.createContext("/api/decision/rollback", ex -> guard(ex, () -> {
            Map<String, Object> body = readBody(ex);
            var pkg = body.containsKey("version")
                    ? center.scenario(str(body, "scene")).rollbackTo(str(body, "version"))
                    : center.scenario(str(body, "scene")).rollback();
            if (pkg == null) {
                respond(ex, 409, Map.of("error", "no package in history to roll back to"));
            } else {
                respond(ex, 200, Map.of("rolledBackTo", pkg.name() + "@" + pkg.version()));
            }
        }));
    }

    /** laya 模型背书装配：REST 请求体 → ModelDecider。包可见便于单测。 */
    @SuppressWarnings("unchecked")
    ModelDecider buildModelDecider(Map<String, Object> body) {
        Map<String, Object> questionsSpec = castMap(body.get("questions"));
        List<ModelDecider.ModelQuestion> questions = new ArrayList<>();
        for (Map.Entry<String, Object> e : questionsSpec.entrySet()) {
            questions.add(ModelDecider.ModelQuestion.of(e.getKey(), castMap(e.getValue())));
        }
        if (questions.isEmpty()) {
            throw new IllegalArgumentException("questions must not be empty");
        }
        ModelAnswerPolicy policy = body.containsKey("choiceReviewBelow")
                || body.containsKey("scoreReviewAt") || body.containsKey("noulPassAbove")
                ? ModelAnswerPolicy.of(
                number(body.get("choiceReviewBelow"), 0.6),
                number(body.get("scoreReviewAt"), 2.0),
                number(body.get("noulPassAbove"), 0.8))
                : ModelAnswerPolicy.defaults();
        return new ModelDecider(str(body, "name"), str(body, "version"),
                RunMode.valueOf(str(body, "runMode").toUpperCase()),
                new LayaModelClient(str(body, "baseUrl"), str(body, "checkpoint")),
                questions, policy, null);
    }

    public void start() {
        server.start();
    }

    public int boundPort() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
    }

    /* ---------------- 骨架 ---------------- */

    private interface Handler {
        void handle() throws Exception;
    }

    private void guard(HttpExchange ex, Handler handler) throws IOException {
        try {
            if (token != null) {
                String auth = ex.getRequestHeaders().getFirst("Authorization");
                if (!("Bearer " + token).equals(auth)) {
                    respond(ex, 401, Map.of("error", "unauthorized"));
                    return;
                }
            }
            handler.handle();
        } catch (IllegalArgumentException e) {
            respond(ex, 400, Map.of("error", String.valueOf(e.getMessage())));
        } catch (IllegalStateException e) {
            respond(ex, 409, Map.of("error", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            log.warn("decision api failed: {}", e.toString());
            respond(ex, 500, Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    private static Map<String, Object> toView(String scene, com.zifang.util.strategy.DecisionResult r) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("scene", scene);
        view.put("outcome", r.decision().outcome().name());
        view.put("code", r.decision().code());
        view.put("score", r.decision().score());
        view.put("tags", r.decision().tags().stream().toList());
        view.put("package", r.packageName());
        view.put("currentVersion", r.currentVersion());
        view.put("appliedVersion", r.appliedVersion());
        view.put("hitGray", r.hitGray());
        view.put("controlReleased", r.controlReleased());
        view.put("effectiveOutcome", r.effectiveOutcome().name());
        if (r.shadow() != null) {
            view.put("shadow", Map.of(
                    "outcome", r.shadow().outcome().name(),
                    "code", r.shadow().code(),
                    "score", r.shadow().score(),
                    "differs", r.shadowDiffers()));
        }
        List<Map<String, Object>> hits = new ArrayList<>();
        r.decision().hits().forEach(h -> hits.add(Map.of(
                "ruleId", String.valueOf(h.ruleId()),
                "ruleName", String.valueOf(h.ruleName()),
                "outcome", String.valueOf(h.outcome()),
                "code", String.valueOf(h.code()),
                "scoreDelta", h.scoreDelta())));
        view.put("hits", hits);
        return view;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> castMap(Object value) {
        if (value == null) {
            return new LinkedHashMap<>();
        }
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("expected a JSON object");
        }
        return (Map<String, Object>) value;
    }

    static String optStr(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? null : String.valueOf(v).trim();
    }

    static String str(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v == null || String.valueOf(v).trim().isEmpty()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return String.valueOf(v).trim();
    }

    static double number(Object v, double fallback) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static Map<String, Object> readBody(HttpExchange ex) throws IOException {
        String text = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (text.isBlank()) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> body = JsonUtil.fromJson(text,
                new com.zifang.util.json.define.TypeReference<Map<String, Object>>() {
                });
        return body == null ? new LinkedHashMap<>() : body;
    }

    private static void respond(HttpExchange ex, int code, Object payload) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())
                && !"/health".equals(ex.getRequestURI().getPath())
                && !"/status".equals(ex.getRequestURI().getPath())
                && !"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(405, -1);
            ex.close();
            return;
        }
        byte[] data = JsonUtil.toJson(payload).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(code, data.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(data);
        }
    }

}
