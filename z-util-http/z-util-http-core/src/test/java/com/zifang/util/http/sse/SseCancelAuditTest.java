package com.zifang.util.http.sse;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：cancel 必须关闭活跃 InputStream，解除阻塞读并停止回调。 */
class SseCancelAuditTest {

    private static final class BlockingStream extends InputStream {
        final CountDownLatch readStarted = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        volatile boolean closed;

        @Override
        public int read() throws IOException {
            return read(new byte[1], 0, 1);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            readStarted.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (closed) {
                throw new IOException("closed");
            }
            return -1;
        }

        @Override
        public void close() {
            closed = true;
            release.countDown();
        }
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<InputStream> response(InputStream body) {
        return (HttpResponse<InputStream>) Proxy.newProxyInstance(
                HttpResponse.class.getClassLoader(), new Class<?>[]{HttpResponse.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "statusCode" -> 200;
                    case "body" -> body;
                    case "headers" -> null;
                    case "previousResponse" -> null;
                    case "sslSession" -> null;
                    case "uri" -> null;
                    case "version" -> null;
                    default -> null;
                });
    }

    @Test
    void cancelClosesStreamBlockedAfterHeadersArrived() throws Exception {
        BlockingStream stream = new BlockingStream();
        List<String> events = new CopyOnWriteArrayList<>();
        SseStreamHandle handle = SseStreamHandle.start(
                CompletableFuture.completedFuture(response(stream)), System.currentTimeMillis(),
                ev -> events.add(String.valueOf(ev)));
        assertTrue(stream.readStarted.await(3, TimeUnit.SECONDS), "reader should enter blocking read");
        handle.cancel();
        assertTrue(handle.isCancelled());
        assertTrue(stream.closed, "cancel 必须关闭已到达响应头后活跃的 InputStream");
        // 等泵线程退出，确认不会补发错误事件
        Thread.sleep(150);
        assertTrue(events.isEmpty(), "取消后不应再回调任何事件");
    }

    @Test
    void cancelBeforeHeadersClosesLateArrivingStream() throws Exception {
        BlockingStream stream = new BlockingStream();
        // 模拟竞态：cancel 时底层 future.cancel 尚未生效，响应头随后到达
        CompletableFuture<HttpResponse<InputStream>> future = new CompletableFuture<>() {
            @Override
            public boolean cancel(boolean mayInterruptIfRunning) {
                return true;
            }
        };
        List<String> events = new CopyOnWriteArrayList<>();
        SseStreamHandle handle = SseStreamHandle.start(future, System.currentTimeMillis(), ev -> events.add(String.valueOf(ev)));
        handle.cancel();
        future.complete(response(stream));
        long deadline = System.currentTimeMillis() + 3000;
        while (!stream.closed && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(stream.closed, "响应头晚到时也应关闭流并退出");
        assertTrue(events.isEmpty(), "取消后晚到的响应不应触发任何事件");
    }
}
