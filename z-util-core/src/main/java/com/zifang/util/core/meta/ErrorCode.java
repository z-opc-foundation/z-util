package com.zifang.util.core.meta;

/**
 * 框架无关的错误码契约：业务码 + 默认文案 + 对应的 HTTP 状态码。
 *
 * <p>实现者只需给出 {@link #getCode()} 与 {@link #getMessage()}；HTTP 映射默认按
 * 「2xx/4xx/5xx 的码值本身即 HTTP 语义，其余业务码统一 500」推导，
 * 业务码与 HTTP 状态不一致时（例如校验错误用 600 编号但 HTTP 应为 400）覆写
 * {@link #getHttpStatus()} 显式说明，避免各仓在异常处理器里各写一套 if-else。</p>
 */
public interface ErrorCode extends StatusCode {

    /**
     * 对应的 HTTP 状态码。默认：码值落在 [200,300) / [400,600) 时原样返回，其余返回 500。
     */
    default int getHttpStatus() {
        int code = getCode();
        if ((code >= 200 && code < 300) || (code >= 400 && code < 600)) {
            return code;
        }
        return 500;
    }
}
