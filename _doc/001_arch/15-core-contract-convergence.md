# 15 · 核心契约收敛（z-util-core 无框架原语 + z-boot Spring 适配）

> 2027-01-01 · 目标：把各仓各自维护的 Result / ErrorCode / 异常 / 分页 / TraceId / 幂等键
> 收敛到 z-util-core 的**无框架依赖原语**，再由 z-boot-web-starter 做 Spring 侧适配。

## 1. 现状与拆分原则

| 关注点 | z-util-core（无框架） | z-boot-web-starter（Spring 适配） |
|---|---|---|
| 错误码 | `meta.ErrorCode`（`StatusCode` + `getHttpStatus()` 默认推导）、`meta.BaseStatusCode`、`meta.ResultCode` | `contract.ContractExceptions` 按同一规则映射 HTTP 状态 |
| 异常 | `lang.exception.BaseException` / `BusinessException`（`getHttpStatus()` 无框架可读） | `contract.ContractExceptionHandler`（按需开启） |
| 统一结果 | `meta.Result<T>`（`fail(ErrorCode, message)` 新入口，JSON 字段不变） | `ContractExceptions.toResponse(Throwable)` 产出 `ResponseEntity<Result<?>>` |
| 分页 | `meta.page.PageResult<T>`（新增 `of(records,total,PageRequest)` / `map` / `totalPages` / `hasNext`） | — |
| TraceId | `trace.TraceContextHolder` / `TraceIds` / `TraceContext`（W3C traceparent） | `contract.TraceIdFilter` 接入请求头/响应头/MDC |
| 幂等键 | `meta.IdempotencyKey`（scope + value 规范化 + SHA-256 存储键） | —（存储/租约仍归各仓，如 z-boot-guard） |

**不做什么**：
- 不给 `Result<T>` 加 `traceId` 字段：517 个消费者共用它，新增 null getter 会改变所有响应 JSON
  （全局 Jackson 未开 NON_NULL），traceId 统一走响应头 `X-Trace-Id` / `traceparent` 与 MDC。
- 不在 z-util 再建脚本平台或指标后端：采集/存储/告警仍归 z-observer/z-beat、z-mist。
- 不强制迁移既有业务仓的响应信封：各仓可继续用自有 advice，只要 HTTP/错误码映射统一走
  `ContractExceptions` 或 `ErrorCode#getHttpStatus()`。

## 2. z-util-core 原语

### 2.1 错误码与 HTTP 映射

- `meta.ErrorCode extends StatusCode`：业务码 `getCode()` + 默认文案 `getMessage()`，
  新增默认方法 `getHttpStatus()`（码值落在 2xx/4xx/5xx 段按原值，其余业务码统一 500；
  业务码与 HTTP 语义不同时覆写，例如 `BaseStatusCode.PARAM_VALID_EXCEPTION(600)` → 400）。
- `BaseStatusCode` 实现 `ErrorCode` 并显式给出每个枚举的 HTTP 状态：
  OK 200 / UN_LOGIN 401 / TOO_MANY_REQUESTS 429 / PARAM_VALID|BIND|PARSE 400 /
  UNKNOWN_ERROR 500 / FAIL 500。
- `ResultCode` 去掉 `jakarta.servlet.http.HttpServletResponse` 引用，改为字面 HTTP 状态码，
  契约类不再依赖任何 Web 框架常量。
- `Result` 新增 `fail(ErrorCode, message)`；`BaseException.getHttpStatus()` 向 Spring 适配层暴露
  HTTP 语义而不引入框架类型。

### 2.2 幂等键 `IdempotencyKey`

- `IdempotencyKey.of(scope, value)`：value 去首尾空白后非空、≤128、不含空白/控制字符；
  scope 非空、≤64、仅 `[A-Za-z0-9_.:-]`。
- `getStorageKey()`：`idem:<scope>:<sha256(scope:value)>`，固定长度与安全字符集，
  可直接做 Redis SET NX / 数据库唯一键，不落调用方原始长键。
- `generate(scope)` 产出 32 位十六进制服务端幂等键；`isValid` / `storageKey(scope,value)`
  提供不抛异常的校验/推导入口。
- 存储、租约、释放 CAS 仍归各仓实现（z-boot-guard 等），本原语只统一键的规范化。

### 2.3 分页 `PageResult`

- 新增 `of(records, total, PageRequest)`、`map(Function)`、`totalPages()`、`hasNext()`，
  与既有字段（records/total/pageNum/pageSize）完全兼容。

## 3. z-boot-web-starter 适配

自动装配入口：`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
中的 `com.zifang.boot.web.starter.contract.ContractAutoConfiguration`。

| 开关 | 默认 | 行为 |
|---|---|---|
| `z.boot.web.contract.enabled` | `true` | 关闭后不装配 `TraceIdFilter` |
| `z.boot.web.contract.exception-handler.enabled` | `false` | 开启后装配 `ContractExceptionHandler` |

- `TraceIdFilter`（bean `zBootTraceIdFilter`，`HIGHEST_PRECEDENCE`）：
  - 优先续接 W3C `traceparent`；其次接受合法 `X-Trace-Id`（≤64 安全字符）；都没有则新建；
  - 新建上下文强制 32 hex traceId / 16 hex spanId（兼容 z-util-core 1.2.16 旧生成器宽度），
    响应写回 `X-Trace-Id` 与（合法的）`traceparent`，请求结束 `TraceContextHolder.stop()`；
  - 已存在名为 `traceIdFilter` 的 bean（如 z-webide 自有实现）时自动退让，避免双过滤器互清上下文。
  - 版本兼容：编译目标是 z-boot-parent 当前下发的 z-util-core 1.2.16（`TraceContextHolder`/
    `TraceIds`/`BaseException`/`Result` 均在 1.2.16 已存在），应用运行在 1.2.23 时同样成立。
- `ContractExceptionHandler` 默认关闭的原因：fleet 多仓已有自己的 `@RestControllerAdvice`
  （细粒度映射、HTTP 200 业务信封等契约），无条件覆盖会破坏既有语义；需要新接入的应用显式开启。
- `ContractExceptions` 可被各仓现有 advice 直接调用，保持映射一致：
  `BaseException` 取业务码并按 4xx/5xx 语义映射（600/601/602 → 400，510 → 500，其余非 HTTP 业务码 → 500）；
  `IllegalArgumentException` → 400；其他异常 → 500 且只回「服务器内部错误」，不泄漏内部细节。

## 4. 测试

- `z-util-core`：`CoreContractPrimitivesTest`（错误码映射、Result 新入口、BaseException HTTP 状态、
  幂等键规范化/哈希/非法输入、PageResult 辅助方法）、`ResultTest`（既有行为回归）。
- `z-boot-web-starter`：`ContractAdapterTest`（TraceIdFilter 新建/续接 W3C/X-Trace-Id/清理上下文、
  ContractExceptions 映射、自动装配默认值/开关/退让条件）。
