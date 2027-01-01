package com.zifang.util.devops.nexus;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * NexusComponentManager 分页、参数编码、GAV 空值安全与并发删除计数测试（本地 HttpServer 桩）。
 */
public class NexusComponentManagerPaginationTest {

    private HttpServer server;
    private final List<String> searchQueries = Collections.synchronizedList(new ArrayList<>());
    private final List<String> deletePaths = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger pageRequests = new AtomicInteger();

    @BeforeEach
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/service/rest/v1/search", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            searchQueries.add(query == null ? "" : query);
            int page = pageRequests.incrementAndGet();
            String body;
            if (query != null && query.contains("repository=loop-repo")) {
                body = "{\"items\":[],\"continuationToken\":\"loop\"}";
            } else if (query != null && query.contains("continuationToken=tok%2F2")) {
                body = "{\"items\":[{\"id\":\"c2\",\"repository\":\"maven-releases\","
                        + "\"group\":\"g\",\"name\":\"a\",\"version\":\"2\"}]}";
            } else if (query != null && query.contains("continuationToken=first")) {
                body = "{\"items\":[{\"id\":\"nullgroup\",\"repository\":\"maven-releases\","
                        + "\"name\":\"ng\",\"version\":\"1\"}]}";
            } else {
                body = "{\"items\":[{\"id\":\"c1\",\"repository\":\"maven-releases\","
                        + "\"group\":\"g\",\"name\":\"a\",\"version\":\"1\"}],"
                        + "\"continuationToken\":\"tok/2\"}";
            }
            respond(exchange, 200, body);
        });
        server.createContext("/service/rest/v1/components/", exchange -> {
            deletePaths.add(exchange.getRequestURI().getRawPath());
            if ("DELETE".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            } else {
                respond(exchange, 405, "");
            }
        });
        server.start();
    }

    @AfterEach
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private NexusComponentManager manager() {
        return new NexusComponentManager(
                "http://127.0.0.1:" + server.getAddress().getPort(), "u", "p");
    }

    @Test
    public void searchFollowsContinuationTokenAcrossPagesAndEncodesParams() {
        List<Component> all = manager().search("repo name");
        assertEquals(2, all.size(), all.toString());
        assertEquals("c1", all.get(0).getId());
        assertEquals("c2", all.get(1).getId());
        assertEquals(2, searchQueries.size());
        assertTrue(searchQueries.get(0).contains("repository=repo+name"), searchQueries.get(0));
        assertTrue(searchQueries.get(1).contains("continuationToken=tok%2F2"), searchQueries.get(1));
    }

    @Test
    public void searchStopsWhenServerRepeatsSameToken() {
        List<Component> all = manager().search("loop-repo");
        assertNotNull(all);
        // 第一次请求返回 continuationToken=loop，第二次请求携带 loop 后又返回 loop → 应停止
        assertEquals(2, searchQueries.size(), searchQueries.toString());
    }

    @Test
    public void findByGavIsNullSafeAndSupportsTwoPages() {
        NexusComponentManager manager = manager();
        Component found = manager.findByGav("g", "a", "2");
        assertNotNull(found);
        assertEquals("c2", found.getId());
        assertTrue(manager.checkExistGav("g", "a", "2"));
        assertFalse(manager.checkExistGav("g", "a", "9"));
    }

    @Test
    public void deleteEncodesIdAndCountsSuccessConcurrently() throws Exception {
        NexusComponentManager manager = manager();
        int n = 12;
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    Component c = new Component();
                    c.setId("id/" + index);
                    manager.delete(c);
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(n, deletePaths.size());
        assertTrue(deletePaths.stream().anyMatch(p -> p.contains("id%2F0")), deletePaths.toString());

        Field field = NexusComponentManager.class.getDeclaredField("successDeleteTotal");
        field.setAccessible(true);
        Object counter = field.get(manager);
        assertEquals(n, ((java.util.concurrent.atomic.AtomicInteger) counter).get());
    }
}
