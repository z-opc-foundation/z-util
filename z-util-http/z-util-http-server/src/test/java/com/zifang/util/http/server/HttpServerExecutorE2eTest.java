package com.zifang.util.http.server;

import com.zifang.util.http.base.define.DeleteMapping;
import com.zifang.util.http.base.define.GetMapping;
import com.zifang.util.http.base.define.PatchMapping;
import com.zifang.util.http.base.define.PostMapping;
import com.zifang.util.http.base.define.PathVariable;
import com.zifang.util.http.base.define.RequestBody;
import com.zifang.util.http.base.define.RequestParam;
import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.define.RestController;
import com.zifang.util.http.base.pojo.HttpRequestBody;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestLine;
import com.zifang.util.http.client.HttpExecutor;
import com.zifang.util.http.client.HttpExecutionResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自家 client ↔ 自家 server 全链路闭环：HttpExecutor 各入口（method-url / curl / definition-json /
 * async）真实走 socket 打 HttpServerBuilder 起的服务，遍历 路径变量 / 查询参数 / JSON body 绑定 /
 * 多方法路由 / 500 传播 / trace 全链路（client MDC 注入 → server 续接 → 响应回传 X-Trace-Id）。
 * 零出网：双方都是本仓构件。
 */
public class HttpServerExecutorE2eTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    private static HttpServerBuilder server;
    private static int port;

    @RestController("/api")
    public static class Api {
        @GetMapping("/users/{id}")
        public String user(@PathVariable("id") long id, @RequestParam("name") String name) {
            return id + ":" + name;
        }

        @PostMapping("/items/{id}")
        public String create(@PathVariable("id") String id, @RequestBody Item item) {
            return "post:" + id + ":" + item.name + ":" + item.qty;
        }

        @PatchMapping("/items/{id}")
        public String patch(@PathVariable("id") String id, @RequestBody Item item) {
            return "patch:" + id + ":" + item.name + ":" + item.qty;
        }

        @DeleteMapping("/items/{id}")
        public String del(@PathVariable("id") String id) {
            return "del:" + id;
        }

        @GetMapping("/boom")
        public String boom() {
            throw new IllegalStateException("boom-msg");
        }
    }

    public static class Item {
        public String name;
        public int qty;
    }

    @BeforeAll
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        server = HttpServerBuilder.bindPort(port).proxy(new Api()).start();
    }

    @AfterAll
    public static void stop() {
        if (server != null) server.stop();
    }

    private static String base() {
        return "http://127.0.0.1:" + port;
    }

    private static String headerValue(HttpExecutionResult r, String name) {
        return r.getHeaders().entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue)
                .findFirst().orElse(null);
    }

    @Test
    public void getPathVariableAndQueryParamViaExecutor() {
        HttpExecutionResult r = HttpExecutor.getDefault()
                .executeByMethodUrl("GET", base() + "/api/users/77?name=bob", null, null);
        assertTrue(r.isSuccess(), r.getError());
        assertEquals("77:bob", r.getBody().trim());
    }

    @Test
    public void postJsonBodyViaCurlEntry() {
        String curl = "curl -X POST '" + base() + "/api/items/A1' "
                + "-H 'Content-Type: application/json' "
                + "-d '{\"name\":\"apple\",\"qty\":3}'";
        HttpExecutionResult r = HttpExecutor.getDefault().executeByCurl(curl);
        assertTrue(r.isSuccess(), r.getError());
        assertEquals("post:A1:apple:3", r.getBody().trim());
    }

    @Test
    public void patchJsonBodyViaTypedDefinition() {
        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine rl = new HttpRequestLine();
        rl.setRequestMethod(RequestMethod.PATCH);
        rl.setUrl(base() + "/api/items/B2");
        def.setHttpRequestLine(rl);
        HttpRequestBody b = new HttpRequestBody();
        b.setBody("{\"name\":\"pear\",\"qty\":9}".getBytes(StandardCharsets.UTF_8));
        def.setHttpRequestBody(b);

        HttpExecutionResult r = HttpExecutor.getDefault().execute(def);
        assertTrue(r.isSuccess(), r.getError());
        assertEquals("patch:B2:pear:9", r.getBody().trim());
    }

    @Test
    public void deleteViaAsyncEntry() throws Exception {
        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine rl = new HttpRequestLine();
        rl.setRequestMethod(RequestMethod.DELETE);
        rl.setUrl(base() + "/api/items/C3");
        def.setHttpRequestLine(rl);
        CompletableFuture<HttpExecutionResult> future = HttpExecutor.getDefault().sendAsync(def);
        HttpExecutionResult r = future.get(5, TimeUnit.SECONDS);
        assertNotNull(r);
        assertTrue(r.isSuccess(), r.getError());
        assertEquals("del:C3", r.getBody().trim());
    }

    @Test
    public void handlerExceptionPropagatesAs500WithMessage() {
        HttpExecutionResult r = HttpExecutor.getDefault()
                .executeByMethodUrl("GET", base() + "/api/boom", null, null);
        assertEquals(500, r.getStatus());
        assertTrue(r.getBody().contains("boom-msg"), r.getBody());
    }

    @Test
    public void traceContextFlowsEndToEnd() {
        MDC.put("traceparent",
                "00-" + TRACE_ID + "-00f067aa0ba902b7-01");
        try {
            HttpExecutionResult r = HttpExecutor.getDefault()
                    .executeByMethodUrl("GET", base() + "/api/users/1?name=x", null, null);
            assertTrue(r.isSuccess(), r.getError());
            assertEquals(TRACE_ID, headerValue(r, "X-Trace-Id"),
                    "client MDC 注入的 traceparent 应被 server 续接并回传同 traceId");
            assertNotNull(headerValue(r, "X-Span-Id"));
        } finally {
            MDC.clear();
        }
    }
}
