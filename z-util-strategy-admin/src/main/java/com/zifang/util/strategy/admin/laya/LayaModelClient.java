package com.zifang.util.strategy.admin.laya;

import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.pojo.HttpRequestBody;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestHeader;
import com.zifang.util.http.base.pojo.HttpRequestLine;
import com.zifang.util.http.client.HttpExecutionResult;
import com.zifang.util.http.client.HttpExecutor;
import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.define.TypeReference;
import com.zifang.util.strategy.ModelDecider;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * z-laya 模型客户端：把 {@code POST /v1/systemone}（Jev 兼容）包成
 * {@link ModelDecider.ModelClient}，供 {@code ModelDecider} 装进决策引擎槽位。
 *
 * <p>请求体：{@code {state: {...}, questions: {id: spec}}}（可选 {@code model} 指定 checkpoint）；
 * 响应体取 {@code answers}（questionId → answer）。超时默认 30s——快脑口径，
 * 模型侧超时按调用失败走引擎的 OnError 降级。</p>
 */
public class LayaModelClient implements ModelDecider.ModelClient {

    private final String baseUrl;
    private final String checkpoint;
    private final String bearerToken;
    private final HttpExecutor executor;
    private final int timeoutMillis;

    public LayaModelClient(String baseUrl, String checkpoint) {
        this(baseUrl, checkpoint, 30_000);
    }

    public LayaModelClient(String baseUrl, String checkpoint, int timeoutMillis) {
        this(baseUrl, checkpoint, timeoutMillis, null);
    }

    public LayaModelClient(String baseUrl, String checkpoint, int timeoutMillis, String bearerToken) {
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("laya baseUrl must not be blank");
        }
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
        this.checkpoint = checkpoint == null || checkpoint.trim().isEmpty() ? null : checkpoint.trim();
        this.timeoutMillis = timeoutMillis > 0 ? timeoutMillis : 30_000;
        this.bearerToken = bearerToken == null || bearerToken.trim().isEmpty() ? null : bearerToken.trim();
        this.executor = new HttpExecutor(this.timeoutMillis, this.timeoutMillis,
                this.timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    @Override
    public Map<String, Object> ask(Map<String, Object> state, Map<String, Object> questions) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("state", state == null ? Map.of() : state);
        body.put("questions", questions == null ? Map.of() : questions);
        if (checkpoint != null) {
            body.put("model", checkpoint);
        }

        HttpRequestLine line = new HttpRequestLine();
        line.setRequestMethod(RequestMethod.POST);
        line.setUrl(baseUrl + "/v1/systemone");

        HttpRequestHeader header = new HttpRequestHeader();
        header.put("Content-Type", "application/json");
        if (bearerToken != null) {
            header.put("Authorization", "Bearer " + bearerToken);
        }

        HttpRequestBody httpBody = new HttpRequestBody();
        httpBody.setBody(JsonUtil.toJson(body).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        HttpRequestDefinition definition = new HttpRequestDefinition();
        definition.setHttpRequestLine(line);
        definition.setHttpRequestHeader(header);
        definition.setHttpRequestBody(httpBody);

        HttpExecutionResult result = executor.send(definition);
        if (result == null) {
            throw new IllegalStateException("laya call failed: no response");
        }
        if (!result.isHttpStatusOk()) {
            throw new IllegalStateException("laya call failed: HTTP "
                    + result.getStatus() + " " + truncate(result.getBody()));
        }
        Map<String, Object> resp = JsonUtil.fromJson(result.getBody(),
                new TypeReference<Map<String, Object>>() {
                });
        Object answers = resp == null ? null : resp.get("answers");
        if (!(answers instanceof Map)) {
            throw new IllegalStateException("laya response has no answers object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) answers;
        return map;
    }

    private static String truncate(String body) {
        if (body == null) {
            return "";
        }
        return body.length() > 200 ? body.substring(0, 200) + "…" : body;
    }
}
