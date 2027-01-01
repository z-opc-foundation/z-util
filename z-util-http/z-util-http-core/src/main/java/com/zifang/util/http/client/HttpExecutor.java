package com.zifang.util.http.client;

import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.pojo.HttpRequestBody;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestHeader;
import com.zifang.util.http.base.pojo.HttpRequestLine;
import com.zifang.util.http.parser.curl.CurlParser;
import com.zifang.util.http.sse.SseParser;
import com.zifang.util.http.sse.SseStreamHandle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 统一 HTTP 执行器 - z-util-http 的核心执行入口。
 * <p>
 * 底层为 JDK 17 自带的 {@link java.net.http.HttpClient}（HTTP/1.1、HTTP/2、
 * 连接复用内建），不再依赖 OkHttp。OkHttp 有而 JDK 没有的部分由本类补齐：
 * <ul>
 *   <li>read/write 级超时 —— JDK 只有 connectTimeout（client 级）与请求整体
 *       timeout：本类把 readTimeout 映射为请求级总超时；writeTimeout 通过包装
 *       {@link HttpRequest.BodyPublisher} 独立计时写阶段（订阅开始到 body 全部交给
 *       客户端发送缓冲），超时即取消请求，不再把慢响应误判为写超时；无 body
 *       的请求只受 readTimeout 约束</li>
 *   <li>SSE —— JDK 无 EventSource：{@link #sendSse} 基于
 *       {@code BodyHandlers.ofInputStream()} + 自研 {@link SseParser}
 *       （规范级：增量字节/半帧/UTF-8 边界/多行 data/心跳注释/id-retry 状态）</li>
 *   <li>multipart/form-data 上传 —— JDK 无内建：{@link #sendUpload} 手工按
 *       RFC 7578 编码</li>
 *   <li>重定向链 —— JDK 不暴露中间跳转记录：{@code redirectChain} 不再填充</li>
 * </ul>
 * 对外 API 与 OkHttp 时代完全一致：4 个入口（definition / curl / method+url /
 * definition JSON）× 4 种模式（send / sendAsync / sendSse / sendUpload）。
 */
public class HttpExecutor {

    private static final Logger log = LoggerFactory.getLogger(HttpExecutor.class);

    /** 共享 HttpClient（连接复用内建） */
    private static final HttpClient DEFAULT_CLIENT = buildClient(10, 60, 10, TimeUnit.SECONDS);

    private static final HttpExecutor DEFAULT = new HttpExecutor();

    private final HttpClient client;

    /** 每请求总超时（OkHttp readTimeout 的近似映射）；null 表示用 JDK 默认（无限） */
    private final Duration requestTimeout;

    /** 写阶段超时（仅对携带请求体的请求生效；写阶段独立计时，不占用读超时预算）。 */
    private final Duration writeTimeout;

    /** 写阶段超时看门狗（守护线程，定时器只在请求生命周期内短暂存活）。 */
    private static final ScheduledExecutorService WRITE_TIMER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "z-util-http-write-timeout");
                t.setDaemon(true);
                return t;
            });

    public HttpExecutor() {
        this.client = DEFAULT_CLIENT;
        this.requestTimeout = Duration.ofSeconds(60);
        this.writeTimeout = null;
    }

    /**
     * 自定义超时构造 - 分钟级 SSE 长流等场景用。
     * connectTimeout 进 client；readTimeout 映射为请求级总超时；
     * writeTimeout 独立约束写阶段（body 交付完成前超时即取消），读超时预算在写预算之外。
     */
    public HttpExecutor(long connectTimeout, long readTimeout, long writeTimeout, TimeUnit unit) {
        if (connectTimeout <= 0 || readTimeout <= 0 || writeTimeout <= 0) {
            throw new IllegalArgumentException("超时参数必须为正数");
        }
        this.client = buildClient(connectTimeout, readTimeout, writeTimeout, unit);
        this.requestTimeout = Duration.ofMillis(unit.toMillis(readTimeout));
        this.writeTimeout = Duration.ofMillis(unit.toMillis(writeTimeout));
    }

    /**
     * 计算请求级 timeout：无 body 用 readTimeout；有 body 且配置 writeTimeout 时
     * 给写阶段单独预留预算（requestTimeout + writeTimeout），写超时由看门狗独立判定。
     */
    private Duration effectiveTimeout(boolean carriesBody) {
        if (!carriesBody || writeTimeout == null) {
            return requestTimeout;
        }
        if (requestTimeout == null) {
            return null;
        }
        return requestTimeout.plus(writeTimeout);
    }

    private static HttpClient buildClient(long connectTimeout, long readTimeout, long writeTimeout, TimeUnit unit) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(unit.toMillis(connectTimeout)))
                // JDK 自动跟随重定向（与 OkHttp 默认一致）
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    // =================================================================
    // 4 个入口
    // =================================================================

    public static HttpExecutor getDefault() {
        return DEFAULT;
    }

    /**
     * 入口1: 直接拿 HttpRequestDefinition 跑（最常用）
     */
    public HttpExecutionResult execute(HttpRequestDefinition def) {
        long start = System.currentTimeMillis();
        try {
            AtomicReference<BodyWriteTracker> tracker = new AtomicReference<>();
            HttpRequest req = buildRequest(def, false, tracker);
            return doCall(req, "DEFINITION", start, tracker.get());
        } catch (Exception e) {
            log.error("Execute failed", e);
            return HttpExecutionResult.fail("Execute failed: " + e.getMessage(), e);
        }
    }

    /**
     * 入口2: curl 字符串直接跑（CurlParser → HttpRequestDefinition → execute）
     */
    public HttpExecutionResult executeByCurl(String curlCommand) {
        try {
            HttpRequestDefinition def = CurlParser.parse(curlCommand);
            HttpExecutionResult r = execute(def);
            r.setSource("CURL");
            return r;
        } catch (Exception e) {
            return HttpExecutionResult.fail("Curl parse/execute failed: " + e.getMessage(), e);
        }
    }

    // =================================================================
    // 4 种执行模式
    // =================================================================

    /**
     * 入口3: 用 method+url 直接跑（最快路径）
     */
    public HttpExecutionResult executeByMethodUrl(String method, String url,
                                                  Map<String, String> headers, String body) {
        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine rl = new HttpRequestLine();
        try {
            rl.setRequestMethod(RequestMethod.valueOf(method == null ? "GET" : method.toUpperCase()));
        } catch (Exception e) {
            rl.setRequestMethod(RequestMethod.GET);
        }
        rl.setUrl(url);
        def.setHttpRequestLine(rl);

        if (headers != null && !headers.isEmpty()) {
            HttpRequestHeader hh = new HttpRequestHeader();
            for (Map.Entry<String, String> e : headers.entrySet()) hh.put(e.getKey(), e.getValue());
            def.setHttpRequestHeader(hh);
        }
        if (body != null && !body.isEmpty()) {
            HttpRequestBody b = new HttpRequestBody();
            b.setBody(body.getBytes(StandardCharsets.UTF_8));
            def.setHttpRequestBody(b);
        }

        HttpExecutionResult r = execute(def);
        r.setSource("METHOD_URL");
        return r;
    }

    /**
     * 入口4: 用 JSON 字符串形式的 HttpRequestDefinition 跑（适合 RPC 调度）
     */
    public HttpExecutionResult executeByDefinitionJson(String json) {
        try {
            HttpRequestDefinition def = com.zifang.util.json.JsonUtil.fromJson(json, HttpRequestDefinition.class);
            if (def == null) {
                return HttpExecutionResult.fail("Definition JSON parse to null", "PARSE_ERROR");
            }
            return execute(def);
        } catch (Exception e) {
            return HttpExecutionResult.fail("Definition JSON parse/execute failed: " + e.getMessage(), e);
        }
    }

    /**
     * 同步
     */
    public HttpExecutionResult send(HttpRequestDefinition def) {
        return execute(def);
    }

    /**
     * 异步
     */
    public CompletableFuture<HttpExecutionResult> sendAsync(HttpRequestDefinition def) {
        // 异步在公共池线程执行：提交时捕获 MDC（traceparent/grayTag 等），
        // 否则 worker 线程拿不到调用方上下文，出站头会丢。
        final Map<String, String> captured = MDC.getCopyOfContextMap();
        return CompletableFuture.supplyAsync(() -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            if (captured != null) {
                MDC.setContextMap(captured);
            } else {
                MDC.clear();
            }
            try {
                return execute(def);
            } finally {
                if (previous != null) {
                    MDC.setContextMap(previous);
                } else {
                    MDC.clear();
                }
            }
        });
    }

    /**
     * SSE 流 - 持续回调直到连接关闭。
     * 基于 JDK HttpClient 流式响应 + 自研 {@link SseParser}（规范级容错解析），
     * 返回 {@link SseStreamHandle}，调用方可随时 cancel() 取消流；
     * 回调内抛出的异常会记 log.warn（不再静默吞掉），失败/关闭事件同样经 onEvent 送达。
     */
    public SseStreamHandle sendSse(HttpRequestDefinition def, Consumer<HttpExecutionResult> onEvent) {
        long start = System.currentTimeMillis();
        try {
            HttpRequest req = buildRequest(def, true, null);
            CompletableFuture<HttpResponse<InputStream>> future =
                    client.sendAsync(req, HttpResponse.BodyHandlers.ofInputStream());
            return SseStreamHandle.start(future, start, onEvent);
        } catch (Exception e) {
            HttpExecutionResult err = HttpExecutionResult.fail("SSE init failed: " + e.getMessage(), e);
            err.setSource("SSE");
            onEvent.accept(err);
            return SseStreamHandle.finished();
        }
    }

    /**
     * 文件上传（multipart/form-data，RFC 7578 手工编码）
     */
    public HttpExecutionResult sendUpload(HttpRequestDefinition def, String fileField, File file) {
        long start = System.currentTimeMillis();
        try {
            String boundary = "z-util-" + Long.toHexString(System.nanoTime());
            byte[] body = encodeMultipart(boundary, def, fileField, file);

            BodyWriteTracker tracker = writeTimeout == null ? null
                    : new BodyWriteTracker(HttpRequest.BodyPublishers.ofByteArray(body), writeTimeout);
            HttpRequest.Builder rb = HttpRequest.newBuilder()
                    .uri(URI.create(def.getHttpRequestLine().getUrl()))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .method("POST", tracker != null
                            ? tracker : HttpRequest.BodyPublishers.ofByteArray(body));
            Duration timeout = effectiveTimeout(true);
            if (timeout != null) {
                rb.timeout(timeout);
            }
            if (def.getHttpRequestHeader() != null) {
                for (Map.Entry<String, String> e : def.getHttpRequestHeader().entrySet()) {
                    rb.setHeader(e.getKey(), e.getValue());
                }
            }
            applyTraceHeaders(rb, def.getHttpRequestHeader());
            return doCall(rb.build(), "UPLOAD", start, tracker);
        } catch (Exception e) {
            return HttpExecutionResult.fail("Upload failed: " + e.getMessage(), e);
        }
    }

    // =================================================================
    // 内部
    // =================================================================

    private HttpRequest buildRequest(HttpRequestDefinition def, boolean forSse,
                                     AtomicReference<BodyWriteTracker> trackerRef) {
        String url = def.getHttpRequestLine() == null ? null : def.getHttpRequestLine().getUrl();
        if (url == null || url.isEmpty()) {
            throw new IllegalArgumentException("HttpRequestDefinition.url is required");
        }
        RequestMethod m = def.getHttpRequestLine().getRequestMethod();
        String method = m == null ? "GET" : m.name();

        HttpRequest.Builder rb = HttpRequest.newBuilder().uri(URI.create(url));

        boolean bodyMethod = "POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method)
                || "PATCH".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method);
        String contentType = null;
        byte[] payload = null;
        if (def.getHttpRequestBody() != null && def.getHttpRequestBody().getBody() != null && bodyMethod) {
            // 保留原始字节：不再按 UTF-8 解码后重编码，避免二进制/非 UTF-8 body 被破坏
            payload = def.getHttpRequestBody().getBody();
            contentType = detectContentType(payload);
        } else if (bodyMethod) {
            // 与 OkHttp 时代一致：POST/PUT/PATCH/DELETE 无 body 时回退 0 字节 body
            payload = new byte[0];
        }

        if (forSse) {
            rb.header("Accept", "text/event-stream");
            rb.header("Cache-Control", "no-cache");
        }

        if (payload != null) {
            // 推断的 Content-Type 先设置，调用方显式传入的请求头随后覆盖（setHeader 大小写不敏感）
            if (contentType != null) {
                rb.setHeader("Content-Type", contentType);
            }
            HttpRequest.BodyPublisher publisher = HttpRequest.BodyPublishers.ofByteArray(payload);
            if (payload.length > 0 && writeTimeout != null && trackerRef != null) {
                BodyWriteTracker tracker = new BodyWriteTracker(publisher, writeTimeout);
                trackerRef.set(tracker);
                publisher = tracker;
            }
            rb.method(method, publisher);
        } else {
            rb.method(method, HttpRequest.BodyPublishers.noBody());
        }

        if (def.getHttpRequestHeader() != null) {
            for (Map.Entry<String, String> e : def.getHttpRequestHeader().entrySet()) {
                rb.setHeader(e.getKey(), e.getValue());
            }
        }
        applyTraceHeaders(rb, def.getHttpRequestHeader());
        Duration timeout = effectiveTimeout(payload != null && payload.length > 0);
        if (timeout != null) {
            rb.timeout(timeout);
        }
        return rb.build();
    }

    /**
     * 出站自动透传 W3C traceparent 与全链路灰度标签。
     * <p>从 MDC 取（z-util-core TraceContextHolder / GrayContext 绑定上下文时写入），
     * http-core 不依赖 z-util-core，保持对外 SDK 依赖面最小；调用方显式传入的头优先。
     */
    private static void applyTraceHeaders(HttpRequest.Builder rb, Map<String, String> headers) {
        if (headers == null || !containsHeader(headers, "traceparent")) {
            String traceparent = MDC.get("traceparent");
            if (traceparent != null && !traceparent.isEmpty()) {
                rb.header("traceparent", traceparent);
            }
        }
        if (headers == null || !containsHeader(headers, "X-Gray-Tag")) {
            String grayTag = MDC.get("grayTag");
            if (grayTag != null && !grayTag.isEmpty()) {
                rb.header("X-Gray-Tag", grayTag);
            }
        }
    }

    private static boolean containsHeader(Map<String, String> headers, String name) {
        for (String k : headers.keySet()) {
            if (name.equalsIgnoreCase(k)) return true;
        }
        return false;
    }

    private HttpExecutionResult doCall(HttpRequest req, String source, long start,
                                       BodyWriteTracker tracker) throws IOException {
        try {
            HttpResponse<byte[]> res = sendRequest(req, tracker);
            Map<String, String> headers = new LinkedHashMap<>();
            res.headers().map().forEach((name, values) -> {
                if (!values.isEmpty()) headers.put(name, values.get(0));
            });
            String body = res.body() == null ? "" : new String(res.body(), StandardCharsets.UTF_8);
            HttpExecutionResult r = HttpExecutionResult.ok(res.statusCode(), headers, body,
                    System.currentTimeMillis() - start);
            r.setSource(source);
            return r;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("HTTP call interrupted", e);
        }
    }

    private HttpResponse<byte[]> sendRequest(HttpRequest req, BodyWriteTracker tracker)
            throws IOException, InterruptedException {
        if (tracker == null) {
            return client.send(req, HttpResponse.BodyHandlers.ofByteArray());
        }
        CompletableFuture<HttpResponse<byte[]>> actual =
                client.sendAsync(req, HttpResponse.BodyHandlers.ofByteArray());
        tracker.bind(actual);
        try {
            return actual.get();
        } catch (CancellationException e) {
            if (tracker.timedOut()) {
                throw new HttpTimeoutException("HTTP request body write timed out after "
                        + tracker.timeout.toMillis() + "ms");
            }
            throw new IOException("HTTP call cancelled", e);
        } catch (ExecutionException e) {
            if (tracker.timedOut()) {
                throw new HttpTimeoutException("HTTP request body write timed out after "
                        + tracker.timeout.toMillis() + "ms");
            }
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException(cause.getMessage(), cause);
        } finally {
            tracker.finish();
        }
    }

    /**
     * 写阶段超时看门狗：包装 BodyPublisher，订阅开始计时，body 完整交付给
     * HttpClient 后解除；超时仍未交付则取消请求。
     */
    static final class BodyWriteTracker implements HttpRequest.BodyPublisher {
        private final HttpRequest.BodyPublisher delegate;
        final Duration timeout;
        private final AtomicBoolean subscribed = new AtomicBoolean();
        private final AtomicBoolean armed = new AtomicBoolean();
        private final AtomicBoolean done = new AtomicBoolean();
        private final AtomicReference<CompletableFuture<HttpResponse<byte[]>>> future =
                new AtomicReference<>();
        private volatile boolean timedOut;
        private volatile ScheduledFuture<?> timer;

        BodyWriteTracker(HttpRequest.BodyPublisher delegate, Duration timeout) {
            this.delegate = delegate;
            this.timeout = timeout;
        }

        @Override
        public long contentLength() {
            return delegate.contentLength();
        }

        @Override
        public void subscribe(Flow.Subscriber<? super ByteBuffer> subscriber) {
            subscribed.set(true);
            delegate.subscribe(new Flow.Subscriber<>() {
                @Override
                public void onSubscribe(Flow.Subscription subscription) {
                    subscriber.onSubscribe(new Flow.Subscription() {
                        @Override
                        public void request(long n) {
                            subscription.request(n);
                        }

                        @Override
                        public void cancel() {
                            subscription.cancel();
                        }
                    });
                    arm();
                }

                @Override
                public void onNext(ByteBuffer item) {
                    subscriber.onNext(item);
                }

                @Override
                public void onError(Throwable throwable) {
                    finish();
                    subscriber.onError(throwable);
                }

                @Override
                public void onComplete() {
                    finish();
                    subscriber.onComplete();
                }
            });
        }

        void bind(CompletableFuture<HttpResponse<byte[]>> actual) {
            future.set(actual);
            if (timedOut) {
                actual.cancel(true);
            }
            arm();
        }

        private void arm() {
            if (!subscribed.get() || future.get() == null) {
                return;
            }
            if (!armed.compareAndSet(false, true)) {
                return;
            }
            timer = WRITE_TIMER.schedule(() -> {
                if (!done.get()) {
                    timedOut = true;
                    CompletableFuture<HttpResponse<byte[]>> actual = future.get();
                    if (actual != null) {
                        actual.cancel(true);
                    }
                }
            }, timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (done.get()) {
                timer.cancel(false);
            }
        }

        void finish() {
            done.set(true);
            ScheduledFuture<?> t = timer;
            if (t != null) {
                t.cancel(false);
            }
        }

        boolean timedOut() {
            return timedOut;
        }
    }

    private String detectContentType(String body) {
        if (body == null) return "text/plain; charset=utf-8";
        String trimmed = body.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return "application/json; charset=utf-8";
        if (trimmed.startsWith("<")) return "application/xml; charset=utf-8";
        return "text/plain; charset=utf-8";
    }

    /** 按 body 前缀判断类型；只解码前 64 字节做嗅探，不改写原始字节。 */
    private String detectContentType(byte[] body) {
        if (body == null || body.length == 0) return "text/plain; charset=utf-8";
        int n = Math.min(body.length, 64);
        String head = new String(body, 0, n, StandardCharsets.UTF_8).trim();
        if (head.startsWith("{") || head.startsWith("[")) return "application/json; charset=utf-8";
        if (head.startsWith("<")) return "application/xml; charset=utf-8";
        return "text/plain; charset=utf-8";
    }

    /** RFC 7578 multipart/form-data 编码（字段 + 单文件） */
    private static byte[] encodeMultipart(String boundary, HttpRequestDefinition def,
                                          String fileField, File file) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] crlf = "\r\n".getBytes(StandardCharsets.UTF_8);
        String dashBoundary = "--" + boundary;

        if (def.getHttpRequestBody() != null && def.getHttpRequestBody().getBody() != null) {
            String text = new String(def.getHttpRequestBody().getBody(), StandardCharsets.UTF_8);
            if (text.startsWith("{") && text.endsWith("}")) {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) (Map) com.zifang.util.json.JsonUtil.parseObject(text);
                if (map != null) {
                    for (Map.Entry<String, Object> e : map.entrySet()) {
                        out.write(dashBoundary.getBytes(StandardCharsets.UTF_8));
                        out.write(crlf);
                        out.write(("Content-Disposition: form-data; name=\"" + e.getKey() + "\"")
                                .getBytes(StandardCharsets.UTF_8));
                        out.write(crlf);
                        out.write(crlf);
                        out.write(String.valueOf(e.getValue() == null ? "" : e.getValue())
                                .getBytes(StandardCharsets.UTF_8));
                        out.write(crlf);
                    }
                }
            }
        }

        out.write(dashBoundary.getBytes(StandardCharsets.UTF_8));
        out.write(crlf);
        out.write(("Content-Disposition: form-data; name=\"" + fileField + "\"; filename=\""
                + file.getName() + "\"").getBytes(StandardCharsets.UTF_8));
        out.write(crlf);
        out.write("Content-Type: application/octet-stream".getBytes(StandardCharsets.UTF_8));
        out.write(crlf);
        out.write(crlf);
        java.nio.file.Files.copy(file.toPath(), out);
        out.write(crlf);

        out.write((dashBoundary + "--").getBytes(StandardCharsets.UTF_8));
        out.write(crlf);
        return out.toByteArray();
    }
}
