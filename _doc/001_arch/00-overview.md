# 项目总览

> 本章节的事实以 2026-12-30 的仓内实测为准（口径与 README「基本信息」「技术栈」表一致，
> 定量主张由 `z-util-core` 的 `ReadmeClaimsTest` 守卫）。

## 1. 项目简介

z-util 是 z-opc-foundation 的**基础库** —— 面向日常 Java 开发的多模块工具库集。它解决的问题是
「同一件小事在全站被写 N 遍」：组织内其余仓（z-boot starter 家族、z-opc、z-ctc、z-mq、z-gw…）
要用的字符串/集合/IO/加密/JWT、JSON 与多格式解析、表达式与对象整形 DSL、数据源与动态查询、
缓存、IoC/AOP/代理、二进制序列化、监控、Office 文档、图像、消息通道、数学与 ML，全部收在这里。

**技术栈：** Java 17（根 POM `compile.version=17`，`maven-compiler-plugin` 钉
`source/target=${compile.version}`）+ Maven 多模块 + JUnit Jupiter 5.11.4（vintage 引擎已退场，
测试台只剩 junit-jupiter）+ 自研 `z-util-dsl-kernel` 的 `.g4` 动态词法（`src/main` 下 **23** 个 `.g4`）。
HTTP 客户端是 JDK 17 `java.net.http.HttpClient`（OkHttp 已于 2026-12-30 全线退场），server 是
JDK `com.sun.net.httpserver`；JSON 主线是自研 `z-util-parser-json`（全仓零 Jackson）。

**坐标与版本：** `io.github.yuku123:z-util:${revision}`（`packaging=pom`），根 POM
`<properties><revision>1.2.23</revision>`。**本仓无 parent** —— 2026-10-03 起根 POM 不写
`<parent>`、也不 import 外部 BOM，第三方版本全部由本仓根 POM 的 `<properties>` +
`<dependencyManagement>`（118 条）自供，发布出去的根 pom 在 repo1 可被独立解析。
根 DM 覆盖 **92** 条自家构件（82 个 jar + 10 个聚合 pom；`z-util-serialize-it` /
`z-util-coder-it` 为纯测试载体不发布、不进 DM，其余已发布 jar 均在其中）。

**盘面实测：** 仓内共 **95** 个 `pom.xml`（根 1 + 模块 94），其中 **84** 个 `packaging=jar`、
**10** 个 `packaging=pom`（纯聚合件）；根 POM 的 `<modules>` 有 **32** 个条目。
Java 源共 **2,584** 个（`src/main/java` 下 1,674、`src/test/java` 下 910）。

## 2. 模块架构

