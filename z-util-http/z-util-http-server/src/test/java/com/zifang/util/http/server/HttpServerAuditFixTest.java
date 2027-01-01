package com.zifang.util.http.server;

import com.sun.net.httpserver.HttpServer;
import com.zifang.util.http.base.define.GetMapping;
import com.zifang.util.http.base.define.PathVariable;
import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.define.RequestParam;
import com.zifang.util.http.base.define.RestController;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestLine;
import com.zifang.util.http.client.HttpExecutionResult;
import com.zifang.util.http.client.HttpExecutor;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：路由正则元字符转义、路径变量 URL 解码、重复 query 合并；服务端代理拦截 Object/抛错/按返回类型反序列化。 */
class HttpServerAuditFixTest {

    @RestController("/api")
    public static class RouteController {
        @GetMapping("/files/a+b(1)/{id}")
        public String file(@PathVariable("id") String id) {
            return id;
        }

        @GetMapping("/repeat")
        public String repeat(@RequestParam("tag") List<String> tags) {
            return String.join("|", tags);
        }
    }

    @RestController("/api")
    public static class BuilderController {
        @GetMapping("/files/a+b(1)/{id}")
        public String file(@PathVariable("id") String id) {
            return id;
        }

        @GetMapping("/repeat")
        public String repeat(@RequestParam("tag") String tags) {
            return tags;
        }
    }

    private HttpRequestDefinition request(String method, String url) {
        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine line = new HttpRequestLine();
        line.setRequestMethod(RequestMethod.valueOf(method));
        line.setUrl(url);
        def.setHttpRequestLine(line);
        return def;
    }

    @Test
    void routeRegexMetacharactersQuotedAndPathVariableDecoded() {
        HttpServerRequestHandler handler = new HttpServerRequestHandler(new RouteController());
        Object result = handler.handleRequest(request("GET",
                "http://localhost:8080/api/files/a+b(1)/hello%20world+z"));
        assertEquals("hello world+z", result);

        assertThrows(RuntimeException.class, () -> handler.handleRequest(request("GET",
                "http://localhost:8080/api/files/aab1/hello")));
    }

    @Test
    void repeatedQueryParametersAccumulate() {
        HttpServerRequestHandler handler = new HttpServerRequestHandler(new RouteController());
        Object result = handler.handleRequest(request("GET",
                "http://localhost:8080/api/repeat?tag=a&tag=b&tag=c"));
        assertEquals("a|b|c", result);
    }

    @Test
    void builderQuotesRoutesDecodesPathAndMergesQuery() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        HttpServerBuilder builder = HttpServerBuilder.bindPort(port)
                .proxy(new BuilderController()).start();
        try {
            String base = "http://127.0.0.1:" + port;
            HttpExecutionResult path = HttpExecutor.getDefault()
                    .executeByMethodUrl("GET", base + "/api/files/a+b(1)/hello%20world+z", null, null);
            assertTrue(path.isSuccess(), path.getError());
            assertEquals(200, path.getStatus());
            assertEquals("hello world+z", path.getBody().trim());

            HttpExecutionResult repeat = HttpExecutor.getDefault()
                    .executeByMethodUrl("GET", base + "/api/repeat?tag=a&tag=b&tag=c", null, null);
            assertTrue(repeat.isSuccess(), repeat.getError());
            assertEquals("a,b,c", repeat.getBody().trim());
        } finally {
            builder.stop();
        }
    }

    @RestController("/api")
    public interface RemoteApi {
        @GetMapping("/ok")
        String ok();

        @GetMapping("/fail")
        String fail();

        @GetMapping("/map")
        Map<String, Object> map();
    }

    @Test
    void serverInvocationHandlerObjectMethodsFailureAndTypedResult() throws Exception {
        Map<String, Object> ctx = new HashMap<>();
        HttpServerInvocationHandler objectHandler = new HttpServerInvocationHandler(RemoteApi.class, ctx);
        RemoteApi objectProxy = (RemoteApi) Proxy.newProxyInstance(
                RemoteApi.class.getClassLoader(), new Class<?>[]{RemoteApi.class}, objectHandler);
        Object obj = objectProxy;
        assertTrue(obj.toString().contains("HttpServerProxy"), obj.toString());
        assertEquals(obj.hashCode(), obj.hashCode());
        assertTrue(obj.equals(obj));
        assertFalse(obj.equals(new Object()));

        HttpServer raw = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = raw.getAddress().getPort();
        raw.createContext("/api/ok", ex -> {
            byte[] body = "ok-text".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        raw.createContext("/api/fail", ex -> {
            byte[] body = "boom-body".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(500, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        raw.createContext("/api/map", ex -> {
            byte[] body = "{\"k\":\"v\",\"n\":2}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        raw.start();
        try {
            Map<String, Object> liveCtx = new HashMap<>();
            liveCtx.put("baseUrl", "http://127.0.0.1:" + port);
            HttpServerInvocationHandler handler = new HttpServerInvocationHandler(RemoteApi.class, liveCtx);
            RemoteApi api = (RemoteApi) Proxy.newProxyInstance(
                    RemoteApi.class.getClassLoader(), new Class<?>[]{RemoteApi.class}, handler);
            assertEquals("ok-text", api.ok());

            RuntimeException ex = assertThrows(RuntimeException.class, api::fail);
            assertTrue(ex.getMessage().contains("500"), ex.getMessage());
            assertTrue(ex.getMessage().contains("boom-body"), ex.getMessage());

            Map<String, Object> map = api.map();
            assertEquals("v", map.get("k"));
            assertEquals(2, ((Number) map.get("n")).intValue());
        } finally {
            raw.stop(0);
        }
    }
}
