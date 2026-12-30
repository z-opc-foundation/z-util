package com.zifang.util.devops.git.github.http;

import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * GitHub REST API 客户端（v0 自研骨架，替代 org.kohsuke.github-api）。
 *
 * <p>本类只暴露少量方法作 v0 切片；后续按 {@code _doc/001_arch/07-roadmap.md}
 * 续接清单补全。
 *
 * <p>迁移背景：github-api 引入的传递依赖树（commons-lang3 / okio / commons-codec / commons-io …）
 * 是 Dependabot 高危漏洞的主来源；自实现让我们完全控制鉴权 / 分页 / 错误语义。
 * 底层为 JDK {@link HttpClient}，鉴权头（token + Accept + API 版本）在构造时
 * 固化，等价于 OkHttp 时代的 interceptor。
 */
public class GithubHttpClient {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final String baseUrl;
    private final String token;

    /**
     * @param baseUrl 形如 {@code https://api.github.com}；非空
     * @param token   OAuth/PAT token；可空（公开端点可匿名访问）
     */
    public GithubHttpClient(String baseUrl, String token) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            throw new IllegalArgumentException("baseUrl must not be empty");
        }
        URI uri = URI.create(baseUrl);
        if (uri.getScheme() == null || uri.getHost() == null) {
            throw new IllegalArgumentException("invalid baseUrl: " + baseUrl);
        }
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.token = (token == null || token.isEmpty()) ? null : token;
    }

    /**
     * GET 一个对象端点。响应体必须是 JSON 对象；否则抛 {@link IOException}。
     *
     * @param path 以 / 开头的路径，如 {@code /repos/owner/repo}
     */
    public JsonObject getJsonObject(String path) throws IOException {
        return parseObject(exchange("GET", path, null));
    }

    /**
     * GET 一个数组端点。响应体必须是 JSON 数组；否则抛 {@link IOException}。
     */
    public JsonArray getJsonArray(String path) throws IOException {
        String body = exchange("GET", path, null);
        return JsonUtil.fromJson(body.isEmpty() ? "[]" : body, JsonArray.class);
    }

    /**
     * POST 一个 JSON 体，返回响应对象。
     */
    public JsonObject postJson(String path, String jsonBody) throws IOException {
        return parseObject(exchange("POST", path, jsonBody));
    }

    /**
     * PATCH 一个 JSON 体，返回响应对象。
     */
    public JsonObject patchJson(String path, String jsonBody) throws IOException {
        return parseObject(exchange("PATCH", path, jsonBody));
    }

    /**
     * PUT 一个 JSON 体，返回响应对象。用于 PR merge 等幂等写。
     */
    public JsonObject putJson(String path, String jsonBody) throws IOException {
        return parseObject(exchange("PUT", path, jsonBody));
    }

    /**
     * DELETE。响应体被丢弃；非 2xx 一律抛 {@link GithubHttpException}。
     */
    public void delete(String path) throws IOException {
        exchange("DELETE", path, null);
    }

    // =================================================================
    // 内部
    // =================================================================

    private String exchange(String method, String path, String jsonBody) throws IOException {
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(resolve(path)))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28");
        if (token != null) {
            rb.header("Authorization", "token " + token);
        }
        if (jsonBody != null || "POST".equals(method) || "PATCH".equals(method) || "PUT".equals(method)) {
            rb.header("Content-Type", "application/json; charset=utf-8");
            rb.method(method, HttpRequest.BodyPublishers.ofString(jsonBody == null ? "{}" : jsonBody));
        } else {
            rb.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<byte[]> resp;
        try {
            resp = CLIENT.send(rb.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("GitHub call interrupted", e);
        }
        String body = resp.body() == null ? "" : new String(resp.body(), java.nio.charset.StandardCharsets.UTF_8);
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new GithubHttpException(method + " " + path + " -> HTTP " + resp.statusCode() + ": " + body);
        }
        return body;
    }

    /** baseUrl + path（HttpUrl.addPathSegments 的手工等价：斜杠规整后直接拼接） */
    private String resolve(String path) {
        String p = stripLeadingSlash(path);
        return baseUrl + (p.isEmpty() ? "" : "/" + p);
    }

    private JsonObject parseObject(String body) throws IOException {
        return JsonUtil.fromJson(body.isEmpty() ? "{}" : body, JsonObject.class);
    }

    private static String stripLeadingSlash(String path) {
        return path == null ? "" : (path.startsWith("/") ? path.substring(1) : path);
    }
}