```
z-util/
├── pom.xml                       # 聚合根：无 parent，revision=1.2.23，<modules> 34 条
├── z-util-core/                  # 基础件：集合/字符串/IO/并发/加密/JWT/限流/熔断/Guava 风格 lang 工具
├── z-util-media/                 # 图像/Captcha/GIF/二维码
├── z-util-dsl/                   # 语言处理家族（pom 聚合：kernel + expr）
│   ├── z-util-dsl-kernel/        # 自研词法/语法/AST + 运行时动态加载 .g4
│   └── z-util-expr/              # 表达式家族（pom 聚合，2 引擎；js/groovy/lua 参考宿主已退役）
│       ├── z-util-expr-zlang/    #   自研语言 ZScript（表达式/脚本/对象整形统一；test 域直连 groovy/luaj 对拍）
│       └── z-util-expr-sql/      #   内存 SQL：把行数据当表查（join / group by / 聚合）
├── z-util-parser/                # 格式解析家族（根级 pom 聚合，8 格式，词法层统一 G4 动态词法）
│   ├── z-util-parser-json/       #   JSONParser + JsonObject/JsonArray + 序列化注解
│   ├── z-util-parser-xml/        #   XDocument / XElement / XPath / 注解绑定
│   ├── z-util-parser-yaml/       #   YamlG4Parser + SnakeYamlBackend 门面
│   ├── z-util-parser-csv/        #   CsvReader / CsvWriter / 编码探测
│   ├── z-util-parser-toml/       #   TomlParser / TomlG4Parser
│   ├── z-util-parser-ini/        #   IniParser / IniG4Parser
│   ├── z-util-parser-properties/
│   └── z-util-parser-proto/      #   ProtoParser / ProtoG4Parser
├── z-util-flow/                  # 内存工作流工具包（DAG + BPMN 解析 + 状态机/token runtime）
├── z-util-visualization/         # Swing 图表与算法可视化
├── z-util-db/                  # 数据源注册 + 动态查询 + 内存 SQL + ORM + 读写分离/分片/分布式事务 + 自研 ZPoolDataSource
├── z-util-http/                  # HTTP 聚合壳 + 四个子件（根 <modules> 直接列出四子件）
│   ├── z-util-http-common/       #   公共注解 + 请求/响应对象定义（零内部依赖）
│   ├── z-util-http-core/         #   JDK HttpClient 执行器 / curl 解析 / SSE
│   ├── z-util-http-proxy/        #   注解式声明 + JDK 动态代理
│   └── z-util-http-server/       #   JDK com.sun.net.httpserver 简易服务
├── z-util-math/                  # 数学与表格数据能力（com.zifang.util.math.* 按能力分包）
├── z-util-ml/                    # 机器学习（教学/练手性质）
├── z-util-monitor/               # JVM / 线程池 / OS / 网络监控 + 时序采样 + 指标导出
├── z-util-msg/                   # 消息通道家族（pom 聚合：core/mail/webhook/sms）
├── z-util-devops/                # DevOps 三件（pom 聚合：git / docker / nexus）
├── z-util-distribute/            # 分布式 ID：Snowflake / Segment / NanoId / UUID v7
├── z-util-text/                  # 分词 / BM25 / token 估算 / 哈希向量 / Markdown 切块
├── z-util-kv/                    # 嵌入式有序 KV（LSM-Tree：WAL/MemTable/SSTable/压缩/快照）
├── z-util-pattern/               # GoF + 行为模式 + 校验原语（pom 聚合，17 个子件）
│   └── … chain/command/composite/event/factory/memento/pool/register/spi/state/stream/
│         strategy/template/validation/visitor/builder/cache
├── z-util-ch/                    # 中文工具：中文判断/身份证/金额/星期
├── z-util-strategy/              # 决策引擎（纯工具包）：决策包 / 灰度 / 试运行 / 对照组 / 可解释 trace
├── z-util-sensitive/             # 敏感识别引擎：敏感词 DFA + PII 校验位 + 脱敏
├── z-util-cli/                   # 命令行解析（Default + OptionGroup + HelpFormatter）
├── z-util-bc/                    # 字节码 + 源码工具集（自研 class 模型 / 编织 / 内存编译）
├── z-util-serialize/             # 跨语言 schema-first 编解码（pom 聚合，5 个子件）
├── z-util-coder/               # 编译期代码生成引擎（pom 聚合，7 个子件）
├── z-util-doc/                   # 纯文件解析家族（pom 聚合，14 个子件，零 Apache 依赖）
├── z-util-all/                   # umbrella pom：只含 <dependencyManagement>，不产 jar
├── z-util-ioc/                   # 轻量 IoC 容器（JSR-330）+ AOP 集成
├── z-util-aop/                   # @Advise / @Intercept + ProxyFactory
└── _doc/                         # 文档，见文末「文档目录」
```

> 子模块明细与「关键入口类」清单以 README「模块清单」表为准（那里逐条对齐根 POM `<modules>`，
> 并由 `ReadmeClaimsTest` 校验点名类的真实存在）。

## 3. 核心功能

### 3.1 基础件 `z-util-core`

集合 / 字符串 / IO / 并发 / 加密 / JWT / 限流 / 熔断 / 调度 / 反射 / 序列化工具集，另含对标 Guava 的
原生 `lang` 工具（`Preconditions` / `Strings` / `Joiner` / `Splitter` / `CaseFormat` / `Multiset` /
`Multimap` / `BiMap` / `Table` …）。关键入口：`jwt.Jwt`、`encrypt.AesUtil`、`ratelimit.TokenBucketRateLimiter`、
`resilience.CircuitBreaker`、`lang.concurrency.NameThreadFactory`；
cron 解析与下次触发同在 core 的 `time.cron` 包：`CronExpression`（`parsePosix` 5 段 / `parseQuartz` 6-7 段 / `parseSpring` 6 段、`matches`、`nextFireAfter`，日/周同时受限取或）、`Dialect`、`Field`（2027-01-02 自独立模块 `z-util-cron` 并入）。

### 3.2 语言处理家族 `z-util-dsl`（kernel / expr）与格式解析家族 `z-util-parser`

