# z-util-strategy-center / z-util-strategy-admin — 总决策中心统筹层

> 落库日期：2026-12-25
> 定位：裁定 12（总决策中心）的统筹件——z-util-strategy 规则白盒 + z-laya 概率快脑的编排层，
> 判定结论分发全流程的出站口，011 ⑧ 统一检索路由的并入点。缺口台账：011 ②。

## 0. 为什么是两个新模块而不是改内核

- **内核身份不动**（裁定 12）：`z-util-strategy` 保持「单次调用内无状态」的决策内核；
  统筹需要场景登记、历史栈、分发出口、检索路由——这些是**编排状态**，进新模块。
- **REST 面零 Web 栈**：`z-util-strategy-admin` 用 JDK `com.sun.net.httpserver`
  （家风同 z-coord-admin），不引 Spring/Netty，独立 jar 可执行。

## 1. 结构

```
com.zifang.util.strategy.center
├── DecisionCenter        场景登记处：scene → DecisionScenario；JSON 单装/批量装
├── DecisionScenario      一个场景 = 引擎 + 分发链 + 安装历史（20 层，rollback/rollbackTo）
├── DecisionDispatcher    判定结论分发：Sink 按「场景 + 结论」过滤；出口故障互不拖垮
└── RetrievalRouter       011 ⑧：graph/vector/indexer/cognition 按 DSL 条件路由 + 降级链

com.zifang.util.strategy.admin
├── StrategyAdminMain     可执行入口（--port/--token/--package/--route）
├── DecisionCenterHttpServer  REST 面（判定/装卸/灰度/回滚/状态/检索路由）
└── laya.LayaModelClient  z-laya POST /v1/systemone → ModelDecider.ModelClient
```

内核侧配套（同次落库）：`Decider` 接口 + `ModelDecider`（模型背书判定器）+
`ModelAnswerPolicy`（laya choice/score/noul → 内核结论的翻译口径）。
引擎槽位类型从 `DecisionPackage` 放宽为 `Decider`——**模型 checkpoint 与规则包走同一套
TRIAL 影子 → 灰度切流 → 对照组 → 回滚代码路径**，这是「laya 新 checkpoint 走 strategy 的
candidate 槽位」的字面落法。

## 2. 场景与分发（判定结论分发全流程）

五个标准场景（011 ② 落法点名），每个场景一个引擎、一份历史、一条分发链：

| 场景 | 消费方 | 典型结论出口 |
|---|---|---|
| `agent-dispatch` | z-agent / z-bot | 派发执行 |
| `pipeline-gate` | z-ops 流水线 | 闸门放行/拦截 |
| `fund-risk` | z-trade | 资金风控 |
| `content-moderation` | z-security | 内容审核 |
| `task-dispatch` | z-task | 任务派发 |

`DecisionDispatcher.Sink` 是唯一出站口 SPI：`scenes()` + `outcomes()` 过滤 + `send()`。
出口故障只记日志（互不拖垮，更不拖垮判定主链路）；`toLog` 兜底留痕。
业务侧接 webhook/消息队列等出口时实现 Sink 即可——分发语义在中心，投递语义在出口。

## 3. 检索路由（011 ⑧ 并入）

四件检索能力并存（z-graph / z-vector / z-indexer / z-cognition），路由口径显式成
`RetrievalRouter.Route` 表：条件是 z-util-strategy 的 DSL 文本（与决策包同一套表达式内核），
按登记顺序首条命中为主通道，失败沿 `fallbacks` 降级链重试，全败抛最后一次异常；
无命中走 `defaultChannel`。`RoutedSearch` 带完整留痕（requested/served/degraded/attempts）。

## 4. REST 面

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/health` `/status` | 探活 / 全量状态（场景 + 路由表 + sink 数） |
| POST | `/api/decision/decide` | `{scene, facts, splitKey}` → 结论视图（含 shadow/hits/trace 摘要） |
| POST | `/api/decision/install` | `{scene, package}` 装生效包 |
| POST | `/api/decision/install-batch` | `{"scenes": {scene: spec}}` 批量装 |
| POST | `/api/decision/promote` | `{scene, package, percent, hashKey}` 灰度/试运行 |
| POST | `/api/decision/promote-model` | `{scene, name, version, runMode, baseUrl, checkpoint, questions}` —— **laya checkpoint 进 candidate 槽位** |
| POST | `/api/decision/clear-candidate` | 结束灰度/试运行 |
| POST | `/api/decision/rollback` | `{scene, version?}` 版本回滚（历史栈 20 层） |
| POST | `/api/retrieval/search` | `{query, facts}` 检索路由 + 执行 |

鉴权：`--token` 配置后 `/api/*` 必须带 `Authorization: Bearer`；`/health` `/status` 免鉴权探活。

## 5. z-laya 对接（孵化中，未立仓）

z-laya 是本地 Python 原型（上游 laya-serve，`/v1/systemone`，choice/score/noul 三原语）。
对接点只有一处：`LayaModelClient(baseUrl, checkpoint)` → `ModelDecider` → 引擎槽位。
checkpoint 训练/评测管线成熟前，模型背书用假客户端/桩测试；成熟后 baseUrl 指向 laya-serve 即可，
决策面代码零改动。

## 6. 明确不做（本轮）

- 持久化：场景/历史/路由表全内存，重启即空（内核「零持久化」家风；要持久化由宿主侧落配置文件重放）。
- 集群一致性：单实例语义；多实例由部署侧每实例装同一份包。
- 检索执行：`ChannelExecutor` 由各通道服务提供，REST 面未接线时 `/api/retrieval/search` 只做路由决策。
