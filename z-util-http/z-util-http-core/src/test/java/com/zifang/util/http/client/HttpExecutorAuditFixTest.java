package com.zifang.util.http.client;

import com.sun.net.httpserver.HttpServer;
import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.pojo.HttpRequestBody;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestHeader;
import com.zifang.util.http.base.pojo.HttpRequestLine;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：二进制请求体不被 UTF-8 重编码破坏；显式 Content-Type 不被推断值覆盖。 */
class HttpExecutorAuditFixTest {

    private static final HttpExecutor executor = HttpExecutor.getDefault();
    private static HttpServer server;
    private static int port;
    private static final AtomicReference<byte[]> LAST_BODY = new AtomicReference<>();
    private static final AtomicReference<String> LAST_CT = new AtomicReference<>();

    @BeforeAll
    static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/echo", ex -> {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            ex.getRequestBody().transferTo(buf);
            LAST_BODY.set(buf.toByteArray());
            LAST_CT.set(ex.getRequestHeaders().getFirst("Content-Type"));
            String resp = Base64.getEncoder().encodeToString(buf.toByteArray())
                    + "|" + ex.getRequestHeaders().getFirst("Content-Type");
            byte[] out = resp.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @AfterAll
    static void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private HttpRequestDefinition def(byte[] body, String explicitContentType) {
        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine line = new HttpRequestLine();
        line.setRequestMethod(RequestMethod.POST);
        line.setUrl("http://127.0.0.1:" + port + "/echo");
        def.setHttpRequestLine(line);
        HttpRequestBody rb = new HttpRequestBody();
        rb.setBody(body);
        def.setHttpRequestBody(rb);
        if (explicitContentType != null) {
            HttpRequestHeader headers = new HttpRequestHeader();
            headers.put("Content-Type", explicitContentType);
            def.setHttpRequestHeader(headers);
        }
        return def;
    }

    @Test
    void binaryBodyBytesAreSentUnchanged() {
        byte[] body = {0, (byte) 0xFF, (byte) 0xFE, 0x41, 0x00, (byte) 0x80, 'Z', (byte) 0xC3};
        HttpExecutionResult result = executor.execute(def(body, null));
        assertTrue(result.isSuccess(), result.getError());
        assertArrayEquals(body, LAST_BODY.get(), "请求体必须保持原始字节，不能 UTF-8 解码再编码");
        String[] parts = result.getBody().split("\\|", 2);
        assertArrayEquals(body, Base64.getDecoder().decode(parts[0]));
        assertNotNull(parts[1]);
    }

    @Test
    void explicitContentTypeOverridesInferredJson() {
        byte[] json = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        HttpExecutionResult result = executor.execute(def(json, "application/vnd.custom+json"));
        assertTrue(result.isSuccess(), result.getError());
        assertEquals("application/vnd.custom+json", LAST_CT.get());
        assertTrue(result.getBody().endsWith("|application/vnd.custom+json"), result.getBody());
        assertArrayEquals(json, LAST_BODY.get());
    }

    @Test
    void inferredContentTypeStillAppliedWhenAbsent() {
        byte[] json = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        HttpExecutionResult result = executor.execute(def(json, null));
        assertTrue(result.isSuccess(), result.getError());
        assertNotNull(LAST_CT.get());
        assertTrue(LAST_CT.get().startsWith("application/json"), LAST_CT.get());
    }
}
