# z-util

> 一人公司基座的底层 Java 工具库 —— 80 个模块 POM · Java 17 口径 · 按需引用、按需升级。

[![Maven Central](https://img.shields.io/maven-central/v/io.github.yuku123/z-util-core.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.yuku123/z-util-core)
[![License](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)
[![JDK](https://img.shields.io/badge/compile%20target-JDK%2017-orange.svg)](https://adoptium.net/)
[![Modules](https://img.shields.io/badge/modules-33-purple.svg)](#-模块清单)

`z-util` 是 z-opc-foundation 的**基础库**：组织内其余仓（z-boot starter 家族、z-opc、z-ctc、z-mq、z-gw…）
要用到的字符串/集合/IO/加密/JWT、JSON 与多格式解析、表达式与对象整形 DSL、数据源与动态查询、缓存、
IoC/AOP/代理、二进制序列化、监控、Office、图像、数学与 ML，全部收在这里。

它解决的具体问题是**同一件小事在全站被写 N 遍**。收编之后只有一份口径：
分页只剩 `core.meta.page.PageResult`，JWT 只剩 `core.jwt.Jwt`（z-ctc 的 `JwtUtil` 已改成门面委托它），
分布式 ID 只剩 `distributes.sequence.*`，"库里取数 → 内存 SQL → 对象整形"这条链只剩
`z-util-db` + `z-util-expr`（内含内存 SQL 引擎与原生 SQL 语句）。

---

## 📋 基本信息

| 字段 | 值 |
|------|-----|
| **仓库** | `z-util`（org: z-opc-foundation 的基础库；远端为组织仓 `github.com:z-opc-foundation/z-util.git`） |
| **Maven 坐标** | 根聚合 `io.github.yuku123:z-util:${revision}`（`packaging=pom`）；子件 `io.github.yuku123:z-util-<module>:${revision}`。groupId 保持 `io.github.yuku123`（已发布坐标，Central 上 1.0.2~1.2.8 全系列，2026-10-19 实测），与 GitHub 组织归属解耦 |
| **当前版本** | `1.2.23`（根 POM `<properties><revision>`，CI-friendly versions + flatten-maven-plugin `resolveCiFriendliesOnly`；2026-10-19 按 pom 现读订正，此前 README 写的 1.0.16 已过期） |
| **父项目** | **无**（2026-10-03 起本仓是一棵独立的 POM 树：根 POM 不写 `<parent>`，也不 import 任何外部 BOM，发布的根 pom 在 repo1 可被独立解析） |
| **Maven Central** | 已发布：实测 `1.0.14` 下 **46 个构件的 `.pom` 全部 HTTP 200**（根 `z-util` + 45 个 reactor 模块）。 |
| **模块数** | 根 POM `<modules>` **33** 个条目；展开后共 **80 个模块 POM = 72 个 jar + 8 个 pom**（8 个聚合件：`z-util-all` / `z-util-devops` / `z-util-parser` / `z-util-pattern` / `z-util-serialize` / `z-util-coder` / `z-util-doc` / `z-util-msg`；2026-11-19 按 pom 现读订正；2026-11-20 `z-util-office` 物理删除后 27 条；2026-12-05 收编 `z-util-text` / `z-util-cron` 后 29 条；2026-12-19 `z-util-wf` 家族收敛为单 jar `z-util-flow` 后 93 个；2026-12-22 收编 `z-kv` 为 `z-util-kv` 后 30 条 / 94 个；2026-12-25 增 `z-util-strategy-center` / `z-util-strategy-admin`（总决策中心，011 ②）后 32 条 / 96 个；2026-12-29 expr 家族增自研语言 `z-util-expr`（第 7 子件，根条目不变）后 32 条 / 97 个；2026-12-30 增 `z-util-msg`（消息通道家族，core/mail/webhook/sms 4 子件，mail 自 z-util-core 迁入）后 33 条 / 102 个；2027-01-01 删除冗余子件 `z-util-pattern-ioc` 后 101 个；同日 EL/OBJ 能力收口进 `z-util-expr`、`z-util-expr-el` / `z-util-expr-obj` 退场后 99 个；2027-01-02 `z-util-cron` 并入 `z-util-core` 后 32 条 / 98 个；同日 `z-util-parser` 从 `z-util-dsl` 提升为根级模块后 33 条 / 98 个；2027-01-02 新增 `z-util-http-common`（抽 http 注解/请求响应对象定义）后 34 条 / 99 个；同日退役 `z-util-expr-groovy` / `z-util-expr-js` / `z-util-expr-lua` 三个参考宿主后 34 条 / 96 个；同日退役 `z-util-strategy-center` / `z-util-strategy-admin` 两个无消费的总决策中心模块后 32 条 / 94 个；2027-01-02 删除空聚合层并将 ZScript 模块提升为根级、完整占据 `z-util-expr` 坐标后 33 条 / 92 个（83 jar + 9 pom）；同日将 `z-util-dsl-kernel` 源码完整并入 `z-util-dsl`（不再分子模块，`z-util-dsl` 转为 jar 模块）后 33 条 / 91 个（83 jar + 8 pom）；2027-01-02 将 10 个 pattern 微模块合并为 z-util-pattern-classic 后 82 个（74 jar + 8 pom）；2027-01-02 去掉 coder-it 载体模块（测试收纳回 bean/mapper/service/meta 的 test 域）后 81 个（73 jar + 8 pom）；2027-01-02 去掉 serialize-it 载体（测试并入 codegen test 域）并把 serialize-formats 改名为 serialize-json 后 80 个（72 jar + 8 pom）） |
| **运行口径** | Java 17（`compile.version=17`，根 POM `maven-compiler-plugin` 钉 `source/target=${compile.version}`；与 `z-boot-parent` 1.2.2 火车口径对齐） |
| **测试运行 JDK** | 全量 `mvn test` 需 JDK 9+，组织口径用 **JDK 17**（原因见「🧪 测试」） |
| **默认端口** | 无（这是库，不监听端口）。`z-util-http` 的 `AllPathHttpServer` 基于 JDK `com.sun.net.httpserver`，端口由调用方传入 |
| **最近更新** | 2027-01-02 |

---

## 🧩 模块清单

下表**逐条对齐**根 `pom.xml` 的 `<modules>`（**33** 条 jar/聚合条目，按 POM 内声明顺序），职责取自各模块 POM 的 `<description>`
（`<name>` 只留 `仓名 :: 模块` 短标识，不承载说明文字）。
`z-util-parser` / `z-util-serialize` / `z-util-devops` 是聚合 POM；`z-util-dsl` 为根级 jar 模块（原 `z-util-dsl-kernel` 源码完整并入本模块，不再分子模块），`z-util-parser` 为根级格式解析聚合件，`z-util-expr` 为根级 ZScript 单模块（完整占据原表达式家族坐标），子模块单列在下面子表。

| 模块（`<module>` 顺序） | 类型 | 职责 | 关键入口（实测存在的类） |
|------|------|------|------|
| `z-util-core` | jar | 基础工具：集合/字符串/IO/并发/加密/JWT/限流/熔断/调度/cron 解析 | `StringUtil` `CollectionUtil` `BeanUtil` `ReflectUtil` `FileUtil` `ZipUtil` `JarUtil` `XmlUtil` `Assert` `StopWatch` `EventBus`；`jwt.Jwt`/`Claims`/`HmacSha256`；`encrypt.AesUtil`/`RsaUtil`/`MD5Utils`/`Base64Utils`/`HMAC`/`ApiSignUtil`/`Base62`；`ratelimit.SlidingWindowRateLimiter`/`TokenBucketRateLimiter`；`resilience.CircuitBreaker`/`Bulkhead`/`TimeLimiter`；`meta.page.PageResult`；`lang.concurrency.NameThreadFactory`；`lang` 下对标 Guava 的原生工具：`Preconditions`/`Strings`/`Joiner`/`Splitter`/`CaseFormat`/`Suppliers`/`MoreObjects`/`CharMatcher`/`ComparisonChain`/`IntMath`/`LongMath`，`lang.collection` 下 `Range`/`Multiset`/`Multimap`/`BiMap`/`Table`；`pattern.*`（chain/command/composite/factory/state/pool/event/spi）；`time.cron.CronExpression`（`parsePosix` 5 段 / `parseQuartz` 6-7 段 / `parseSpring` 6 段、`nextFireAfter`）/`Dialect`/`Field`（2027-01-02 自 `z-util-cron` 并入） |
| `z-util-media` | jar | 图像处理、验证码、GIF、二维码 | `CaptchaUtil`、`GifEncoder`/`GifBuilder`、`ColorUtil`、`graph/QRCode`（encoder + decoder） |
| `z-util-dsl` | jar | 语言处理内核：自研词法/语法/AST + **运行时动态加载 `.g4`**（原 `z-util-dsl-kernel` 源码完整并入，不再分子模块）；ZScript 引擎已提升为根级模块 `z-util-expr` | `g4.DynamicLexer`、`DynamicParser`、`G4FileParser`、`ASTFactory`、`ASTNode`、`token.Lexer` |
| `z-util-parser` | **pom 聚合** | 格式解析家族（根级聚合件）：JSON、XML、YAML、Properties、INI、CSV、TOML、Proto 8 种静态解析器，词法层统一走 G4 动态词法 | `JSONParser`、`JsonObject`、`JsonUtil`、`XDocument`、`YamlG4Parser`、`CsvReader`、`TomlParser`、`IniParser`、`PropertiesParser`、`ProtoParser` |
| `z-util-expr` | jar | 自研脚本语言 ZScript（根级模块，2027-01-02 从 `z-util-dsl/z-util-expr` 提升并完整占据 `z-util-expr` 坐标；表达式求值 + 内存 SQL 引擎/原生内嵌 SQL + 对象整形统一） | `ZLang`、`ZEngine`、`ZEvaluator`/`ZExpression`、`VirtualTableEngine`、`ZShapeEngine`；G4：`ZlangLexer.g4`/`ZlangParser.g4` |
| `z-util-flow` | jar | 纯内存工作流工具包：DAG 模型 + BPMN 解析 + 状态机 / token runtime + persistence + interfaces。`JavaEngine`/`PythonEngine` 两个占位实现与 `JavaHandle` 在 test 域（不发布、不挂 @Test） | `components.WorkFlowApplication` / `WorkFlowApplicationContext` / `Task`；`config.WorkflowNode` / `Connector` / `Engine`；`bpmn.Bpmn` / `BpmnDiagram` / `BpmnProcess` / `BpmnModelConverter` / `BpmnXmlParser`；`engine.runtime.WorkflowRuntimeEngine` / `WorkflowExecutionStateMachine` / `WorkflowToken` / `GatewayEvaluator` / `ExecutionResult`；`engine.interfaces.EngineFactory`（自注册，无 reactor cycle）；`persistence.FileWorkflowPersistencePlugin`；`json.WorkflowConfigurationSerializer` |
| `z-util-visualization` | jar | HTML/SVG 图表（bar/line/network）+ 内置 HTTP 渲染服务，零 Swing/AWT、零第三方依赖 | `chart.Chart`/`BarChart`/`LineChart`/`NetworkGraph`/`ChartSeries`/`ChartColors`、`server.VisualizationServer` |
| `z-util-db` | jar | 数据源注册 + 多方言动态查询 + 内存 SQL + 极简 ORM + 读写分离/分库分表路由 + 分布式事务编排 + ShardingSphere 风格分片（SQL 解析/路由/改写/归并/主键） | `context.DataSourceRegistry`/`DatasourceContextManager`/`PoolSpec`；`routing.ReadWriteDataSource`/`ShardingDataSource`/`ShardingTableRouter`/`RoutingContext`；`sharding.jdbc.ShardingJdbcDataSource`/`ShardingJdbcExecutor`、`sharding.route.ShardingRouter`、`sharding.rule.ShardingRule`、`sharding.config.ShardingRuleConfiguration`/`TableRuleConfiguration`、`sharding.merge.ResultMerger`、`sharding.algorithm.ModShardingAlgorithm`/`InlineShardingAlgorithm`/`HintManager`、`sharding.keygen.KeyGenerators`；`dtx.SagaCoordinator`/`TccCoordinator`/`AtCoordinator`；`dialect.Dialects`/`MySqlDialect`/`PostgresDialect`/`H2Dialect`；`query.Query`/`Criteria`/`QueryCompiler`/`SqlTemplate`/`DynamicQuery`；`memory.InMemoryTables`；`repository.CrudRepository`；`@Select`/`@Insert`/`@Update`/`@Delete` + `@Transactional`/`TransactionManager`；`plugin.PaginationInterceptor`；`generater.JpaStratege`/`MybaitsStratige` |
| `z-util-http` | jar | 聚合壳（无自有源码，只为 classpath 兼容把四个子件一起拉进来） | 见下面四行 `z-util-http/z-util-http-common` / `-core` / `-proxy` / `-server` |
| `z-util-http/z-util-http-common` | jar | HTTP 公共定义（零内部依赖）：注解 + 请求/响应对象模型 | `base.define` 注解（`RestController`/`RequestMapping`/`GetMapping`/`PostMapping`/`PathVariable`/`RequestBody` 等）与 `RequestMethod`；`base.pojo.HttpRequestDefinition`/`HttpRequestLine`/`HttpRequestHeader`/`HttpRequestBody`；`client.HttpExecutionResult` |
| `z-util-http/z-util-http-core` | jar | HTTP 客户端内核 + curl 解析 + SSE | `client.HttpExecutor`；`parser.curl.CurlParser`/`CurlBuilder`；`sse.SseParser`/`SseFrame`/`SseEvent` |
| `z-util-http/z-util-http-proxy` | jar | 注解式声明 + JDK 动态代理（`@RequestMapping` 家族 → JDK HttpClient 调用） | `client.HttpClientFactory`/`HttpRequestInvocationHandler`；`base.helper.HttpDefinitionSolver`/`IDefinitionSolver` |
| `z-util-http/z-util-http-server` | jar | 基于 JDK `com.sun.net.httpserver` 的简易 HTTP 服务 | `server.AllPathHttpServer`/`HttpServerBuilder`/`HttpServerProxy` |
| `z-util-math` | jar | 数学与表格数据能力（按能力分包于 `com.zifang.util.math.*`） | `array.Numpy`（`zeros` 等）/`NdArray`/`DType`/`Shape`；`linalg.Linalg`/`Cholesky`/`LuDecomposition`；`fft.Fft`；`random.Random`；`Pandas`（`DataFrame(...)`/`Series(...)` 工厂）/`dataframe.DataFrame`/`series.Series`；`matrix.Linalg`/`io.CSVReader`/`CSVWriter`/`interpolate`/`discretize`/`num`；`complex.Complex`/`fraction.Fraction`/`BigFraction`/`primes.Primes`/`special.Gamma`/`Beta`/`Erf`；`distribution`（Normal/Uniform/Exponential/Gamma/ChiSquared/Beta/StudentT/F/LogNormal/Weibull/Cauchy/Laplace/Triangular/Binomial/Poisson）；`analysis`（PolynomialFunction/Polynomials/NumericalIntegration/NumericalDifferentiation/RootFinder/CubicSpline/Interpolation）；`stats`（DescriptiveStatistics/SimpleRegression/TTest/ChiSquareTest）；`optim`（NelderMeadOptimizer/GradientDescentOptimizer/UnivariateMinimizer）/`ode`（Euler/RK4/RK45）/`filter.KalmanFilter`/`window`/`transform`/`str`/`time`/`generator` |
| `z-util-ml` | jar | 机器学习（教学/练手性质，98 个主源文件） | `nn.Sequential`/`Dense`/`Conv2d`/`LSTM`/`TransformerEncoder`；`loss.CrossEntropyLoss`、`nnet.MSELoss`；`optim.SGD`/`Adam`/`Adagrad`；`tree.DecisionTree`/`RandomForest`/`XGBoost`；`clustering.KMeans`/`DBSCAN`/`GMM`；`decomposition.PCA`/`tSNE`/`UMAP`；`rl.QLearning`；`ga`/`ensemble`/`association`/`anomaly` |
| `z-util-monitor` | jar | JVM / 线程池 / OS / 网络监控 + 时序采样 + 指标导出 | `JvmMonitor`/`OsMonitor`/`NetMonitor`/`DiskMonitor`/`ThreadMonitor`、`platform.Platform`/`HostProbe`/`NetStatsProbe`（Linux `/proc` + macOS `sysctl`/`netstat` 双实现，接口隔离）、`sampling.Monitor`/`Sample`/`MetricDefinition`/`MetricsSampler`、`sampling.store.InMemorySampleStore`（FIFO/TTL/容量三重淘汰）/`FileSampleStore`（JSONL 落盘轮转）、`chart.TimeSeriesChart`/`ChartSeries`/`Sparkline`、`ExecutorManager`/`FixedMonitorableExecutor`、`MetricsRegistry`/`MetricsCollector`/`MetricsSnapshot`、`HtmlExporter`/`JsonExporter`/`ChartsHtmlExporter`、`AlarmService`/`LogAlarmService`/`ThreadPoolOvertimeAlarmPolicy` |
| `z-util-msg` | **pom 聚合** | **消息与外联通道（channel）家族**（2026-12-30 新增，mail 自 z-util-core 迁入）：跨通道统一模型/SPI + mail/webhook/sms 子件，打通 agent 时代各类消息渠道（邮件/群机器人/短信/自建网关） | `msg-core`（零依赖）：`Msg`（subject/content/receivers/params）、`MsgChannel` SPI、`MsgResult`（失败不抛异常）、`MsgRegistry`（按名注册/投递）；`msg-mail`：`Mail`/`MailConfig`（163/QQ/Gmail 快捷）、`SendMailUtil`（SMTP/附件/HTML/TLS）、`MailChannel` 适配；`msg-webhook`：`WebhookChannel` 基类（POST JSON + 超时归一）+ `DingTalkChannel`（HMAC-SHA256 加签）/`WecomChannel`（key 鉴权）/`FeishuChannel`（timestamp+sign 进 body）/`GenericWebhookChannel`（任意 URL，自建网关/n8n/z-ops 回调）；`msg-sms`：`HttpSmsChannel`（通用 HTTP 网关：mobile/templateCode/params + 鉴权头，覆盖自建/聚合网关），带签名厂商 API 经 SPI 扩展；webhook/sms 签名用 JDK HMAC、JSON 走自研 parser-json，零新增第三方依赖 |
| `z-util-devops` | **pom 聚合** | DevOps 三件：Git (JGit/Shell) + GitHub API、Docker 客户端、Nexus REST | 见下表 |
| `z-util-distribute` | jar | 分布式 ID：Snowflake / Segment / NanoId / UUID v7 | `sequence.SnowflakeIdWorker`（`(workerId, datacenterId)` → `nextId()`）、`Sequence`、`SegmentIdGenerator`、`NanoId`（`new NanoId(size, alphabet).next()`）、`UuidV7.next()`/`fromMillis`/`toUuid`、`SystemClock` |
| `z-util-text` | jar | 文本能力：中英混合分词 / Okapi BM25 / token 估算 / 本地哈希向量 + 余弦 / Markdown 切块（2026-12-05 收编 z-kb / z-vector / z-memory / z-llm-gateway 四处重复实现） | `token.MixedTokenizer`（CJK unigram+bigram + 停用词）、`token.TokenEstimator`（CJK 1:1 / 宽字符 2:1 / ASCII 4:1）、`bm25.Bm25Index`（k1/b 可注入）、`vector.HashingEmbedding`（FNV-1a 特征哈希 + L2 归一化）/`vector.Cosine`、`chunk.MarkdownChunker`/`chunk.TextChunk` |
| `z-util-kv` | jar | 嵌入式有序 KV 引擎（LSM-Tree）：WAL 崩溃恢复 / MemTable / SSTable 前缀压缩块 + 块级 CRC32 + Bloom + footer / MANIFEST+CURRENT 原子切换 / 快照隔离 / 原子写批 / L0–L3 分级压缩 / verify / backup（2026-12-22 收编自 `z-kv`，零第三方运行时依赖） | `KvStore`（`open`/`inMemory`、`put`/`get`/`delete`/`scan`/`scanPrefix`/`scanPrefix`、`write(WriteBatch)`、`snapshot`、`flush`/`compact`、`verify`/`backup`/`metrics`）、`WriteBatch`、`Snapshot`、`Options`、`BloomFilter`、`Wal`、`MemTable`、`SSTableWriter`/`SSTableReader`、`MergingIterator`/`ReverseMergingIterator`、`Manifest`、`KvMetrics`、`RecoveryReport`/`VerifyReport` |
| `z-util-pattern` | **pom 聚合** | GoF + 行为模式 + 校验原语聚合件（`z-util-pattern-chain`/`-classic`/`-command`/`-composite`/`-memento`/`-pool`/`-validation`/`-cache` 子件各自成坐标；经典微模式 builder/event/factory/register/state/strategy/template/visitor/spi/stream 已合并进 `z-util-pattern-classic`） | validation 面：`annotation.NotNull`/`Length`/`Pattern`/`Range`/`Email` 与同名 `*Validator`（2026-10-02 自 `z-util-validation` 降级收编，零内部依赖）；cache 面（`z-util-pattern-cache` 子件）：`MemoryCache`/`WTinyLfuCache`/`CacheBuilder`/`LoadingCache`/`CacheManager`（进程内实现，无 Redis / 远端后端） |
| `z-util-ch` | jar | 中文工具：中文判断/身份证/金额/星期（2026-12-29 起 pinyin4j 退场，拼音转换移除） | `ChineseTextUtil`、`IdcardUtil`、`MoneyUtil`、`NumberChineseUtil`、`WeekUtil` |
| `z-util-strategy` | jar | 决策引擎（2026-10-13）：决策包快照 + 灰度分流 + 试运行影子 + 对照组 + 可解释 trace；规则是对象化条件表达，内部编译成 DSL 交给 `z-util-expr` 内置 SQL 求值 | `DecisionEngine`（current/candidate 双槽 + `AtomicReference` 原子切换）、`DecisionPackage`（不可变快照 + 版本 + `RunMode` DRAFT/TRIAL/ACTIVE）、`DecisionResult`（`decision` + `shadow` + `effectiveOutcome`）、`TrafficPolicy`（稳定哈希分流）、`ControlPolicy`（对照组放行）、`DecisionMetrics.InMemory`；`rule.Rule`/`Condition`/`Conditions`/`Effect`/`MatchSpec`/`RuleEvaluator`；`loader.DecisionPackageLoader`（Java builder + JSON/YAML，条件支持 DSL 文本与结构化两种写法）。设计见 `_doc/001_arch/04-strategy-engine.md` |
| `z-util-sensitive` | jar | 敏感识别引擎（2026-10-13）：敏感词 DFA + PII 校验位 + 脱敏，零第三方依赖 | `SensitiveDetector`（词库热更新走 volatile 换引用）、`DfaMatcher`（构建后不可变、多线程共享）、`WordDictionary`/`WordEntry`、`SensitiveResult`（带区间，可 `mask`）、`MaskStyle`/`MaskUtil`；`pii.IdCardRule`（GB11643 校验位）/`BankCardRule`（Luhn）/`MobileRule`/`EmailRule`/`IpRule`/`UrlRule`。选型与不做什么见 `_doc/001_arch/03-sensitive-detect-engine.md` |
| `z-util-cli` | jar | 命令行解析（Default）+ OptionGroup + HelpFormatter | `CLI`、`CommandLine`、`CommandLineParser`、`DefaultParser`、`help.HelpFormatter` |
| `z-util-bc` | jar | 字节码 + 源码工具集（字节码模型/自研编织/内存编译；2026-10-02 收编 z-util-source 为源码面，compiler 孤岛死码随迁删除） | `bytecode.*` class 模型、`compile.CFJavaCompiler`/`MapClassLoader`、`weave.*`；`source.parser.SourceCodeParser`（自研 JavaLexer）、`source.define.ByteCodeParser`/`ByteCodeGenerator`（契约）+ `parser.ByteCodeParserImpl`/`generator.ByteCodeGeneratorImpl`、`source.generator.JavaSourceGenerator` + `diff.ClassInfoDiffer`、`source.generator.info.ClassInfo`/`FieldInfo`/`MethodInfo`、`source.analyser.AnalysisContext` |
| `z-util-serialize` | **pom 聚合** | 跨语言、schema-first、零拷贝编解码（5 个子模块） | 见下表 |
| `z-util-coder` | **pom 聚合** | 编译期代码生成引擎（2026-11-19）：Lombok 性质特性集 + MapStruct 性质转换集 + SPI/元模型集（7 个子模块） | 见下表 |
| `z-util-doc` | **pom 聚合** | 纯文件解析家族（2026-11-19）：**零 Apache 依赖**（不用 POI/PDFBox，纯 JDK），每种格式一个子模块 + define 通用层；MinerU 形态的组装留给上层 | 见下表 |
| `z-util-all` | **pom（umbrella）** | 只含 `<dependencyManagement>`，**没有任何 `<dependencies>`、不产出 jar** | 版本表（`<dependencyManagement>`）覆盖 **47 条**坐标（含 `z-util-all` 自身；不是"全部模块"：2026-10-03 删除了已收编的 `z-util-proxy`，2026-10-13 增 `z-util-strategy` 与 `z-util-sensitive`，2026-11-19 增 doc 家族六件，2026-12-25 增 strategy-center / strategy-admin；2027-01-02 `z-util-cron` 并入 `z-util-core` 后 49 条；同日增 `z-util-http-common` 后 50 条；同日退役 expr-js/groovy/lua 后 49 条；同日退役 strategy-center/admin 后 47 条） |
| `z-util-ioc` | jar | 轻量 IoC 容器（Guice 形接口 + JSR-330 注解）+ AOP 集成 | `Injector`/`Module`/`Scopes`、`binder.Binder`/`DefaultBinder`/`ConstantBindingBuilder`、`context.ClassPathApplicationContext`、`core.DefaultBeanRegistry`/`BeanDefinition`、`inject.*`、`aop.AopModule`/`AopProxyPostProcessor`/`ClassMatcher` |
| `z-util-aop` | jar | `@Advise` / `Intercept` 拦截器 + `ProxyFactory`（零内部依赖） | `Advise`、`Intercept`、`ProxyFactory` |

### `z-util-parser` 的 8 个子模块（根级聚合件，ANTLR `.g4` + 自研 `z-util-dsl` 动态解析）

| 子模块 | 内容 |
|--------|------|
| `z-util-parser-json` | `JSONParser` + `JsonObject`/`JsonArray` + `JsonUtil` + `BeautifyJsonUtils` + 序列化注解/`serializer.*` + JSON Schema 子集校验 `com.zifang.util.json.schema`（`JsonSchema`/`JsonSchemaValidator`，见 `16-json-schema-validation.md`；依赖 `z-util-dsl`） |
| `z-util-parser-xml` | `XDocument`/`XElement`/`XAttribute` 模型 + XPath 查询 + 注解绑定（`AnnotationIntrospector`） |
| `z-util-parser-yaml` | `YamlG4Parser` + `SimpleYamlParser` + `SnakeYamlBackend` 门面 |
| `z-util-parser-csv` | `CsvReader`/`CsvWriter`/`CsvG4Parser` + `CsvCharsetDetector` |
| `z-util-parser-toml` | `TomlParser`/`TomlG4Parser`/`TomlDocument` |
| `z-util-parser-ini` | `IniParser`/`IniG4Parser`/`IniSection` |
| `z-util-parser-properties` | `PropertiesParser`/`PropertiesG4Parser`/`PropertiesModel` |
| `z-util-parser-proto` | `ProtoParser`/`ProtoG4Parser` + `ProtoMessage`/`ProtoEnum`/`ProtoRpc`/`ProtoService` |

### `z-util-expr` 详情（根级单模块，完整占据原表达式家族坐标；ZLang 与内存 SQL 于 2027-01-02 合并）

| 子模块 | 入口 | 用途 |
|--------|------|------|
| `z-util-expr` | `ZLang` | **自研语言 ZScript**（2026-12-29 新增）：动态类型、if/while/for-in、具名与匿名函数（一等值+闭包）、list/map/range 字面量、字符串插值 `"hi {name}"`/`"hi ${name}"`、Elvis `?:`、安全导航 `?.`、内置类型方法式调用（`"a,b".split(",").join("-")`）、Java 对象绑定互操作（getter/public 字段直读）、60 个内置白名单函数；**语法糖（2026-12-31）**：`??` 空合并、`**` 幂、`+=`/`-=`/`*=`/`/=`/`%=` 复合赋值、`and`/`or`/`not` 关键字运算符、`->` lambda、`in` 成员判定、`${expr}` 插值、`for (x in y)` 括号可选；**G4 全管线（2026-12-31）**：`ZlangLexer.g4` + DynamicLexer 词法、`ZlangParser.g4` + G4TreeParser 语法（均 G4 驱动），`ZHandler` 枚举逐语法点产 `ZOpcode` 最小指令集执行码，`ZOptimizer` 多趟不动点优化（常量折叠/分支化简/跳转线程化/死代码消除/窥孔），`ZVm` 栈式执行含行断点与单步调试面（`breakpoint`/`onBreak`/`onStep`/`ZDebugFrame`），普通执行与调试执行统一为会话模型 `ZSession`（`ZLang.session()`/`debugSession()`，可取 `vm()`、会话日志 `logs()`/`logText()` 与状态/耗时/导出；调试会话继承同一抽象并支持暂停恢复与 `ZBreakpoint` 对象属性/JSON 导出）（后台执行、暂停/恢复、`stepOver/stepInto/stepOut`、暂停期动态增删改断点、结束/中止、快照与轨迹 JSON 导出）；断点以 `ZBreakpoint` 对象传入，支持多条断点并存及 `id/line/function/enabled/condition/hitCount` 属性；**码表与词法缓存（2027-01-02）**：`ZChunk.codeTable()`/`ZCodeTable` 把指令流编码为每条 4 int 的码表（整型词表与大端字节数组可无损往返，`ZOpcode.code()/of(int)` 编号），`ZTokenizer` 每线程复用已加载 `ZlangLexer.g4` 的 `DynamicLexer` 且 `DynamicLexer` 复用规则 `Matcher`；`CrossEngineParityTest` 39 场景 zlang/groovy/lua 三引擎对拍（groovy/luaj 仅 test 域）；**AI-friendly（2026-12-31）**：函数前后置契约 `require expr: msg` / `ensure expr: msg`（提升到入口/所有出口）、运行期断言 `check expr: msg`、显式能力声明 `caps [io, clock, host]`（未声明=不受限）、意图声明 `intent "..."`、结构化诊断 `ZLangException.code()/function()/stack()/hint()/toDiagnostic()`（`E_CONTRACT`/`E_ASSERT`/`E_CAP`/`E_CAPS`/`E_INTENT`/`E_SYNTAX` 等）、机器可读清单 `ZLang.manifest()`（确定性 JSON：intent/caps/函数契约/规模）；**三 DSL 融合（2026-12-31，见 `13-dsl-fusion.md`）**：表达式即 ZScript 原生表达式/`->` lambda，内置 `query(sql, tables?)` 调内存 SQL（`VirtualTableEngine`），内置 `shape(spec, input?, tables?)` 调对象整形（`ZShapeEngine`）且槽位可写 ZScript lambda；**脚本执行与对象整形原生化（2027-01-01，见 `14-zlang-script-execution.md`）**：try/catch/finally + throw（异常对象 code/message/line/function/stack/hint、finally 三路保证与 return/break/continue 内联、for-in 迭代器栈基线）、switch/case/default（首个命中短路求值、fallthrough、break 不越界）、import 模块（宿主 `ZLang.module(name, source)` 预注册、独立作用域导出顶层绑定、按 VM 缓存与循环导入检测）、执行预算 `maxSteps`/`maxDepth`/`timeoutMillis`（`E_LIMIT` 脚本不可捕获）、对象整形 13 个内置（`select/where/order/limit/one/group/fold/keyBy/tree/pivot/unpivot/get/set`）与 7 个聚合内置（`sum/avg/count/count_distinct/first/last/distinct`）原生接入（与 `shape` 共用 `ZShapeEngine` 语义）；**多脚本工程（2027-01-02）**：`ZProject` 脚本集合（`.script(path, source)`/`.entry(path)`/`ZProject.load(dir)`）跨文件 `import` 编译期解析、依赖图与拓扑顺序、工程级会话与按脚本归属的日志/错误/调用栈/断点（`ZBreakpoint.script(path)`）、确定性 JSON 清单与导出；**工程加载器（2027-01-02）**：`ZProjectLoader` 抽象分本地文件式 `ZLocalProjectLoader`（`ZProjectLoader.of(dir/file)`/`local(dir)` 按目录树扫描，入口/扩展名/递归/隐藏路径/绑定预算、重复 `load()` 刷新）与内存式 `ZMemoryProjectLoader`（`ZProjectLoader.memory()` 虚拟脚本 `.file(path, source)`/`.files(...)`/`.remove(path)`/`.clear()`，更新后重载），共用校验与构建流程；`ZProject.tree()` 返回 `ZProjectFolder` 文件夹树（`folder(path)`/`findScript(path)`/`allScripts()`）；**多脚本模块系统与入口函数（2027-01-02）**：显式 `export fn`/`export NAME =`/`export { ... }`/`export ... from`/`export * [as ns] from`，具名/别名/多行 `import { a, b as c } from mod`，显式导出模块隐藏私有绑定、无 export 模块兼容自动导出顶层绑定，重导出显式优先与星号冲突校验；工程入口支持 `path#function`（`.entry(path#function)`/`.entry(path, function)`，多 `main` 按入口选择）、`run(args...)` 传入入口参数、会话/调试沿用入口函数；简单缺省 `ZLang.runSource(source)` / `ZProjectLoader.run(dir[, entry])` / `ZProjectLoader.runSource(source)` / 内存加载器 `.run()`；**SQL 融合（2027-01-02）**：原 `z-util-expr-sql` 整体并入（`com.zifang.util.zlang.sql.*`），G4 词法/语法新增原生 SQL 语句（`SELECT`/`INSERT`/`UPDATE`/`DELETE`；SQL 关键字为大小写不敏感软关键字，与普通业务代码同脚本混写），编译期按语法树重建规范 SQL 并收集表变量，运行时经隐藏内置 `__zlang_sql__` 交给 `VirtualTableEngine`：表取脚本同名 list 变量、DML 回写原表 list 并返回影响行数、错误带脚本行号；`query(sql, tables?)` 保留兼容 |

> 语法参考来源与退役说明（2027-01-02）：原参考宿主模块 `z-util-expr-js` / `z-util-expr-groovy` / `z-util-expr-lua` 已退役删除，原 `z-util-expr` 家族仅保留 ZScript 模块（现以根级坐标 `z-util-expr` 承载）；原 `z-util-expr-sql` 能力已并入本模块。ZScript 语法糖主要参考 Groovy（Elvis/安全导航/方法式调用/`**`/复合赋值/`->` lambda）、Lua（`and/or/not` 关键字运算符与「返回操作数」语义）与 JS/C#（`??`、`${}` 等）；这些参考与语义对拍由 `z-util-expr` 的 test 域直连 `groovy 3.0.19` / `luaj-jse 3.0.1` 完成（39 场景三引擎对拍），运行时零第三方依赖。

对象整形是"取数链"的最后一段，引擎为 `z-util-expr` 的 `ZShapeEngine`（2026-12-31 起支持 `ShapeFunction` 可插拔函数槽位），算子实测 15 个：`from` `select` `where` `order` `limit` `one` `group` `fold`
`map` `keyBy` `tree` `pivot` `unpivot` `get` `set`。它不带语法解析器 —— 程序形状就是 JSON
（保序 Map/List 树），任何给出这种树的解析器解析出来即可执行：

```java
// 库里取原始数据 → 内存 SQL 出二维表 → ZShapeEngine 抬成渲染要的结构
InMemoryTables mem = new InMemoryTables(dynamicQuery)
        .load("t_order", Query.select().from("t_order"))
        .index("t_order", "user_id");
Object doc = mem.shape(spec);          // spec 就是 JSON 树；new ZShapeEngine(source).shape(spec) 等价
```

### `z-util-devops` 的 3 个子模块（2026-10-01 由单 jar 拆分；三包实测零互耦，按需引用）

| 子模块 | 内容 |
|--------|------|
| `z-util-devops-git` | `git.operations.GitClient` + `jgit.JGitExecutor`/`shell.ShellExecutor`；`git.github.GithubApiWrapper` 与 `Repository`/`PullRequest`/`Issue`/`Release`/`Action`/`Organization`/`User` ApiWrapper（依赖 core + parser-json + jgit；GitHub 走自研 REST 封装） |
| `z-util-devops-docker` | `docker.DockerClient`/`DockerCommandClient` + `docker.dto.*`（依赖 core + parser-json） |
| `z-util-devops-nexus` | `nexus.NexusComponentManager`（依赖 parser-json；HTTP 走 JDK HttpClient） |

原 `z-util-devops` 聚合 jar 的消费者注意：它现在是 **pom 聚合件，不再产出 jar**——请按需改引上面三个子件（与 `z-util-parser` 家族同一用法）。

### `z-util-serialize` 的 4 个子模块

| 子模块 | 内容 |
|--------|------|
| `z-util-serialize-schema` | 纯注解：`@ZMessage` `@ZField` `@ZEnum` `@ZMap` `@ZOneof` + `FieldType`（零运行时依赖） |
| `z-util-serialize-core` | 线格式与编解码：`ZSerializer`/`ZDeserializer`/`FieldIndex`/`Header`/`IndexBuilder`/`Codec`/`CodecConfig`/`CodecRegistry`；Schema 演进兼容检查 `SchemaCompatibility`（`check`/`checkOrThrow`）与跨语言黄金向量测试 `CrossLanguageGoldenTest` |
| `z-util-serialize-codegen` | 注解处理器 `ZSerializeProcessor`：生成零反射的 Serializer/Deserializer（模块自身 main 编译禁用注解处理，testCompile 真实跑处理器生成 `SimpleUserCodec`；原 `serialize-it` 的 `GeneratedCodecTest` 与 `CodeGenVsReflectBench` 已收纳在本模块 `src/test`） |
| `z-util-serialize-json` | 互通转码器 `JsonTranscoder`（基于自研 `z-util-parser-json`，零 Jackson） |

压缩实现目前只有 `GzipCompressor`（+ `AesGcmEncryptor`）；[`_doc/001_arch/06-wire-format.md`](_doc/001_arch/06-wire-format.md)
里写的 zstd / lz4 仍是设计目标，代码里还没有对应类。

### `z-util-coder` 的 6 个子模块（2026-11-19）

编译期代码生成引擎：标准 `javax.annotation.processing` 注解处理器 + javac AST 注入
（TreeMaker 直改 JCClassDecl，Lombok 同款机制），运行需 `-XDaccessInternalAPI` +
4 条 `--add-exports jdk.compiler`（见 `_doc/001_arch/09-coder-engine.md`）。
特性分两条产物通道：**AST 注入**（成员长在注解所在类上，IDE 需插件感知，适合纯 javac/Maven 工具链）
与 **Filer 源码生成**（生成伴生类，IDEA 开注解处理即零爆红，mapper/service/meta 都走这条）。

| 子模块 | 内容 |
|--------|------|
| `z-util-coder-annotations` | 纯注解（`@ZData` `@ZGetter` `@ZSetter` `@ZToString` `@ZEqualsAndHashCode` `@ZNonNull` `@ZAllArgsConstructor` `@ZNoArgsConstructor` `@ZRequiredArgsConstructor` `@ZBuilder` `@ZSlf4j` `@ZMapper` `@ZMapping` `@ZMapperConfig` `@ZAutoService` `@ZImmutable` `@ZMetaModel`，全 SOURCE retention，零运行时依赖） |
| `z-util-coder-core` | 处理器内核：`AbstractCoderProcessor`（SPI `CoderHandler` 分发）+ `ModelBuilder`（javax.lang.model → TypeModel）+ `AstMemberEmitter`（javac AST 注入成员）+ `Expr`/`Stmt`/`TypeRef` 表达式模型 + `FilerSourceEmitter`（生成新类）。模块自身 `<proc>none</proc>` |
| `z-util-coder-bean` | Lombok 性质特性集：8 个 handler（Accessor/ToString/EqualsHashCode/Constructor/Builder/Logger/Data/Immutable），注解处理器 `ZBeanProcessor`；`@ZImmutable` 走 Filer 通道生成 `Immutable{Xxx}`（对标 AutoValue：全 final 字段 + of 工厂 + equals/hashCode/toString，属性认 getX/isX/record 风格三种命名） |
| `z-util-coder-mapper` | MapStruct 性质转换集：`@ZMapper` → 生成 `{Interface}Impl`（同名字段映射、null 守卫、`@ZMapping` source/target/ignore/expression/constant、嵌套 mapper、unmappedTargetPolicy），注解处理器 `ZMapperProcessor` |
| `z-util-coder-service` | SPI 注册集（对标 AutoService）：`@ZAutoService({接口...})` → 编译期合并生成 `META-INF/services/{接口}`，多 provider 自动合并去重、provider 未实现接口直接编译报错，注解处理器 `ZServiceProcessor` |
| `z-util-coder-meta` | 元模型集（对标 JPA Metamodel / QueryDSL 字段引用）：`@ZMetaModel` → 生成 `{Class}_` 字段常量类（UPPER_SNAKE_CASE 常量 + `ENTITY` + `ALL`），动态拼 SQL 用常量代替裸字符串，注解处理器 `ZMetaModelProcessor` |

家族内依赖：`bean` / `mapper` / `service` / `meta` → `annotations` + `core`；集成测试不再单设 `coder-it` 模块，直接落在这四个模块的 `src/test` 里（各自 `testCompile` 跑注解处理器）。
`annotations` 与 `core` 是零内部依赖（core 只依赖 javac 内部 API，不依赖任何 z-util-* 模块）。

### `z-util-office` 下线（2026-11-19 标记，2026-11-20 物理删除）

POI/PDFBox 路线的 `z-util-office` 已从仓库删除（模块目录、根 pom `<modules>`、DM、`z-util-all` BOM 同步清理），版本随 1.2.13 发布后中央/本地不再有新构建；文档解析需求由 `z-util-doc` 家族（零 Apache 依赖）承接。

### `z-util-doc` 的 13 个子模块（2026-11-20）

零第三方依赖：纯 JDK（zip / Inflater / DOM），**不依赖 POI / PDFBox**；统一文档模型 + Reader SPI 定义在 `-define`，
各格式子模块只依赖 `-define`。典型组装：`new DocReaders().register(new PdfDocReader(), ...).readToMarkdown(bytes)`；
上层要组 MinerU 形态（版面分析/OCR/表格/公式识别管道）时在此家族之上叠层，z-util 不做 ML。

| 子模块 | 职责与关键入口 |
|------|------|
| `z-util-doc-define` | 通用层：`DocDocument`/`DocMeta` + sealed `DocBlock`（Paragraph/Heading/ListItem/Quote/CodeBlock/Table/Image，嵌套 record）+ `DocSpan`；`DocReader` SPI（`supports(byte[])` 深度嗅探 + `read`）；`DocFormatDetector`（魔数：`%PDF`/OLE2/zip 容器细分/RTF/HTML）；导出器 `MarkdownExporter` / `PlainTextExporter` / `HtmlExporter` + `DocConverter` 门面；`DocReaders` 注册表（手工 register 或 `discover()` ServiceLoader） |
| `z-util-doc-txt` | `TxtDocReader`：纯文本按空行分段，UTF-8 严格解码失败回退 GBK |
| `z-util-doc-docx` | `DocxDocReader` + `DocxWriter`：OOXML 读写（zip+DOM，禁 DTD 防 XXE）；标题样式/numPr 列表/表格 gridSpan·rowspan/图片 rels/core.xml 元数据；写入器零依赖产出 Word 可开文档 |
| `z-util-doc-epub` | `EpubDocReader`：container.xml→OPF→spine 顺序解析 XHTML 章节，h1-h6/列表/表格/图片/行内样式 |
| `z-util-doc-html` | `HtmlDocReader`：零依赖 HTML（不用 jsoup），h1-h6/内联样式/嵌套列表/表格 th·colspan·rowspan/引用/pre 语言标注/50 实体/meta 提取/GBK 等声明解码，宽容未闭合标签与裸属性 |
| `z-util-doc-word` | `WordDocReader`：二进制 Word 97-2003（FIB/CLX piece table、CHPX/PAPX sprm、STSH 样式继承、域指令丢弃、列表定义与计数渲染编号文本、表格纵向合并（TC80 fVertMerge/fVertRestart）、OfficeArt 图片、页眉页脚/脚注/批注、SummaryInformation 元数据） |
| `z-util-doc-xlsx` | `XlsxDocReader` + `XlsxWriter`：OOXML 表格读写（共享字符串/内联字符串/公式/日期序列号/合并单元格/隐藏表）；写入器零依赖产出 Excel/WPS 可开的工作簿 |
| `z-util-doc-pptx` | `PptxDocReader` + `PptxWriter`：OOXML 演示文稿读写（sldIdLst 顺序、形状文本与加粗斜体、a:tbl 表格、p:pic 图片、备注页）；写入器零依赖产出含母版/主题的演示文稿 |
| `z-util-doc-ppt` | `PptDocReader` + `HslfDocument`：PowerPoint 97-2003 二进制（HSLF）自研解析，零 POI 依赖；覆盖增量保存链（UserEditAtom→持久化目录）、播放顺序还原（SlideListWithText 顺序表）、绘图文本 + 大纲文本双来源、占位符标题判定、备注页、Pictures 流内嵌图片 |
| `z-util-doc-ole` | `CfbReader`：OLE2 / Compound File Binary 容器读取（FAT / DIFAT / miniFAT / 目录 / 流提取），doc 与 xls 共用 |
| `z-util-doc-xls` | `XlsDocReader`：二进制 Excel 97-2003 / BIFF（BOUNDSHEET 表目录、SST+CONTINUE 共享串、RK/MULRK/FORMULA 缓存值、FORMAT/XF 日期时间格式、BIFF2-5 降级、代码页、NOTE→OBJ→TXO 批注链） |
| `z-util-doc-rtf` | `RtfDocReader`：RTF 字符级解析（分组栈、\par 段落、\b/\i/\strike 样式、U+ 与 ANSI 转义、表格（\trowd/\cell/\row）、列表（\listtext 标签 + \ilvl 层级）、\pict 图片（hex/\bin、blip 定型与签名嗅探）、字体表/颜色表/样式表等目的地跳过） |
| `z-util-doc-pdf` | `PdfDocReader` + `PdfWriter` + `PdfParser`：经典 xref + xref 流（1.5+ 对象流 + Prev 链）、Flate/LZW/ASCIIHex/ASCII85/RunLength + PNG 预测器、内容流解释器（Tj/TJ/Td/TD/Tm + 表单 XObject）、ToUnicode CMap、Type3 字体字宽、字号启发式版面（标题/段落/列表/简易表格）、图片解码（DCT 原样 + Flate 位图封装 PNG + SMask alpha）；写入器生成带 Type0/ToUnicode 的可读文本 PDF；加密 PDF 拒绝 |
| `z-util-doc-odf` | `OdtDocReader` / `OdsDocReader` / `OdpDocReader`：ODF 家族（段落/标题/列表/表格/图片/字符样式、ODS 单元格类型与公式与合并跨度、ODP 幻灯片标题与备注、master-page 页眉页脚 `[页眉]/[页脚]`） |

---

## 🏗️ 项目结构

```
z-util/
├── pom.xml                # 根聚合 POM：无 parent，<revision> 统一版本，DM 自供全部第三方+自家构件版本
├── z-util-core/           # 基础库（47 个包：auth/lang/io/jwt/encrypt/ratelimit/resilience/meta/sandbox/time/cron/...）
├── z-util-{aop,ioc,proxy,cache,validation,bc}/          # 容器、切面、代理、缓存、校验、字节码+源码工具
├── z-util-dsl/            # 自研 lexer/parser/AST 内核，运行时加载 .g4（不再分子模块）
├── z-util-parser/         # 聚合 POM → 8 个格式子模块
├── z-util-expr/     # 自研语言 ZScript（表达式/SQL/对象整形统一）
├── z-util-db/           # 数据源/方言/动态查询/内存表/ORM/分页插件/代码生成/读写分离/分库分表/分布式事务
├── z-util-http/           # JDK HttpClient 封装 + curl 解析 + JDK http server + SSE
│   ├── z-util-http-common/#   公共注解 + 请求/响应对象定义（零内部依赖）
│   ├── z-util-http-core/  #   执行器 / curl 解析 / SSE
│   ├── z-util-http-proxy/ #   注解声明 + JDK 动态代理
│   └── z-util-http-server/#   JDK com.sun.net.httpserver 简易服务
├── z-util-serialize/      # 聚合 POM → 5 个编解码子模块
├── z-util-coder/        # 聚合 POM → 7 个编译期代码生成子模块（Lombok 性质 + MapStruct 性质 + SPI/元模型）
├── z-util-doc/            # 聚合 POM → 13 个纯文件解析子模块（零 Apache 依赖：define/pdf/docx/doc/epub/txt/xlsx/pptx/ppt/ole/xls/rtf/odf）
├── z-util-{math,ml,workflow,media,visualization,monitor,devops,distribute,ch,cli}/
├── z-util-all/            # 只有 <dependencyManagement> 的 umbrella pom（不产出 jar）
├── _doc/                  # 文档，见文末「文档目录」
├── .github/dependabot.yml # Maven + GitHub Actions 每周一自动升依赖（分组 apache-commons/jackson/log4j/spring/testing）
└── LICENSE                # MIT
```

内部依赖（2026-10-19 用 XML 解析各模块 POM 的 `<dependencies>` 实测，不是画好看的图）：
`dsl` / `proxy` / `bc` / `pattern-composite` / `pattern-factory` / `pattern-register` 是零内部依赖的叶子；
`parser-json → dsl`；`core → parser-json, pattern-cache, pattern-composite, pattern-factory`；
`aop → bc, core`；`pattern-cache → pattern-register`；`ioc → aop, core`；
`expr → dsl, parser-json`（三 DSL 融合与对象整形统一在 zlang，纯 JDK 内部件，运行时零第三方依赖）；`jdbc → aop, core, pattern-pool, expr, parser-json`（`distribute` 仅 test 域）；
`http-core → parser-json`；`http-proxy → core, http-core, parser-json`。
⚠️ 此前这份图里 `aop` 被写成叶子、`core` 被写成引 `aop`、`proxy` 被写成引 `core` —— 与 POM 实测逐条不符，已按实测重写。
编译顺序由 Maven 保证；反向引用（例如 `expr-*` 引 `jdbc`）会形成环，不要加。

---

## 🔧 技术栈

| 层级 | 技术（版本取自根 POM `<properties>` 与各模块 POM 实测） |
|------|------|
| 语言 / 运行时 | Java 17（`compile.version=17`） |
| 版本口径 | **无父链**：全部第三方版本由本仓根 POM 的 `<properties>` + `<dependencyManagement>` 自供，另含 25 条传递依赖连贯性锚点（把上游 pom 自己带的传递件按坐标钉死） |
| 关键第三方版本 | `log4j 2.26.1`、`slf4j 2.0.16`（`log4j-slf4j2-impl` 只认 SLF4J 2.x 的绑定机制）、`junit 5.11.4`（2026-12-29 全景复核：netty/protobuf-java/guava/antlr/jsoup/javaparser/pdfbox/poi/github-api/kotlin/objenesis/commons-* 等孤儿 DM 已删，仓内零消费；**groovy 3.0.19 / luaj-jse 3.0.1 留 test 域**——供 `z-util-expr` 对拍（原 expr-groovy / expr-lua 参考宿主模块已退役）；**druid / HikariCP 降 test 域**——连接池默认实现切自研 ZPoolDataSource，二者仅作对照基准，运行时零连接池第三方依赖） |
| 测试 | JUnit Jupiter 5.11.4（2026-12-29：414 个 JUnit4 测试文件全量迁移到 Jupiter——import/注解/assert 参数序/`@Test(expected)`→`assertThrows`/`@Rule TemporaryFolder`→`@TempDir`，仓内零 `org.junit.*`/`junit.framework.*` 残留）；`junit-vintage-engine` 与 `hamcrest-core` 已退场；surefire / failsafe 在根 POM `<pluginManagement>` 钉 `2.22.2`，jar `3.3.0`、resources `3.3.1` |
| JSON | 自研 `z-util-parser-json`（`.g4` + 自研 DSL 解析器，非 Jackson）；**全仓零 Jackson**（2026-10-15 起 `jackson.version` 与 4 条 DM 已撤，JSON 能力全走自研件） |
| 解析 | ANTLR `.g4` 语法定义 + 自研 `z-util-dsl` 动态词法/语法解析（DynamicLexer/DynamicParser 运行时构建，非 ANTLR 代码生成）；ANTLR runtime / jsoup / Guava 孤儿 DM 已删（2026-12-29）。**家族路线统一（2026-12-29）**：全部格式/语言解析器词法层一律走 G4 动态词法（`DynamicLexer` + `.g4`）——parser 家族 8 格式（json/xml/yaml/ini/toml/csv/properties/proto）与 zlang 均已落地；缩进与编程语言类语法层保持手写递归下降。**脚本语言（2026-12-29）**：ZScript 为自研主力脚本引擎；groovy/luaj 降 test 域参考，39 场景三引擎对拍锁定语义一致性，groovy/lua 的舒适语法（Elvis/安全导航/方法式调用）已吸收进 ZScript。**编程语言语法层 G4 化（2026-12-31）**：ZScript 词法与语法均由 `.g4` 驱动（`ZlangLexer.g4` + `ZlangParser.g4` + `G4TreeParser`），编译走 `ZHandler` 枚举 → `ZOpcode` → `ZOptimizer` → `ZVm` 字节码管线，并支持源码行断点与单步调试 |
| HTTP | JDK 17 `java.net.http.HttpClient`（client，SSE/multipart/超时映射由 z-util-http-core 自研补齐，OkHttp 全线退场 2026-12-30）、JDK `com.sun.net.httpserver`（server）；netty 孤儿 DM 已删（2026-12-29，全仓无一处 `io.netty` 代码） |
| 数据 | `z-util-db`：mysql-connector-j 26.7.0 + `jakarta.persistence-api` 3.0.0（compile）+ H2 2.2.224（`test` scope）。**连接池自研（2026-12-30）**：默认数据源为 `ZPoolDataSource`（`pattern-pool` 的 ObjectPool 之上，`ZPoolConfig` Hikari 风格配置面 + `ZPoolMetrics`），`DataSourceRegistry` 已切自研池；Druid 1.2.28 与 HikariCP 6.3.3 同降 `test` scope，仅作对照基准（`ZPoolVsDruidBenchmark` / `ZPoolVsHikariBenchmark`），运行期零连接池第三方依赖。MyBatis 已完全移除（2026-12-29）：注解集收敛为自研 `define.*`（`@ResultMap`/`@MapKey` 补齐 XML resultMap 复用与 Map 聚合键），运行期按类名反射兼容外部 MyBatis 注解的字符串匹配逻辑保留（零依赖） |
| Office | 零 Apache 依赖（POI/PDFBox 路线已随 `z-util-office` 删除，孤儿 DM 已于 2026-12-29 清理；文档解析由 `z-util-doc` 家族纯 JDK 实现） |
| 字节码 | 全自研（`z-util-bc`：class 模型/解析器/写入器/帧计算/CodeShift 重排/编织；2026-12-28 org.ow2.asm 9.7 依赖退场，cglib/javassist/javaparser 早已无消费方，孤儿 DM 已删）、jol-core 0.17（`test` scope） |
| 运维 | JGit 5.13.5.202508271544-r（根 DM 属性 `jgit.version`）、Docker CLI/HTTP、Nexus REST、GitHub 自研 REST 封装（github-api 孤儿 DM 已删 2026-12-29） |
| 模块内字面版本钉（现状） | 0 处（2026-12-30 全部收编根 DM：groovy 3.0.19、luaj-jse 3.0.1、H2 2.2.224、HikariCP 6.3.3、mysql-connector-j 26.7.0、jakarta.persistence-api 3.0.0、org.eclipse.jgit 5.13.5.202508271544-r 共 7 个坐标进 DM 属性，解析版本逐一回读零漂移；同轮把 DM 里 jakarta.annotation/servlet/junit-platform/opentest4j 字面量改属性，删掉 javax.annotation/validation 两个死属性）；kryo / junit:junit 4.13.2 / hamcrest-core / vintage-engine 已删（2026-12-29，JUnit4→Jupiter 全量迁移后测试台仅剩 junit-jupiter） |
| Java EE 口径 | `jakarta.inject-api 2.0.1`（2026-12-30 自 javax.inject 1 迁入，JSR-330 收口，全仓 javax 命名空间清零）、`jakarta.annotation-api 2.1.1`、`jakarta.servlet-api 6.0.0`、`jakarta.validation-api 3.0.2`、`jakarta.mail 2.0.1`（z-util-msg-mail，2026-12-30 起自 core 迁出）、`jakarta.persistence-api 3.0.0`（2026-10-30 SB3 火车整体从 javax 迁 jakarta；JAXB 已于 2026-10-13 全域退场，XML Bean 绑定走自研 `z-util-parser-xml`；bean 校验不引第三方 validation，走自研 `z-util-pattern-validation`） |
| 构建 | Maven + flatten-maven-plugin（CI-friendly `${revision}`）；`.env` / `.gnupg` 已被 `.gitignore` 排除 |

---

## 🚀 快速开始

### 引入某个模块（推荐：只拿你要的那一件）

```xml
<dependency>
    <groupId>io.github.yuku123</groupId>
    <artifactId>z-util-core</artifactId>
    <version>1.2.8</version>
</dependency>
```

### 用 `z-util-all` 统一版本（注意：它不是"一把梭全拿"）

`z-util-all` 的 packaging 是 `pom`，内部**只有 `<dependencyManagement>`**、没有 `<dependencies>`，
所以把它当普通依赖引入**不会带来任何 jar**。正确用法是 import 成 BOM，再声明需要的模块：

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.github.yuku123</groupId>
            <artifactId>z-util-all</artifactId>
            <version>1.2.8</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>io.github.yuku123</groupId>
        <artifactId>z-util-db</artifactId>   <!-- 版本由上面的 BOM 提供 -->
    </dependency>
</dependencies>
```

它的版本表实测覆盖 47 条坐标（core / monitor / parser-json / math / media / wf /
visualization / jdbc / http / ml / devops / devops-git / devops-docker / devops-nexus / pattern /
distribute / ch / strategy / sensitive / parser-xml / dsl / cli / coder-annotations /
coder-core / coder-bean / coder-mapper / coder-service / coder-meta / z-util-all /
doc-define / doc-txt / doc-docx / doc-doc / doc-epub / doc-pdf / doc-xlsx / doc-pptx /
doc-ole / doc-xls / doc-rtf / kv / http-common）。

> 2027-01-02 退役 `z-util-expr-groovy` / `-lua` / `-js` 后，`z-util-all` 版本表移除 `z-util-expr-js`（表内不再引用任何 expr 模块；http 家族 `z-util-http` / `z-util-http-common` / `z-util-http-core` 仍在表内），版本表由 50 条降为 49 条；同日退役无消费的 `z-util-strategy-center` / `z-util-strategy-admin` 后降为 47 条。
`z-util-cache`（已降 `z-util-pattern-cache`）、`z-util-ioc`、`z-util-aop`、`z-util-validation`（已降 `z-util-pattern-validation`）与各 `serialize-*`、其余 `parser-*` /
`expr-*` 子模块**不在** `z-util-all` 里 —— 引这些要么显式写版本，要么直接用根 `z-util` POM 的 DM（那里覆盖 **80** 个自家构件，其中 jar 件 **72** 个、聚合 pom 件 8 个（2026-12-30 补齐 http-core/proxy/server、doc-html、expr-zlang 五件漏登；同日补登 dsl / expr / parser / pattern / codegen / doc / msg 七个聚合 pom 件；2027-01-01 删除 expr-el / expr-obj 两件后 97 / 87；2027-01-02 `z-util-cron` 并入 core 后 96 / 86；同日增 `z-util-http-common` 后 97 / 87；同日退役 expr-groovy/js/lua 三件后 94 / 84；同日退役 strategy-center/admin 两件后 92 / 82；同日删除空聚合层 `z-util-expr` 后 90 / 81 / 9；同日将 `z-util-dsl-kernel` 源码完整并入 `z-util-dsl` 后 89 / 81 / 8，DM 集合 = 已发布集合））。

### 本地构建

```bash
mvn clean install -DskipTests        # 编译 + 安装到本地仓库
mvn clean install -pl z-util-core -am -DskipTests   # 单模块（含其上游）
```

构建只需要 Maven 自己 + repo1 上能拉到的公开第三方件：本仓根 POM **没有 `<parent>`**，
第三方版本全部由本仓 `<properties>` + `<dependencyManagement>` 自供（25 条传递依赖锚点把上游 pom
自己带的传递件也按坐标钉死）。新增依赖时先在根 DM 里登记版本，模块 POM 不写字面版本，
也别再引入任何外部 parent/BOM。

### 常用入口

| 想做的事 | 入口类（`io.github.yuku123:z-util-*`） |
|----------|------|
| 判空/截串/集合运算 | `com.zifang.util.core.lang.StringUtil` / `CollectionUtil` / `Assert` |
| JWT 签发与校验 | `com.zifang.util.core.jwt.Jwt`（+ `Claims` / `HmacSha256`） |
| 分页返回体 | `com.zifang.util.core.meta.page.PageResult` / `PageRequest`（全站唯一口径） |
| 限流 / 熔断 | `core.ratelimit.SlidingWindowRateLimiter`、`core.resilience.CircuitBreaker` |
| JSON 读写 | `com.zifang.util.json.JsonUtil`（`toJson` / `parseObject` / `fromJson` / `getObject` / `getBoolean` …） |
| 取数 → 内存 SQL → 对象整形 | `com.zifang.util.db.*` + `com.zifang.util.zlang.sql.engine.VirtualTableEngine` + `com.zifang.util.zlang.shape.ZShapeEngine` |
| 进程内缓存 | `com.zifang.util.pattern.cache.CacheBuilder` → `LoadingCache` / `WTinyLfuCache` |
| 分布式 ID | `com.zifang.util.distributes.sequence.SnowflakeIdWorker` / `UuidV7` / `NanoId` |
| 二进制序列化 | `com.zifang.util.serialize.core.ZSerializer` / `ZDeserializer` + `@ZMessage` / `@ZField` |
| 声明式 HTTP 客户端 | `com.zifang.util.http.client.HttpExecutor` / `HttpRequestInvocationHandler` |
| 指标与导出 | `com.zifang.util.monitor.jvm.JvmMonitor` / `MetricsRegistry` / `JsonExporter` |
| 时序采样与趋势图 | `com.zifang.util.monitor.sampling.Monitor`（定时采集 → 内存/磁盘存储 → 查询绘图）、`InMemorySampleStore` / `FileSampleStore`、`TimeSeriesChart`（服务端 SVG，零第三方依赖） |

本仓**不是**服务，没有 `@RequestMapping`、没有 `application.yml`、没有 Dockerfile/compose/k8s 资产，
所以这里不列 API 路径表与部署章节。

---

## 🧪 测试

```bash
mvn test                     # 全量：请在 JDK 17 上跑（见下）
mvn test -pl z-util-pattern/z-util-pattern-cache -am
mvn test -Dtest=JsonUtilTest -pl z-util-parser/z-util-parser-json
```

- 规模（2027-01-01 实测）：主源 **1653** 个 `.java`、测试 **914** 个 `.java`；
  `z-util-core`(235)、`z-util-dsl`(116)、`z-util-ml`(86)、`z-util-bc`(78)、`z-util-db`(43)/`z-util-monitor`(42) 占了大头（按测试文件数）。
  `@Disabled` 共 5 处，全部是有理由的：需 MySQL 连接（`z-util-db` 2 处）、故意触发 OOM / StackOverflow 的 JVM 作业（`z-util-core` 2 处）、Lambda 泛型擦除作业（`z-util-core` 1 处）。
- surefire `argLine` 只留 `-Xss4m`（无 `--add-opens`）：项目口径是 Java 17（`compile.version=17`），全量 `mvn test` 需在 JDK 17 上跑。
- 部分用例碰外部世界，离线或无凭据环境会红：`z-util-devops`（GitHub API / docker 命令）、
  `z-util-db`（MySQL 连接串，另有一批走 H2）。这类失败不代表代码坏了，验证时可以先按模块跑：
  `mvn test -pl z-util-core,z-util-parser/z-util-parser-json,z-util-expr`。
- `z-util-http` 全量零出网：client 侧测试内自建 `com.sun.net.httpserver.HttpServer` 对它打接口
  （`HttpExecutorTest`/`HttpExecutorFullLoopTest`/`HttpExecutorTracePropagationTest`/`HttpExecutorWriteTimeoutTest`），
  server 侧用自家 `HttpExecutor` 回打自家 `HttpServerBuilder`（`HttpServerExecutorE2eTest`），离线全绿。
- 判"测过"要以 `mvn clean ...` 为准：增量构建会复用旧 `target/`，绿色不一定可信。

---

## 📦 发布到 Maven Central

```bash
bash _doc/003_script/deploy_maven_center.sh gpg-init    # 首次：生成 GPG 密钥环并写本地 .env
bash _doc/003_script/deploy_maven_center.sh publish     # mvn -B deploy -Pcentral -pl '!z-util-all' -DskipTests
bash _doc/003_script/deploy_maven_center.sh verify      # 回查中央是否可拉
bash _doc/003_script/install-settings.sh               # 把 server id=central 写进 ~/.m2/settings.xml
```

- 凭据只从**根目录 `.env`**（已 gitignore）读取，涉及的环境变量名：`CENTRAL_USERNAME`、`CENTRAL_TOKEN`
  （Central Portal User Token，不是 Bearer）、`CENTRAL_GPG_PASSPHRASE`、`GPG_KEY_ID`。README 与文档里**不写任何值**。
  GPG 密钥环用 `GNUPGHOME=./.gnupg`，不污染 `~/.gnupg`。
- 升版本是改根 POM 的 `<properties><revision>`（当前 `1.2.22`），**不要**用 `mvn versions:set` ——
  CI-friendly 版本 + flatten 插件下 `versions:set` 会写出一堆 `${revision}` 之外的脏值。
- `central` profile 追加 javadoc（`doclint=none`）、GPG 签名，并把 default-deploy 交给 `central-publishing-maven-plugin`
  （`maven-deploy-plugin` 在该 profile 下设 `skip=true`，避免重复 deploy）。
- 脚本默认带 `-pl '!z-util-all'`，但实测 `z-util-all:1.0.14` 的 pom 在 repo1 可读（且是它唯一的已发布版本，
  `1.0.13` 为 404）—— 说明 1.0.14 这一批是由组织的批量发布通道把聚合件也一起推上去的，脚本那行排除参数只描述它自己那条路径。

完整流程与避坑清单见 [`_doc/006_release/01-release-to-maven-central.md`](_doc/006_release/01-release-to-maven-central.md)
与 [`_doc/006_release/02-release-guide.md`](_doc/006_release/02-release-guide.md)。

---

## ⚠️ 实测坑（都还在代码里，不是历史故事）

1. **`JsonUtil` 把整数 `1` 读成 `false`。** `JsonUtil.getObject(json, "flag", Boolean.class)` / `fromJson(...)`
   走的是私有 `toBoolean(Object)`：非 `Boolean` 时退化成 `Boolean.parseBoolean(String.valueOf(v))`，
   于是 `{"flag":1}` → `false`（而不是 `true`、也不是异常）。
   另一路 `getBoolean(json, key)` 用的是 `toBooleanOrNull(...)`，只认 `Boolean` 与 `"true"/"false"` 字符串，
   遇到数字返回 `null`。写迁移/接第三方报文时，把 0/1 当布尔用一定要先归一化。
2. **字符串里的裸换行会让整份 JSON 作废。** `z-util-parser-json` 的
   `JsonLexer.g4` 里 `StringLiteral: '"' ~["\\\r\n]* ('\\' . ~["\\\r\n]*)* '"'` —— 字符串字面量内部禁止裸 `\r`/`\n`
   （token 之间的换行由 `EOL` 走 hidden channel，pretty JSON 没问题）。所以**一个未转义的换行会让整份文档解析失败**，
   整帧一起丢。产出侧要相信 `JsonUtil.toJson`：它会把 `\n`/`\t`/`\r` 转义（`JsonUtilTest` 有断言）。
   消费不可信来源时用 `parseObjectQuietly` / `parseToMap`（失败返回 null / 空 Map，不抛）。
3. **`z-util-all` 不聚合 jar**，只发版本号 —— 见「快速开始」，这是最容易踩的一条。
4. **`z-util-pattern-cache` 没有分布式后端**，只有进程内实现（W-TinyLFU / LRU / Loading / Transactional / Metered）。
   需要跨节点一致请另找 z-cache。
5. **`netty-all` 已从 POM 删除**（2026-12-29 依赖全景复核）：仓内零引用，`z-util-http` 不再声明；
   `guava`/`jsoup` 同样已从根 DM 删除（仓内零消费）。别据此推断本仓有 Netty 网关或 Guava 依赖（对标 Guava 的常用工具在 `z-util-core` 的 `lang` / `lang.collection` 里原生实现，不引入 Guava 依赖）。

---

## 🤝 贡献

- 新增模块：在根 POM `<modules>` 与 `<dependencyManagement>` 各加一条，子 POM 的 `<parent>` 指向 `z-util`（`${revision}`），
  第三方版本交给父链，别在模块里写字面版本。
- 收编优先于新写：全站的重复实现（ID、分页、JWT、限流…）都往这里收，收一份就删一份调用方的旧码。
- 提交前跑 `mvn clean install`（JDK 17），PR 只需描述动机与影响面。
- 一键提交推送（含敏感文件闸）：`bash _doc/003_script/push.sh`（脚本已按规范收进 `_doc/003_script/`，根目录不再放散落 `.sh`）。
- 发布后对账三件套（收编自 z-boot）：`python3 _doc/003_script/repo1_census.py`（逐坐标点 repo1 四件套）、`python3 _doc/003_script/published_graph_audit.py --only z-util`（发布 pom 的内部依赖边）、`python3 _doc/003_script/central_deployment_status.py`（Central 整批终态，需 `.env` 里的 `CENTRAL_USERNAME`/`CENTRAL_TOKEN`）。
- 文档收口守门：`python3 _doc/003_script/doc_audit.py z-util` 与 `python3 _doc/003_script/depth_check.py z-util`（CI 的 doc-gate 跑的就是这两条）。
- 文档只放 `_doc/`，根目录只留 `README.md`（见 `002_项目文档收口规范`）。

---

## 📄 License

MIT，见根目录 [`LICENSE`](LICENSE)；根 POM `<licenses>` 同样声明 MIT License。

_Maintained by the z-opc-foundation organization._

---

## 文档目录

本项目文档统一收口在 `_doc/` 下：

- [`_doc/001_arch/`](_doc/001_arch/) — 架构与发布文档：
  - [`00-overview.md`](_doc/001_arch/00-overview.md) — 项目总览：模块架构、核心功能、上下游、目录结构
  - [`06-wire-format.md`](_doc/001_arch/06-wire-format.md) — Z-Serialize 线格式规范（header/varint/schemaId/压缩加密；zstd、lz4 尚未落地为代码；含 Schema 演进规则与跨语言黄金向量）
  - [`01-pivot-handler.md`](_doc/001_arch/01-pivot-handler.md) — `engine.service.pivot` 的 `pivot` / `unpivot` 参数说明
  - [`02-resource-handler.md`](_doc/001_arch/02-resource-handler.md) — `engine.service.resourceHandler`：本地文件 / MySQL / 集群 / HDFS 读写与表映射
  - [`10-churn-target.md`](_doc/001_arch/10-churn-target.md) — `engine.service.target`：churn 的 target 生成
  - [`09-coder-engine.md`](_doc/001_arch/09-coder-engine.md) — 编译期代码生成引擎：javac AST 注入机制、`-XDaccessInternalAPI` 前提、与 Lombok/MapStruct 的偏离清单
  - [`04-strategy-engine.md`](_doc/001_arch/04-strategy-engine.md) — 决策引擎：决策包/灰度/试运行/对照组
  - [`11-zlang-syntax-absorption.md`](_doc/001_arch/11-zlang-syntax-absorption.md) — ZScript 多引擎语法特性对比与吸收建议：2 个在役 expr 子件与 Groovy/Lua/JS 参考语法来源盘点、吸收 8 项语法糖、G4→ZHandler→ZOpcode→ZOptimizer→ZVm 架构与断点调试面
  - [`12-zlang-ai-friendly.md`](_doc/001_arch/12-zlang-ai-friendly.md) — ZScript 的 AI-friendly 特性：Agent 友好语言共性调研、require/ensure/check 契约、caps 能力门禁、intent、结构化诊断、manifest 机器可读清单
  - [`13-dsl-fusion.md`](_doc/001_arch/13-dsl-fusion.md) — 三 DSL 融合：ZLang 表达式/`->` lambda、内置 `query` 内存 SQL、内置 `shape` 对象整形与 `ShapeFunction` 可插拔函数槽位
  - [`14-zlang-script-execution.md`](_doc/001_arch/14-zlang-script-execution.md) — ZScript 脚本执行五件套：try/catch/finally + throw、switch/case/default、import 模块、执行预算、对象整形算子与聚合原生化（13 整形内置 + 7 聚合内置，共 60 内置）
  - [`15-core-contract-convergence.md`](_doc/001_arch/15-core-contract-convergence.md) — 核心契约收敛：z-util-core 无框架错误码/异常/结果/分页/幂等键原语 + z-boot-web-starter TraceIdFilter/异常映射适配
  - [`16-json-schema-validation.md`](_doc/001_arch/16-json-schema-validation.md) — JSON Schema 校验：parser-json `com.zifang.util.json.schema` 子集关键字、路径语义、构造期 schema 校验
  - [`17-observability-metrics.md`](_doc/001_arch/17-observability-metrics.md) — 可观测性公共原语：W3C trace context、MDC/线程透传、`com.zifang.util.core.metrics` 指标门面与各仓接入方式
  - [`18-zlang-sandbox-diagnostics-manifest.md`](_doc/001_arch/18-zlang-sandbox-diagnostics-manifest.md) — ZLang 公共库能力：沙箱、能力声明、结构化诊断、manifest 与 z-script 薄适配
  - [`19-fleet-compat-matrix.md`](_doc/001_arch/19-fleet-compat-matrix.md) — 跨仓兼容性矩阵：`fleet_compat_matrix.py` 用法、当前矩阵实测与 z-boot BOM 升级联动口径
  - [`20-password-kdf.md`](_doc/001_arch/20-password-kdf.md) — 口令哈希与密钥派生：`PasswordHasher`（PBKDF2 fail-closed）与 `Hkdf`（RFC 5869），及 z-ctc/z-mist 现状核查
- [`_doc/003_script/`](_doc/003_script/) — 脚本：
  - [`deploy_maven_center.sh`](_doc/003_script/deploy_maven_center.sh) — 发布入口（`gpg-init` / `publish` / `verify` / `readme` / `help`；须在仓库根目录上下文运行，凭据取 `.env`）
  - [`install-settings.sh`](_doc/003_script/install-settings.sh) — 把 `<server id="central">` 写进 `~/.m2/settings.xml`
  - `11.1.sh` / `11.3.sh` / `11.4.sh` / `11.7.sh` / `11.8.sh` / `12.1.sh` / `12.4.sh` / `12.7.sh` / `13.1.sh` / [`loopDir.sh`](_doc/003_script/loopDir.sh) — Shell 学习笔记示例（多命令、echo、变量、算术、退出码、if、数值比较、case、循环、递归遍历目录），**不是运维脚本**，与构建无关
- [`_doc/006_release/`](_doc/006_release/) — 发布文档：
  - [`01-release-to-maven-central.md`](_doc/006_release/01-release-to-maven-central.md) — 本仓发布到 Central 的操作手册
  - [`02-release-guide.md`](_doc/006_release/02-release-guide.md) — 通用（任何多模块 Java 仓）Central 发布指引 + AI 避坑清单

各文档详细说明见各子目录。

---

<!-- z-opc-foundation-sibling-registry:v1 -->
## 🔗 兄弟仓全景（z-opc-foundation 组织）

本仓隶属于 [z-opc-foundation](https://github.com/orgs/z-opc-foundation/repositories) 组织——一人公司基座的全部自研件（现存 93 仓，含私有仓；口径 2026-12-30 实读 lead 兄弟仓清单）。
> 产品成线后迁出本组织的仓（z-biz-erp / z-biz-rpa 迁入 [z-biz](https://github.com/orgs/z-biz) 组织）不在本清单内；已退役仓（z-agent-proxy / z-kb / z-ontology）迁至 [z-trash](https://github.com/z-trash) 组织 archived 只读。总清单权威持有处在 [z-opc-foundation-lead](https://github.com/z-opc-foundation/z-opc-foundation-lead) `008_组织规范/005_兄弟仓清单.md`。

| 仓 | 一句话说明 |
|---|---|
| [z-agent](https://github.com/z-opc-foundation/z-agent) | 云端 Agent 平台的库与 starter——ReAct/Plan 实现 + 注册中心 + REST 网关 + 只读控制面 |
| [z-agent-kernel](https://github.com/z-opc-foundation/z-agent-kernel) | Agent 框架基座——消息/工具/记忆/provider/会话 SPI + 轻量默认实现（纯 POJO 无 Spring） |
| [z-arthas](https://github.com/z-opc-foundation/z-arthas) | 纯 z-util 生态的 Java 在线诊断工具（对标 Arthas；原名 arthas，2026-12-24 正名）——attach 运行中 JVM，watch/trace/stack/monitor/tt/jad/dump/redefine/mc/ext；1.5.0 纯反射接入 z-jvm guest VM |
| [z-asset](https://github.com/z-opc-foundation/z-asset) | 企业资产台账——实物设备全生命周期 + 域名/证书/许可到期提醒 |
| [z-beat](https://github.com/z-opc-foundation/z-beat) | 轻量服务端日志采集代理（Z-BEAT）——按 z-observer 帧协议采集上报，配 z-observer / z-olap 消费 |
| [z-biz](https://github.com/z-opc-foundation/z-biz) | 商务外壳域——客户/合同/票据/对账四聚合 |
| [z-boot](https://github.com/z-opc-foundation/z-boot) | Spring Boot Starter 聚合仓 + 版本权威（火车制）——唯一消费入口 z-boot-parent |
| [z-bot](https://github.com/z-opc-foundation/z-bot) | 本地 agent 应用——终端 CLI + HTTP/SSE web 控制台 + 多通道 gateway（飞书/钉钉/webhook） |
| [z-cache](https://github.com/z-opc-foundation/z-cache) | RESP2 协议兼容的分布式内存缓存——Java 8 + Netty，Redis 客户端零修改直连 |
| [z-camuda](https://github.com/z-opc-foundation/z-camuda) | 【已退役·归档】基于 Camunda 的工作流封装层（原 z-wf 改名，与现行 z-wf 无共同历史） |
| [z-chaos](https://github.com/z-opc-foundation/z-chaos) | 纯 z-util 生态的 Java 混沌工程/故障注入工具（对标 ChaosBlade 的 JVM 方法级注入面）——attach 运行中 JVM，不改代码不重启，对指定类/方法注入延迟/异常/返回空值/比例抽样故障，destroy/reset 秒级回滚字节码 |
| [z-cognition](https://github.com/z-opc-foundation/z-cognition) | 业务认知域/认知舱——术语/概念/证据链 + memory/kb/ontology 渐进式模块 |
| [z-community](https://github.com/z-opc-foundation/z-community) | 社区线——技术社区/学习专栏/市场资源（自 z-team-org-community 独立成仓） |
| [z-config](https://github.com/z-opc-foundation/z-config) | 分布式配置中心 + 服务注册中心（类 Nacos）——Netty 长连接推送 + React 控制台 |
| [z-coord](https://github.com/z-opc-foundation/z-coord) | 分布式协调基础层（Raft 共识 + MVCC KV + Lease + Watch + Txn + 选主/锁/服务注册 recipe）——对标 etcd/ZooKeeper 内核，z-opcs/z-rpc 已依赖 |
| [z-crm](https://github.com/z-opc-foundation/z-crm) | 客户关系管理（CRM）——客户/联系人/商机/跟进/线索/合同/回款/任务/工单 9 表 + 总览统计，一个依赖拿到全套 `/api/crm/**` 与 `/z-crm/*` 前端面 |
| [z-ctc](https://github.com/z-opc-foundation/z-ctc) | 4A 中心——认证/授权/账户/审计，多租户 JWT + SSO 跨子域 |
| [z-db](https://github.com/z-opc-foundation/z-db) | 自研 Java 17 嵌入式关系型数据库——SQL/索引/事务/WAL+快照持久化 + JDBC 驱动 |
| [z-depot](https://github.com/z-opc-foundation/z-depot) | 自研制品仓库——Maven/npm/OCI 镜像与通用制品托管，替代外部 Nexus（2026-12-30 建仓并推送骨架） |
| [z-dms](https://github.com/z-opc-foundation/z-dms) | 数据源管控底座——统一登记、统一建池、统一探活、变更统一推送 |
| [z-docdb](https://github.com/z-opc-foundation/z-docdb) | 轻量嵌入式文档数据库（JSON 文档 + 过滤器 + 更新算子 + 二级索引 + 聚合）——存储引擎复用 z-util-kv，零第三方运行时依赖 |
| [z-env](https://github.com/z-opc-foundation/z-env) | 本地中间件与基础设施环境——31 个 docker-compose 场景 + make 一键运维 |
| [z-erp](https://github.com/z-opc-foundation/z-erp) | 进销存（ERP）全栈独立仓——物料/供应商/仓库/库存/采购/销售/退货/调拨/盘点 17 表 + 总览，出入库校验库存走事务回滚（⚠ 2026-11-18 旧 z-erp 迁入 z-biz 更名 z-biz-erp；本仓为 2026-12-19 同名重建新仓，与旧仓无共同历史） |
| [z-etl](https://github.com/z-opc-foundation/z-etl) | ETL 引擎——DataX 式线性作业 + Flink 式 DAG 流管道（键控状态/水位/窗口） |
| [z-ext](https://github.com/z-opc-foundation/z-ext) | Java 扩展点框架——@ExtPoint/@ExtImpl 运行期选实现，五档侵入方式 |
| [z-fms](https://github.com/z-opc-foundation/z-fms) | 新制造财务管理系统（FMS）——总账/凭证/科目/账簿/结账/应收应付/往来/资金/费用/成本/固定资产/工资/预算/发票税务/报表/分析/驾驶舱 16 域 + z-meta 元数据仓，`/api/fms/**` 与 `/z-fms/*` |
| [z-frontend-chart](https://github.com/z-opc-foundation/z-frontend-chart) | 平台共享图表包 @yuku123/z-frontend-chart——自研零依赖 Canvas 2D 引擎（16 类图型）+ ECharts 适配层 + ChartOption 契约（2026-12-19 自 z-frontend-render 隔离；0.3.0 图型大扩展） |
| [z-frontend-common](https://github.com/z-opc-foundation/z-frontend-common) | 全仓共享前端基座——AppLayout/LoginPage 等前端规范的唯一承载 |
| [z-frontend-markdown](https://github.com/z-opc-foundation/z-frontend-markdown) | Markdown 通用共享组件包（npm）——MarkdownLiveEditor/NoteMarkdown/MermaidBlock 单一真源 |
| [z-frontend-render](https://github.com/z-opc-foundation/z-frontend-render) | 平台共享前端渲染引擎——后端 schema 是唯一事实源，报表与低代码共用 |
| [z-graph](https://github.com/z-opc-foundation/z-graph) | 独立图数据库——MVCC 版本链存储 + OpenCypher 子集 + Bolt 风格协议 + React 控制台 |
| [z-gw](https://github.com/z-opc-foundation/z-gw) | 自研高性能 API 网关——Netty 手写运行时，Route/Predicate/Filter 模型可嵌 Spring Boot |
| [z-indexer](https://github.com/z-opc-foundation/z-indexer) | 【已抛弃·不克隆】代码索引服务——仓库注册表 + 定时重建索引 + 符号/调用链查询（CEO 2026-12-16 口径已抛弃，能力归 z-cognition 承接） |
| [z-introduce](https://github.com/z-opc-foundation/z-introduce) | 组织仓库展示站——全仓实测元数据汇总成可搜索静态站点 |
| [z-jvm](https://github.com/z-opc-foundation/z-jvm) | 用 Java 写的迷你 JVM——自研类加载 + 字节码解释器 + 宿主互操作；1.1.0 带 guest 诊断桥（可被 z-arthas attach 观测与热替换） |
| [z-kv](https://github.com/z-opc-foundation/z-kv) | 自研 Java 17 嵌入式有序 KV 引擎——LSM-Tree/WAL/SSTable/Bloom 过滤/快照/写批/分级压缩，零第三方运行时依赖（2026-12-30 建仓并推送；此前本地无 .git） |
| [z-laya](https://github.com/z-opc-foundation/z-laya) | 本地决策模型服务与语料/训练管理台——Jev 兼容的结构化判定（choice/score/noul 带概率），自养语料与模型（2026-12-30 建仓并推送；此前本地无 .git） |
| [z-lc](https://github.com/z-opc-foundation/z-lc) | 低代码平台——DB 驱动通用 CRUD 引擎 + 报表/模型设计框架 |
| [z-llm-agent](https://github.com/z-opc-foundation/z-llm-agent) | CLI Agent 服务化——把本机 CLI agent（CC/Hermes/Qoder 等）暴露成 OpenAI 兼容对话 API |
| [z-llm-gateway](https://github.com/z-opc-foundation/z-llm-gateway) | LLM 网关——OpenAI/Anthropic 双协议面 + 多 vendor 凭据池、限流与 token 记账 |
| [z-llm-msghub](https://github.com/z-opc-foundation/z-llm-msghub) | msgHub 中心消息路由——WebSocket 中心枢纽 + Agent 侧客户端 SDK |
| [z-mcp](https://github.com/z-opc-foundation/z-mcp) | MCP 服务端 + 上游聚合网关——Java 8 手写协议层，Spring Boot 自动装配 |
| [z-meta](https://github.com/z-opc-foundation/z-meta) | 元数据管理平台——租户/应用/接口清单登记 + @BizModel 业务模型采集 |
| [z-mill](https://github.com/z-opc-foundation/z-mill) | 资料磨坊——全格式文档转 Markdown/JSON/纯文本/HTML（对标 MinerU） |
| [z-mist](https://github.com/z-opc-foundation/z-mist) | KMS 分布式密钥/秘密管理平台——集中加密存储 + Netty 协议 + starter 嵌入 |
| [z-mq](https://github.com/z-opc-foundation/z-mq) | 自研分布式消息队列——NameServer+Broker+Store，形状对标 RocketMQ、自有 Netty 协议 |
| [z-msg](https://github.com/z-opc-foundation/z-msg) | 多通道消息 + WebSocket 实时下发基础设施——短信/邮件/站内信/Webhook/IM 平台 |
| [z-observer](https://github.com/z-opc-foundation/z-observer) | 可观测性域——指标/日志/链路 + 告警引擎 |
| [z-olap](https://github.com/z-opc-foundation/z-olap) | 自研 Java 17 嵌入式列式分析与日志数仓——时间分区/WAL/列式压缩段 + SQL 分析查询 + 保留与压缩 |
| [z-opc](https://github.com/z-opc-foundation/z-opc) | 一人公司统一后端+统一前端——单 JVM all-in-one 承载协作/Agent/RPA/交易/资产等业务域与自研中间件 |
| [z-opc-foundation-lead](https://github.com/z-opc-foundation/z-opc-foundation-lead) | 组织治理大脑——事实表、强制规范、跨仓工具集、新机器恢复钥匙（本清单权威持有处） |
| [z-opcs](https://github.com/z-opc-foundation/z-opcs) | 任务撮合/服务市场——用户付费发布诉求，持有者接单完成，金额自动瓜分 |
| [z-ops](https://github.com/z-opc-foundation/z-ops) | 个人公司运维平台——部署单元/镜像构建/WebShell/K8s 巡检 + Ops Agent 执行器 |
| [z-oss](https://github.com/z-opc-foundation/z-oss) | 对象存储服务——自持 local 后端 + aliyun/s3 对接层，starter 注入 OssTemplate |
| [z-product](https://github.com/z-opc-foundation/z-product) | 产品设计信息汇总仓（开发域 PM 工件） |
| [z-qa](https://github.com/z-opc-foundation/z-qa) | 步骤式 API 链路测试平台——用例/计划/执行/报告/质量看板（对标 TestRail·MeterSphere） |
| [z-rpc](https://github.com/z-opc-foundation/z-rpc) | Java 8 + Netty RPC 框架——微内核 + SPI 插件化，形状参照 Dubbo/gRPC |
| [z-rtc](https://github.com/z-opc-foundation/z-rtc) | 生产级实时音视频基础层（WebRTC 信令 + SDP/ICE 协商 + SFU 房间转发 + 媒体轨道模型）——对标 LiveKit/Janus 传输面，JDK 17 + Netty，与 z-voice-demo（ASR/TTS 对话）分工不重叠 |
| [z-schedule](https://github.com/z-opc-foundation/z-schedule) | 分布式任务调度中枢（对标 XXL-Job）——选主 + 时间环排期，starter 嵌入宿主 |
| [z-script](https://github.com/z-opc-foundation/z-script) | 多 DSL 脚本平台 + Mock 平台——沙箱执行/版本灰度/可注册 MCP Tool，starter 内嵌 |
| [z-search](https://github.com/z-opc-foundation/z-search) | 自研 Java 17 全文检索与分析引擎——ES 风格 REST API + 控制台 |
| [z-security](https://github.com/z-opc-foundation/z-security) | 安全线缝合层（原名 z-biz-security，2026-12-15 正名）——场景化策略注册 + 四段流水线缝合与拦截判定 |
| [z-security-audit](https://github.com/z-opc-foundation/z-security-audit) | 审计与合规留痕（数据安全线留痕段）——事件模型 + 哈希链 + 事件出口 SPI + 留存期策略（原 z-audit，2026-12-21 核实 org 内已更名） |
| [z-security-baseline](https://github.com/z-opc-foundation/z-security-baseline) | 终端基线合规引擎（终端安全线预防面）——规则库 + 只读探针 + 判定 + 评分 + 报告 + CLI |
| [z-security-cloud](https://github.com/z-opc-foundation/z-security-cloud) | 云安全态势与权限治理工作台（安全线云原生面）——CSPM 配置检查 + CIEM 权限治理 + 暴露路径 |
| [z-security-compliance](https://github.com/z-opc-foundation/z-security-compliance) | 安全合规与治理工作台（安全线编排系统）——等保2.0/ISO27001 控制项 → 跨仓证据 → 四态评估 + 差距分析 |
| [z-security-detect](https://github.com/z-opc-foundation/z-security-detect) | 端点检测引擎（终端安全线判别面）——规则库 + 条件求值 + 窗口阈值 + 告警抑制 |
| [z-security-forensics](https://github.com/z-opc-foundation/z-security-forensics) | 终端取证引擎（终端安全线复盘面）——证据链 + 时间线 + 可核验取证包 |
| [z-security-llm](https://github.com/z-opc-foundation/z-security-llm) | LLM 应用安全守卫与评测工作台（安全线 AI 攻击面）——四点位护栏 + 工具分级策略 + 红队评测 |
| [z-security-mask](https://github.com/z-opc-foundation/z-security-mask) | 脱敏与遮蔽引擎（数据安全线脱敏段）——按敏感命中位置遮蔽，策略即数据（原 z-mask，2026-12-21 核实已更名） |
| [z-security-network](https://github.com/z-opc-foundation/z-security-network) | 网络安全策略审计台（安全线网络面）——规则表审计 + 遮蔽/冗余 + 推断暴露面 + 分段合规 |
| [z-security-redteam](https://github.com/z-opc-foundation/z-security-redteam) | 紫队与检测覆盖度工作台（安全线红队侧）——威胁画像 + 假设 + 覆盖度 + 检测工程待办 |
| [z-security-response](https://github.com/z-opc-foundation/z-security-response) | 响应处置引擎（终端安全线动手面）——剧本 + 审批闸 + 执行器 + 回滚 |
| [z-security-secret](https://github.com/z-opc-foundation/z-security-secret) | 凭据泄露检测台（安全线 secret 扫描面）——规则 + 掩码指纹 + 白名单 + 准入闸（不存原文不验活） |
| [z-security-sense](https://github.com/z-opc-foundation/z-security-sense) | 敏感识别与分类分级引擎（数据安全线底座）——规则目录 + 可插拔识别器 + 分类分级（原 z-sense，2026-12-21 核实已更名） |
| [z-security-supplychain](https://github.com/z-opc-foundation/z-security-supplychain) | 软件供应链安全与准入工作台（安全线供应链面）——SBOM + 依赖漏洞 + 许可证 + 制品验签 + 准入闸 |
| [z-security-telemetry](https://github.com/z-opc-foundation/z-security-telemetry) | 终端采集与遥测引擎（终端安全线事实来源）——事件模型 + 5 类探测器 + 编排 + 去重 + NDJSON 导出 |
| [z-security-threatintel](https://github.com/z-opc-foundation/z-security-threatintel) | 威胁情报与狩猎工作台（终端安全线情报面）——IOC 库 + 导入校验 + 指标比对 + 狩猎 |
| [z-security-threatmodel](https://github.com/z-opc-foundation/z-security-threatmodel) | 威胁建模与风险评估工作台（安全线设计期）——DFD + STRIDE + 攻击树 + DREAD + 覆盖矩阵 |
| [z-security-vuln](https://github.com/z-opc-foundation/z-security-vuln) | 脆弱性管理工作台（安全线处置闭环）——漏洞/资产目录 + 状态机 + SLA + 例外到期 + 逾期复测 |
| [z-security-watermark](https://github.com/z-opc-foundation/z-security-watermark) | 水印引擎（数据安全线水印段）——显式文字/图片隐写/盲水印，三种技术成对「打+验」（原 z-watermark，2026-12-21 核实已更名） |
| [z-skill](https://github.com/z-opc-foundation/z-skill) | Skill 平台聚合器——归一化各家 Skill 形状，再按各家 API 形状发回 |
| [z-surl](https://github.com/z-opc-foundation/z-surl) | 短网址服务——短码生成/解析/命中统计，starter 一行集成 |
| [z-task](https://github.com/z-opc-foundation/z-task) | 任务协作平台——项目空间/看板/任务卡片（看板范式，对标 Trello·Teambition） |
| [z-team](https://github.com/z-opc-foundation/z-team) | 数字员工协同域——全栈独立仓，自 z-opc 毕业 |
| [z-trade](https://github.com/z-opc-foundation/z-trade) | 交易域独立仓——自 z-opc reactor 迁出 |
| [z-training](https://github.com/z-opc-foundation/z-training) | 培训线——课程/路径/考试/素材/视频/积分（自 z-team-org-learning 独立成仓并更名 training） |
| [z-tsdb](https://github.com/z-opc-foundation/z-tsdb) | 自研 Java 17 嵌入式时序数据库——标签索引/时间分区/WAL/列式压缩段 + 降采样聚合 |
| [z-util](https://github.com/z-opc-foundation/z-util) | 底层 Java 工具库——98 个模块 POM，Java 17 口径，按需引用按需升级 **（本仓）** |
| [z-vector](https://github.com/z-opc-foundation/z-vector) | 自研 Java 向量数据库——嵌入式+可独立部署，ANN+Payload 过滤，兼容 Qdrant REST |
| [z-voice-demo](https://github.com/z-opc-foundation/z-voice-demo) | 语音链路 demo——流式识别→kernel LLM→流式 TTS→可打断 的契约验证实现 |
| [z-webide](https://github.com/z-opc-foundation/z-webide) | 企业级 WebIDE 后端——Git 仓/共享目录秒变 code-server 实例，全生命周期管理 |
| [z-wf](https://github.com/z-opc-foundation/z-wf) | 自研流程引擎——不依赖 Camunda/Flowable，定义层与运行时全自研 |