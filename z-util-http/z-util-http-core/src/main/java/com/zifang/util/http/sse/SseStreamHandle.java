package com.zifang.util.http.sse;

import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.client.HttpExecutionResult;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * SSE 流句柄 - sendSse 的返回值，调用方持有它即可控制流的生命周期。
 * <p>
 * JDK HttpClient + 自研 {@link SseParser} 路线：响应头到达后，后台线程把
 * 字节流喂给解析器，每完成一帧回调 onEvent；{@link #cancel()} 主动断开
 * （幂等，流已结束/失败后再调是无害 no-op）。
 */
public class SseStreamHandle {

    private final CompletableFuture<HttpResponse<InputStream>> future;
    private Thread readerThread;
    private volatile InputStream activeStream;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    private SseStreamHandle(CompletableFuture<HttpResponse<InputStream>> future, Thread readerThread) {
        this.future = future;
        this.readerThread = readerThread;
    }

    /** 正常启动的句柄：后台泵线程已开始消费流 */
    public static SseStreamHandle start(CompletableFuture<HttpResponse<InputStream>> future,
                                        long startMillis, Consumer<HttpExecutionResult> onEvent) {
        SseStreamHandle handle = new SseStreamHandle(future, null);
        Thread reader = new Thread(() -> handle.pump(startMillis, onEvent), "z-sse-reader");
        reader.setDaemon(true);
        handle.readerThread = reader;
        reader.start();
        return handle;
    }

    /** 初始化失败时的空句柄（cancel 为无害 no-op） */
    public static SseStreamHandle finished() {
        return new SseStreamHandle(null, null);
    }

    private void pump(long startMillis, Consumer<HttpExecutionResult> onEvent) {
        HttpResponse<InputStream> response;
        try {
            response = future.join();
        } catch (Exception e) {
            if (cancelled.get()) {
                return;
            }
            HttpExecutionResult err = HttpExecutionResult.fail("SSE failure: " + e.getMessage(), e);
            err.setStatus(0);
            err.setSource("SSE");
            safeAccept(onEvent, err);
            return;
        }
        if (cancelled.get()) {
            closeQuietly(response.body());
            return;
        }
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            HttpExecutionResult err = HttpExecutionResult.fail("SSE failure: HTTP " + status, (Throwable) null);
            err.setStatus(status);
            err.setSource("SSE");
            safeAccept(onEvent, err);
            closeQuietly(response.body());
            return;
        }
        SseParser parser = new SseParser();
        InputStream stream = response.body();
        activeStream = stream;
        try (InputStream in = stream) {
            if (cancelled.get()) {
                return;
            }
            byte[] buf = new byte[4096];
            while (!cancelled.get()) {
                int n = in.read(buf);
                if (n < 0) {
                    break;
                }
                List<SseEvent> events = parser.feed(buf, 0, n);
                for (SseEvent ev : events) {
                    HttpExecutionResult item = HttpExecutionResult.sseEvent(ev.event(), ev.data());
                    item.setDurationMs(System.currentTimeMillis() - startMillis);
                    item.setSource("SSE");
                    safeAccept(onEvent, item);
                }
            }
            // 取消路径不再补发残帧；自然结束路径补发未以空行收尾的残帧
            if (!cancelled.get()) {
                for (SseEvent ev : parser.finish()) {
                    HttpExecutionResult item = HttpExecutionResult.sseEvent(ev.event(), ev.data());
                    item.setDurationMs(System.currentTimeMillis() - startMillis);
                    item.setSource("SSE");
                    safeAccept(onEvent, item);
                }
            }
        } catch (IOException e) {
            if (!cancelled.get()) {
                HttpExecutionResult err = HttpExecutionResult.fail("SSE failure: " + e.getMessage(), e);
                err.setStatus(status);
                err.setSource("SSE");
                safeAccept(onEvent, err);
            }
        } finally {
            activeStream = null;
        }
    }

    private static void safeAccept(Consumer<HttpExecutionResult> onEvent, HttpExecutionResult item) {
        try {
            onEvent.accept(item);
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(SseStreamHandle.class)
                    .warn("SSE onEvent callback threw, event type={}", item.getBody(), e);
        }
    }

    /**
     * 取消流：断开连接、停止回调（幂等）。
     */
    public void cancel() {
        cancelled.set(true);
        // 响应头到达后 future 已完成，cancel 无法中断正在阻塞读取的 body，必须显式关闭流
        InputStream stream = activeStream;
        if (stream != null) {
            closeQuietly(stream);
        }
        if (future != null) {
            future.cancel(true);
        }
        if (readerThread != null && readerThread != Thread.currentThread()) {
            readerThread.interrupt();
        }
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // ignore
        }
    }
}
