# 17 · 可观测性公共原语（Trace / MDC / Metrics 门面）

## 边界

`z-util-core` 只提供**公共原语**：链路上下文与透传、异步 MDC 透传、指标门面。
采集、存储、告警仍归 `z-observer` / `z-beat`，core 不内嵌采集器、不引第三方指标库。

## 已有能力（复核）

- **W3C Trace Context**：`com.zifang.util.core.trace.TraceIds` 解析/格式化 `traceparent`
  （32 hex trace-id、16 hex parent-id，拒绝全零非法值），与
  `TraceContextHolder.startFromTraceparent` / `startChild` / `stop` / `withChild` 衔接；
  MDC 键为 `traceId`/`spanId`/`parentSpanId`/`traceparent`。
- **异步线程透传**：`com.zifang.util.core.lang.concurrency.MdcPropagation`
  （`wrap`/`view`/`snapshot`/`restore`）、`MdcThreadPoolExecutor`、`MdcScheduledThreadPoolExecutor`，
  以及 `trace.PropagatingExecutorService`（包装任意 `ExecutorService`）。

## 新增指标门面：`com.zifang.util.core.metrics`

| 类型 | 说明 |
| --- | --- |
| `Metrics` | 静态门面：`setBackend`/`backend`/`counter(name, tags...)`/`timer(name, tags...)`/`gauge(name, supplier, tags...)`；默认后端为 `NoopMetricsBackend`；空指标名抛 `IllegalArgumentException` |
| `MetricTag` | 不可变 `key/value` 标签，`MetricTag.of(key, value)`；key 非空，value null 归一为 `""` |
| `Counter` | `increment()`、`add(long delta)`、`count()` |
| `Timer` | `recordNanos(long)`、`record(Runnable)`、`record(Supplier<T>)`、`count()`、`totalNanos()` |
| `MetricsBackend` | SPI：`name()`、`counter(name, tags)`、`timer(name, tags)`、`gauge(name, tags, DoubleSupplier)` |
| `NoopMetricsBackend` | 默认空实现，零开销 |
| `SimpleMetricsBackend` | 进程内实现（`ConcurrentHashMap` + `LongAdder`），标签顺序无关且去重；`gaugeValue(name, tags)` 回读、`clear()` 清空；`add` 负值忽略、null 标签拒绝 |

## 各仓接入方式

1. 依赖 `z-util-core`，在应用启动时调用一次 `Metrics.setBackend(...)` 注入桥接实现
   （如 z-observer 的适配器；测试可用 `new SimpleMetricsBackend()`）。
2. 业务代码只调 `Metrics.counter("order.created", MetricTag.of("tenant", tenantId)).increment()`
   或 `Metrics.timer("db.query").record(() -> ...)`，不直接依赖具体后端。
3. 异步线程池使用 `MdcThreadPoolExecutor` / `MdcPropagation.wrap` / `PropagatingExecutorService`，
   在入口边界用 `TraceContextHolder` 续接 `traceparent`。

## 测试

```bash
JAVA_HOME=<jdk17> mvn -o -q -pl z-util-core test -Dtest=MetricsFacadeTest
```

覆盖默认 noop 零值、Simple 聚合计数/timer/gauge、标签顺序无关、非法名与空 tag 拒绝。
