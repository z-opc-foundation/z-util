package com.zifang.util.msg.sms;

import com.zifang.util.msg.Msg;
import com.zifang.util.msg.MsgChannel;
import com.zifang.util.msg.MsgResult;
import com.zifang.util.json.JsonUtil;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 通用短信网关通道：POST JSON 到自建/聚合短信网关。
 * <p>
 * 口径（可经构造器定制模板）：
 * <pre>{@code { "mobile": "<receiver>", "templateCode": "...", "params": {<Msg.params>} }}</pre>
 * 鉴权头经 {@link Builder#header} 注入（如 {@code Authorization: Bearer xxx}）。
 * 阿里云/腾讯云等带签名的厂商 API 实现自有 SPI 扩展即可，不走本类。
 * <p>
 * 多手机号：{@link Msg#getReceivers()} 支持多个元素，单个元素也支持英文/中文逗号（及分号）
 * 分隔，逐个手机号独立 POST；重复手机号按首次出现顺序去重。任一手机号失败不影响其余发送，
 * 最终以单个 {@link MsgResult} 汇总失败明细（全部成功才返回 ok）。
 * <p>
 * 重试：默认每个手机号最多重试 2 次（共 3 次尝试），每次重试前固定退避 200ms；
 * 可经 {@link Builder#maxRetries(int)} / {@link Builder#retryBackoff(Duration)} 调整。
 * 仅对传输异常（{@link IOException}）与可重试 HTTP 状态（408/429/5xx）重试；
 * 其他 4xx 直接失败，线程被中断时不重试并保留中断标记。
 */
public class HttpSmsChannel implements MsgChannel {

    /** 共享 HttpClient：连接超时 5s；请求级总超时 10s（send 时设置） */
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static final int DEFAULT_MAX_RETRIES = 2;
    private static final Duration DEFAULT_RETRY_BACKOFF = Duration.ofMillis(200);

    private final String gatewayUrl;
    private final String templateCode;
    private final Map<String, String> headers;
    private final int maxRetries;
    private final Duration retryBackoff;

    private HttpSmsChannel(Builder builder) {
        this.gatewayUrl = builder.gatewayUrl;
        this.templateCode = builder.templateCode;
        this.headers = builder.headers;
        this.maxRetries = builder.maxRetries;
        this.retryBackoff = builder.retryBackoff;
    }

    public static Builder url(String gatewayUrl) {
        return new Builder(gatewayUrl);
    }

    @Override
    public String name() {
        return "sms-http";
    }

    @Override
    public MsgResult send(Msg message) {
        List<String> mobiles = expandMobiles(message.getReceivers());
        if (mobiles.isEmpty()) {
            return MsgResult.fail(name(), "短信通道至少需要一个手机号");
        }
        List<String> failures = new ArrayList<>();
        for (String mobile : mobiles) {
            String error = sendToMobile(message, mobile);
            if (error != null) {
                failures.add(mobile + "=" + error);
            }
        }
        if (failures.isEmpty()) {
            return MsgResult.ok(name());
        }
        return MsgResult.fail(name(), failures.size() + "/" + mobiles.size()
                + " 发送失败: " + String.join("; ", failures));
    }

    /**
     * 展开并去重手机号：保留元素顺序，元素内按 , ， ; ； 拆分，去空白并跳过空段。
     */
    private static List<String> expandMobiles(List<String> receivers) {
        if (receivers == null || receivers.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String entry : receivers) {
            if (entry == null) {
                continue;
            }
            for (String part : entry.split("[,，;；]")) {
                String mobile = part.trim();
                if (!mobile.isEmpty()) {
                    unique.add(mobile);
                }
            }
        }
        return new ArrayList<>(unique);
    }

    /**
     * 向单个手机号发送，成功返回 null，失败返回最后一次错误信息（含重试）。
     */
    private String sendToMobile(Msg message, String mobile) {
        String lastError = null;
        Duration nextBackoff = retryBackoff;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            if (attempt > 0 && !sleepBackoff(nextBackoff)) {
                return "发送被中断";
            }
            nextBackoff = retryBackoff;
            try {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("mobile", mobile);
                if (templateCode != null) {
                    payload.put("templateCode", templateCode);
                }
                payload.put("params", message.getParams().isEmpty() ? message.getContent() : message.getParams());

                HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(gatewayUrl))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(JsonUtil.toJson(payload)));
                headers.forEach(request::header);
                HttpResponse<String> response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return null;
                }
                lastError = "HTTP " + status + ": " + response.body();
                if (!isRetryableStatus(status)) {
                    return lastError;
                }
                if (status == 429) {
                    Duration retryAfter = parseRetryAfter(response.headers().firstValue("Retry-After").orElse(null));
                    if (retryAfter != null) {
                        nextBackoff = retryAfter;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "发送被中断";
            } catch (IOException e) {
                lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            } catch (RuntimeException e) {
                // 参数/请求构造错误不重试
                return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        }
        return lastError;
    }

    private static boolean isRetryableStatus(int status) {
        return status == 408 || status == 429 || (status >= 500 && status < 600);
    }

    /**
     * 解析 429 响应的 Retry-After 头：支持秒数（含 0）与 RFC 1123 HTTP-date。
     * 非负数才生效，并做上限保护（60s）避免恶意的超长等待。
     */
    static Duration parseRetryAfter(String header) {
        if (header == null) {
            return null;
        }
        String value = header.trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            long seconds = Long.parseLong(value);
            if (seconds < 0) {
                return null;
            }
            return Duration.ofSeconds(Math.min(seconds, 60L));
        } catch (NumberFormatException ignored) {
            // 可能是 HTTP-date
        }
        try {
            java.time.ZonedDateTime date = java.time.ZonedDateTime.parse(
                    value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME);
            long millis = date.toInstant().toEpochMilli() - System.currentTimeMillis();
            if (millis < 0) {
                millis = 0;
            }
            return Duration.ofMillis(Math.min(millis, 60_000L));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private boolean sleepBackoff(Duration backoff) {
        if (backoff == null || backoff.isZero() || backoff.isNegative()) {
            return true;
        }
        try {
            Thread.sleep(backoff.toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public static final class Builder {
        private final String gatewayUrl;
        private String templateCode;
        private final Map<String, String> headers = new LinkedHashMap<>();
        private int maxRetries = DEFAULT_MAX_RETRIES;
        private Duration retryBackoff = DEFAULT_RETRY_BACKOFF;

        private Builder(String gatewayUrl) {
            if (gatewayUrl == null || gatewayUrl.isEmpty()) {
                throw new IllegalArgumentException("网关地址不能为空");
            }
            this.gatewayUrl = gatewayUrl;
        }

        public Builder templateCode(String templateCode) {
            this.templateCode = templateCode;
            return this;
        }

        public Builder header(String name, String value) {
            this.headers.put(name, value);
            return this;
        }

        /**
         * 单手机号发送失败后的最大重试次数（默认 2，即共尝试 3 次）；0 表示不重试。
         */
        public Builder maxRetries(int maxRetries) {
            if (maxRetries < 0) {
                throw new IllegalArgumentException("最大重试次数不能为负数");
            }
            this.maxRetries = maxRetries;
            return this;
        }

        /**
         * 每次重试前的固定退避时长（默认 200ms），Duration.ZERO 表示立即重试。
         */
        public Builder retryBackoff(Duration retryBackoff) {
            if (retryBackoff == null || retryBackoff.isNegative()) {
                throw new IllegalArgumentException("重试退避不能为空或负数");
            }
            this.retryBackoff = retryBackoff;
            return this;
        }

        public HttpSmsChannel build() {
            return new HttpSmsChannel(this);
        }
    }
}