- **kernel**：自研词法 / 语法 / AST，运行时可动态加载 `.g4` 语法文件（`DynamicLexer` / `G4TreeParser`）；
- **expr**：2 个在役子件各自独立、**彼此不共用 SPI**：`zlang`（自研 ZScript，主力，词法 `ZlangLexer.g4` + 语法
  `ZlangParser.g4` 均 G4 驱动，`ZHandler` 枚举逐语法点产 `ZOpcode` 指令，`ZOptimizer` 多趟优化，`ZChunk.codeTable()`/`ZCodeTable` 导出码表，`ZVm` 栈式执行含行断点/单步调试；
  AI-friendly：`require`/`ensure` 契约、`check` 断言、`caps` 能力声明、`intent` 意图、结构化诊断 `toDiagnostic()`、`ZLang.manifest()` 机器可读清单，见 `12-zlang-ai-friendly.md`；
  表达式模式 `ZEvaluator` / `ZExpression`、对象整形 `ZShapeEngine` / `ShapeFunction` / `GroupAgg` / `TableSource` 与 `query(sql, tables?)` / `shape(spec, input?, tables?)` 同在一门语言内，见 `13-dsl-fusion.md`）、
  `VirtualTableEngine`（内存 SQL）；
  原参考宿主模块 `z-util-expr-groovy` / `z-util-expr-lua` / `z-util-expr-js` 已退役删除；`z-util-expr-zlang` 的 test 域直连 `groovy` / `luaj` 做 39 场景三引擎对拍（运行时零第三方依赖）。
- **parser（根级聚合件 `z-util-parser`）**：8 种格式各一个解析器（JSON / XML / YAML / CSV / TOML / INI / properties / proto），
  词法层统一走 G4 动态词法（`DynamicLexer` + `.g4`）。

### 3.3 数据与存储 `z-util-db` / `z-util-pattern-cache` / `z-util-bc` / `z-util-kv` / `z-util-serialize`

- `z-util-db`：`context.DataSourceRegistry`（默认数据源为自研 `ZPoolDataSource`）、`dialect.Dialects`、
  `query.Query` / `Criteria` / `QueryCompiler`、`memory.InMemoryTables`、`repository.CrudRepository`、
  读写分离 / 分库分表 / 分布式事务 / 自研注释 ORM（`@Select`/`@Insert` 等，MyBatis 注解已退场）。
- `z-util-pattern-cache`：进程内缓存（TTL + LRU / W-TinyLFU + builder），无 Redis / 远端后端。
- `z-util-bc`：自研字节码模型 + 编织 + 内存编译 + 源码面（org.ow2.asm 已于 2026-12-28 退场）。
- `z-util-kv`：嵌入式 LSM-Tree KV（WAL / MemTable / SSTable / Bloom / 分级压缩 / 快照）。
- `z-util-serialize`：Z-Serialize 线格式，线格式规范见 `_doc/001_arch/06-wire-format.md`。

### 3.4 决策与风控 `z-util-strategy` / `z-util-sensitive`

- `z-util-strategy`：`DecisionEngine`（双槽原子切换）、`DecisionPackage`、`TrafficPolicy`、`ControlPolicy`
  等；设计见 `_doc/001_arch/04-strategy-engine.md`。2027-01-02 退役无外部消费的 `z-util-strategy-center` /
  `z-util-strategy-admin`，决策引擎保持纯工具包定位（安全线等消费方直接引 `z-util-strategy`）。
- `z-util-sensitive`：`SensitiveDetector` / `DfaMatcher` / `WordDictionary` + PII 规则；见
  `_doc/001_arch/03-sensitive-detect-engine.md`。

### 3.5 其它单件模块

