package com.zifang.util.strategy.admin;

import com.sun.net.httpserver.HttpServer;
import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.define.TypeReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecisionCenterHttpServerTest {

    private static final String FUND_RISK = """
            {"name": "大额异常", "version": "3", "runMode": "ACTIVE",
             "rules": [{"id": "R1", "priority": 10, "condition": "amount > 10000",
                        "effect": {"outcome": "REVIEW", "code": "BIG_AMOUNT"}}]}
            """;

    private DecisionCenterHttpServer server;
    private final HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private void start() {
        server = StrategyAdminMain.startEmbedded(0, Map.of("fund-risk", FUND_RISK));
    }

    private Map<String, Object> post(String path, String body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"
                + server.boundPort() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), path + " -> " + resp.body());
        return JsonUtil.fromJson(resp.body(), new TypeReference<Map<String, Object>>() {
        });
    }

    @Test
    void healthAndStatusUp() throws Exception {
        start();
        HttpResponse<String> health = client.send(HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + server.boundPort() + "/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, health.statusCode());
        assertTrue(health.body().contains("UP"));

        Map<String, Object> status = post("/status", "");
        @SuppressWarnings("unchecked")
        Map<String, Object> scenario = ((Map<String, Map<String, Object>>) status.get("scenarios")).get("fund-risk");
        assertEquals("大额异常", scenario.get("currentName"));
        assertEquals("3", scenario.get("currentVersion"));
    }

    @Test
    void decideEvaluatesAgainstInstalledPackage() throws Exception {
        start();
        Map<String, Object> view = post("/api/decision/decide",
                "{\"scene\":\"fund-risk\",\"facts\":{\"amount\":50000},\"splitKey\":\"u1\"}");
        assertEquals("REVIEW", view.get("outcome"));
        assertEquals("BIG_AMOUNT", view.get("code"));
        assertEquals("3", view.get("appliedVersion"));
        assertEquals(false, view.get("hitGray"));
    }

    @Test
    void installPromoteRollbackLifecycle() throws Exception {
        start();
        // 装新版本 4
        post("/api/decision/install", "{\"scene\":\"fund-risk\",\"package\":"
                + FUND_RISK.replace("\"version\": \"3\"", "\"version\": \"4\"") + "}");
        Map<String, Object> afterInstall = post("/api/decision/decide",
                "{\"scene\":\"fund-risk\",\"facts\":{\"amount\":50000},\"splitKey\":\"u1\"}");
        assertEquals("4", afterInstall.get("appliedVersion"));

        // 回滚到 3
        Map<String, Object> rolled = post("/api/decision/rollback", "{\"scene\":\"fund-risk\"}");
        assertEquals("大额异常@3", rolled.get("rolledBackTo"));
        Map<String, Object> afterRollback = post("/api/decision/decide",
                "{\"scene\":\"fund-risk\",\"facts\":{\"amount\":50000},\"splitKey\":\"u1\"}");
        assertEquals("3", afterRollback.get("appliedVersion"));

        // 灰度 100% 切 4
        post("/api/decision/promote", "{\"scene\":\"fund-risk\",\"percent\":100,\"hashKey\":\"userId\",\"package\":"
                + FUND_RISK.replace("\"version\": \"3\"", "\"version\": \"4\"") + "}");
        Map<String, Object> gray = post("/api/decision/decide",
                "{\"scene\":\"fund-risk\",\"facts\":{\"amount\":50000},\"splitKey\":\"u1\"}");
        assertEquals("4", gray.get("appliedVersion"));
        assertEquals(true, gray.get("hitGray"));

        // 清 candidate 回到 current
        post("/api/decision/clear-candidate", "{\"scene\":\"fund-risk\"}");
        Map<String, Object> cleared = post("/api/decision/decide",
                "{\"scene\":\"fund-risk\",\"facts\":{\"amount\":50000},\"splitKey\":\"u1\"}");
        assertEquals("3", cleared.get("appliedVersion"));
    }

    @Test
    void promoteModelRunsLayaCheckpointAsTrialShadow() throws Exception {
        // 假 laya 端点
        com.sun.net.httpserver.HttpServer laya = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        laya.createContext("/v1/systemone", ex -> {
            byte[] resp = "{\"answers\":{\"dept\":{\"choice\":\"billing\",\"confidence\":0.9}}}"
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, resp.length);
            try (var os = ex.getResponseBody()) {
                os.write(resp);
            }
        });
        laya.start();
        try {
            start();
            Map<String, Object> promoted = post("/api/decision/promote-model", """
                    {"scene":"fund-risk","name":"laya-triage","version":"ckpt-1","runMode":"TRIAL",
                     "baseUrl":"http://127.0.0.1:%d","checkpoint":"ckpt-1",
                     "questions":{"dept":{"type":"choice","instructions":"哪个部门处理？"}}}
                    """.formatted(laya.getAddress().getPort()));
            assertEquals("TRIAL", promoted.get("runMode"));

            Map<String, Object> decided = post("/api/decision/decide",
                    "{\"scene\":\"fund-risk\",\"facts\":{\"amount\":50000},\"splitKey\":\"u1\"}");
            assertEquals("REVIEW", decided.get("outcome"), "TRIAL 下 current（规则包）仍生效");
            @SuppressWarnings("unchecked")
            Map<String, Object> shadow = (Map<String, Object>) decided.get("shadow");
            assertEquals("PASS", shadow.get("outcome"), "模型影子放行");
            assertEquals("dept:billing", shadow.get("code"));
        } finally {
            laya.stop(0);
        }
    }

    @Test
    void tokenGuardRejectsUnauthorizedApiCalls() throws Exception {
        DecisionCenterHttpServer secured = new DecisionCenterHttpServer(0,
                new com.zifang.util.strategy.center.DecisionCenter(), null, "s3cret");
        secured.start();
        server = secured;
        HttpRequest noAuth = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"
                + server.boundPort() + "/api/decision/decide"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
        HttpResponse<String> resp = client.send(noAuth, HttpResponse.BodyHandlers.ofString());
        assertEquals(401, resp.statusCode());
        // /health 免鉴权
        HttpResponse<String> health = client.send(HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + server.boundPort() + "/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, health.statusCode());
    }
}
