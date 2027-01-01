package com.zifang.util.http.base.helper;

import com.zifang.util.http.base.define.CookieValue;
import com.zifang.util.http.base.define.GetMapping;
import com.zifang.util.http.base.define.PathVariable;
import com.zifang.util.http.base.define.PostMapping;
import com.zifang.util.http.base.define.RequestBody;
import com.zifang.util.http.base.define.RequestHeader;
import com.zifang.util.http.base.define.RequestHeaders;
import com.zifang.util.http.base.define.RequestLine;
import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.define.RestController;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestHeader;
import com.zifang.util.json.JsonUtil;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 审计修复：baseUrl 与绝对 RestController、缺失映射路径、路径变量编码、请求头/Cookie/RequestLine、请求体 UTF-8。 */
class HttpDefinitionSolverAuditTest {

    @RestController("/api")
    public interface RelativeApi {
        @GetMapping
        String root();

        @GetMapping("/items/{id}")
        String item(@PathVariable("id") String id);

        @PostMapping("/body")
        String body(@RequestBody Map<String, Object> body);

        @GetMapping("/headers")
        @RequestHeader(key = "X-Method", value = "mv")
        @RequestHeaders({
                @RequestHeader(key = "X-One", value = "1"),
                @RequestHeader(key = "X-Two", value = "2")
        })
        String headers(@RequestHeader("X-Param") String param,
                       @RequestHeader(key = "X-Def", defaultValue = "dv") String def,
                       @CookieValue("sid") String sid);

        @RequestLine(url = "/explicit", requestMethod = RequestMethod.PUT)
        String explicit();
    }

    @RestController("https://prod.example.com/v1")
    public interface AbsoluteApi {
        @GetMapping("/items/{id}")
        String item(@PathVariable("id") String id);

        @PostMapping
        String rootPost();
    }

    @RestController("/api")
    @RequestHeader(key = "X-Type", value = "tv")
    public interface TypeHeaderApi {
        @GetMapping("/h")
        String h();
    }

    private HttpRequestDefinition solve(Class<?> type, String methodName, Object[] args,
                                        Map<String, Object> ctx) {
        Method method = Arrays.stream(type.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
        HttpDefinitionSolver solver = new HttpDefinitionSolver();
        solver.set(type, null, method, args, ctx);
        solver.solve();
        return solver.getHttpRequestDefinition();
    }

    private Map<String, Object> base(String url) {
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("baseUrl", url);
        return ctx;
    }

    @Test
    void missingMappingPathUsesControllerRootNotNull() {
        assertEquals("/api", solve(RelativeApi.class, "root", new Object[0], null)
                .getHttpRequestLine().getUrl());
        assertEquals("http://localhost:9000/api",
                solve(RelativeApi.class, "root", new Object[0], base("http://localhost:9000"))
                        .getHttpRequestLine().getUrl());
    }

    @Test
    void absoluteRestControllerWithBaseUrlDoesNotConcatenateUrls() {
        String plain = solve(AbsoluteApi.class, "item", new Object[]{"a"}, null)
                .getHttpRequestLine().getUrl();
        assertEquals("https://prod.example.com/v1/items/a", plain);

        String overridden = solve(AbsoluteApi.class, "item", new Object[]{"a"},
                base("http://localhost:9000")).getHttpRequestLine().getUrl();
        assertEquals("http://localhost:9000/v1/items/a", overridden);

        String rootPost = solve(AbsoluteApi.class, "rootPost", new Object[0],
                base("http://localhost:9000")).getHttpRequestLine().getUrl();
        assertEquals("http://localhost:9000/v1", rootPost);
    }

    @Test
    void pathVariableIsUrlEncoded() {
        String url = solve(RelativeApi.class, "item", new Object[]{"a b/c+d中"},
                base("http://localhost:9000")).getHttpRequestLine().getUrl();
        assertEquals("http://localhost:9000/api/items/a%20b%2Fc%2Bd%E4%B8%AD", url);
    }

    @Test
    void staticAndParameterRequestHeadersCookiesAndRequestLine() {
        HttpRequestDefinition def = solve(RelativeApi.class, "headers",
                new Object[]{"pv", null, "s1"}, null);
        assertEquals("/api/headers", def.getHttpRequestLine().getUrl());
        HttpRequestHeader headers = def.getHttpRequestHeader();
        assertEquals("mv", headers.get("X-Method"));
        assertEquals("1", headers.get("X-One"));
        assertEquals("2", headers.get("X-Two"));
        assertEquals("pv", headers.get("X-Param"));
        assertEquals("dv", headers.get("X-Def"));
        assertEquals("sid=s1", headers.get("Cookie"));

        HttpRequestDefinition explicit = solve(RelativeApi.class, "explicit", new Object[0], null);
        assertEquals(RequestMethod.PUT, explicit.getHttpRequestLine().getRequestMethod());
        assertEquals("/api/explicit", explicit.getHttpRequestLine().getUrl());

        HttpRequestDefinition typeHeader = solve(TypeHeaderApi.class, "h", new Object[0], null);
        assertEquals("tv", typeHeader.getHttpRequestHeader().get("X-Type"));
        assertEquals("/api/h", typeHeader.getHttpRequestLine().getUrl());
    }

    @Test
    void requestBodyIsSerializedAsUtf8() {
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", "中文内容");
        HttpRequestDefinition def = solve(RelativeApi.class, "body", new Object[]{payload}, null);
        assertNotNull(def.getHttpRequestBody());
        byte[] bytes = def.getHttpRequestBody().getBody();
        assertNotNull(bytes);
        String expected = JsonUtil.toJson(payload);
        assertEquals(expected, new String(bytes, StandardCharsets.UTF_8));
        assertEquals("中文内容", JsonUtil.parseObject(new String(bytes, StandardCharsets.UTF_8))
                .get("name"));
        assertNull(def.getHttpRequestHeader().get("Content-Type"));
    }
}