| 模块 | 一句话 |
|---|---|
| `z-util-flow` | 内存工作流：`bpmn.BpmnXmlParser` / `engine.runtime.WorkflowRuntimeEngine` / `FileWorkflowPersistencePlugin` |
| `z-util-media` | 图像处理、验证码、GIF、二维码（encoder + decoder） |
| `z-util-math` | 数学与表格数据能力（`array` / `linalg` / `fft` / `random` / `dataframe` / `series` / `matrix` / `io` / `complex` / `fraction` / `primes` / `special` / `distribution` / `analysis` / `stats` / `optim` / `ode` / `filter` 等能力分包） |
| `z-util-ml` | 教学性质的 ML（`nn.Sequential` / `tree.DecisionTree` / `clustering.KMeans` / `reinforcement.QLearning` 等） |
| `z-util-monitor` | `JvmMonitor` / `OsMonitor` / `NetMonitor` / `MetricsRegistry` + `HtmlExporter` / `JsonExporter` + 告警 |
| `z-util-text` | `MixedTokenizer` / `Bm25Index` / `TokenEstimator` / `HashingEmbedding` / `MarkdownChunker` |
| `z-util-kv` | `KvStore` / `WriteBatch` / `Snapshot` / `Options`（WAL + SSTable + 压缩） |
| `z-util-msg` | 统一消息通道（`msg-core` + mail / webhook / sms 子件）；`Msg` / `MsgRegistry` / `WebhookChannel` 家族 |
| `z-util-ioc` | `Injector` / `Module` / `Scopes` / `ClassPathApplicationContext` / `AopProxyPostProcessor` |
| `z-util-aop` | `@Advise` / `@Intercept` / `ProxyFactory` |
| `z-util-distribute` | `SnowflakeIdWorker` / `SegmentIdGenerator` / `NanoId` / `UuidV7` |
| `z-util-cli` | `CLI` / `CommandLine` / `DefaultParser` / `OptionGroup` / `HelpFormatter` |
| `z-util-ch` | `ChineseTextUtil` / `IdcardUtil` / `MoneyUtil` / `NumberChineseUtil` / `WeekUtil` |
| `z-util-visualization` | Swing 图表与算法可视化（`chart.*` / `swing.AlgoVisualizer`） |
| `z-util-doc` | 纯 JDK 文档读写（`doc-define` 通用层 + txt/docx/pdf/xlsx/pptx/ppt/xls/ole/rtf/odf/html/epub/word 子件；xlsx/docx/pptx/pdf 均带零依赖写入器），零 POI/PDFBox |
| `z-util-coder` | 编译期代码生成：Lombok 性质特性集 + MapStruct 性质转换集（7 个子件） |
| `z-util-devops-git` | JGit / Shell 的 Git 能力 + 自研 GitHub REST 封装（JDK HttpClient，github-api 已退场） |

## 4. 对外集成 / 上下游

**本仓无对外 HTTP 边界** —— 这是库，不监听端口。`z-util-http` 的 `AllPathHttpServer`
基于 JDK `com.sun.net.httpserver.HttpServer`，**端口由调用方传入**，本仓不设默认端口。

**上游第三方依赖（根 POM `<dependencyManagement>` 116 条自供）：** `log4j 2.26.1` / `slf4j 2.0.16`
（配 `log4j-slf4j2-impl`）/ `junit 5.11.4` / `jol-core 0.17`（test）/ `org.eclipse.jgit 5.13.5` /
`mysql-connector-j 26.7.0` / `jakarta.persistence-api 3.0.0` / `jakarta.inject-api 2.0.1` /
`jakarta.annotation-api 2.1.1` / `jakarta.servlet-api 6.0.0`（provided）/ `jakarta.mail 2.0.1`；
仅 test 域：`h2 2.2.224` / `druid 1.2.28` / `HikariCP 6.3.3` / `groovy 3.0.19` / `luaj-jse 3.0.1`。
**已退场（零消费、孤儿 DM 已删）**：Jackson、OkHttp / okio、Netty、protobuf-java、ANTLR runtime、
ASM、POI / PDFBox、MyBatis、pinyin4j、github-api、kryo、JUnit4 / vintage-engine、Guava / commons-*。

**下游消费方：** 组织内各仓按需引 `io.github.yuku123:z-util-<module>`（版本走自家 BOM 或根 DM），
具体引用以各消费仓 pom 现读为准。

**发布：** Maven Central 已发布（`io.github.yuku123:z-util` 及各 `z-util-<module>`）。
发布脚本在本仓 `_doc/003_script/deploy_maven_center.sh`（子命令 `gpg-init` / `publish` / `verify`），
`install-settings.sh` 负责把 `<server id="central">` 写进 `~/.m2/settings.xml`；
操作手册见 `_doc/006_release/01-release-to-maven-central.md` 与 `02-release-guide.md`。

## 5. 技术特点

1. **无父链的独立 POM 树**：根 POM 不写 `<parent>`、不 import 外部 BOM，116 条
   `dependencyManagement` 全部自供；发布出去的根 pom 在 repo1 可被任何消费者独立解析。
   DM 集合 = 已发布集合：92 条自家构件（82 jar + 10 聚合 pom），模块 POM 内第三方字面版本 0 处。
2. **聚合件 10 个、jar 件 84 个**：`z-util-dsl` / `-expr` / `-parser` / `-pattern` / `-serialize` /
   `-coder` / `-doc` / `-msg` / `-devops` / `-all` 只做模块编排，不产 jar。
3. **自研优先的运行时栈**：HTTP 客户端（JDK HttpClient 封装）、JSON（`parser-json`）、连接池
   （`ZPoolDataSource`）、字节码（`z-util-bc`）、文档解析（`z-util-doc`）、脚本语言（ZScript）
   均自研，第三方依赖面收敛到日志 + JUnit + 少量运行时必需件。
4. **expr 7 引擎各管一种语言、互不共用 SPI**：避免「万能表达式引擎」变成大杂烩；groovy/luaj
   只留在 test 域做对拍参考。
5. **对象整形不带语法解析器**：`ZShapeEngine` 程序形状就是 JSON（保序 Map/List 树），取数链
   「库里取数 → 内存 SQL 出二维表 → ZShapeEngine 抬成渲染结构」三段可独立替换。
6. **缓存只做进程内**：`z-util-pattern-cache` 明确不引 Redis / 远端后端。

## 6. 目录结构

本仓是纯 Java 库，源码按「模块目录 = Maven 模块」组织，每个模块内是
`src/main/java/com/zifang/util/…` 的标准包树（包根逐模块实测，几处历史命名与模块名不一致，见下）：

```
z-util/
├── pom.xml
├── z-util-core/src/main/java/com/zifang/util/core/
├── z-util-dsl/
│   ├── z-util-dsl-kernel/src/main/java/com/zifang/util/dsl/          # g4/ + token/
│   └── z-util-expr/
│       ├── z-util-expr-zlang/src/main/java/com/zifang/util/zlang/    # 含 shape/ 对象整形子包
│       └── z-util-expr-sql/src/main/java/com/zifang/util/expr/sql/
├── z-util-parser/
│   ├── z-util-parser-json/src/main/java/com/zifang/util/json/         # 包名是 json 不是 parser
│   ├── z-util-parser-xml/src/main/java/com/zifang/util/xml/
│   ├── z-util-parser-yaml/src/main/java/com/zifang/util/yaml/
│   └── … csv / toml / ini / properties / proto
├── z-util-flow/src/main/java/com/zifang/util/flow/
├── z-util-http/
│   ├── z-util-http-common/src/main/java/com/zifang/util/http/{base,client}/
│   ├── z-util-http-core/src/main/java/com/zifang/util/http/{client,parser,sse}/
│   ├── z-util-http-proxy/src/main/java/com/zifang/util/http/{base,client}/
│   └── z-util-http-server/src/main/java/com/zifang/util/http/server/
├── z-util-db/src/main/java/com/zifang/util/db/                       # Java 包名为 com.zifang.util.db
├── z-util-pattern/z-util-pattern-*/src/main/java/com/zifang/util/pattern/<模式名>/
├── z-util-serialize/
│   ├── z-util-serialize-core/src/main/java/com/zifang/util/serialize/core/{compress,crypto}/
│   ├── z-util-serialize-codegen/src/main/java/com/zifang/util/serialize/codegen/
│   ├── z-util-serialize-formats/src/main/java/com/zifang/util/serialize/formats/json/
│   ├── z-util-serialize-it/src/test/java/com/zifang/util/serialize/bench/
│   └── z-util-serialize-schema/src/main/java/com/zifang/util/serialize/annotation/
├── z-util-coder/z-util-coder-*/src/main/java/…                    # annotations/core/bean/mapper/service/meta + it
├── z-util-doc/z-util-doc-*/src/main/java/…                            # define + 各格式子件
├── z-util-msg/z-util-msg-*/src/main/java/…                            # core/mail/webhook/sms
├── z-util-bc/src/main/java/com/zifang/util/bc/{bytecode,compile,weave,source}/
├── z-util-devops/
│   ├── z-util-devops-git/src/main/java/com/zifang/util/devops/git/
│   ├── z-util-devops-docker/src/main/java/com/zifang/util/devops/docker/
│   └── z-util-devops-nexus/src/main/java/com/zifang/util/devops/nexus/
├── z-util-math/src/main/java/com/zifang/util/math/{array,linalg,fft,random,dataframe,series,matrix,num,stats,io,window,transform,interpolate,discretize,str,time,generator,complex,fraction,primes,special,distribution,analysis,optim,ode,filter}/
├── z-util-media/src/main/java/com/zifang/util/media/
├── z-util-visualization/src/main/java/com/zifang/util/visualization/
├── z-util-distribute/src/main/java/com/zifang/util/distributes/sequence/
├── z-util-strategy/src/main/java/com/zifang/util/strategy/{rule,loader}/
├── z-util-sensitive/src/main/java/com/zifang/util/sensitive/pii/
├── z-util-{text,kv,ml,monitor,cli,ch,flow}/
├── z-util-{ioc,aop}/
├── z-util-all/                                                        # 总装件（只含 DM），无源码
└── _doc/
    ├── 001_arch/     # 13 篇架构文档
    ├── 003_script/   # 文档校验 / 发布 / 构建脚本
    └── 006_release/  # 2 篇发布文档
```
