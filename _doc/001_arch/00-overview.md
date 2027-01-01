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
`<dependencyManagement>`（124 条）自供，发布出去的根 pom 在 repo1 可被独立解析。
根 DM 覆盖 **100** 条自家构件（90 个 jar + 10 个聚合 pom；`z-util-serialize-it` /
`z-util-codegen-it` 为纯测试载体不发布、不进 DM，其余已发布 jar 均在其中）。

**盘面实测：** 仓内共 **103** 个 `pom.xml`（根 1 + 模块 102），其中 **92** 个 `packaging=jar`、
**10** 个 `packaging=pom`（纯聚合件）；根 POM 的 `<modules>` 有 **33** 个条目。
Java 源共 **2,509** 个（`src/main/java` 下 1,664、`src/test/java` 下 846）。

## 2. 模块架构

```
z-util/
├── pom.xml                       # 聚合根：无 parent，revision=1.2.23，<modules> 33 条
├── z-util-core/                  # 基础件：集合/字符串/IO/并发/加密/JWT/限流/熔断/Guava 风格 lang 工具
├── z-util-media/                 # 图像/Captcha/GIF/二维码
├── z-util-dsl/                   # 语言处理家族（pom 聚合）
│   ├── z-util-dsl-kernel/        # 自研词法/语法/AST + 运行时动态加载 .g4
│   ├── z-util-expr/              # 表达式家族（pom 聚合，7 引擎）
│   │   ├── z-util-expr-zlang/    #   自研语言 ZScript（主力脚本引擎）
│   │   ├── z-util-expr-el/       #   自研 EL：${a} / 算术 / 比较 / 三元
│   │   ├── z-util-expr-js/       #   自研 JS 引擎雏形（lexer + instruction）
│   │   ├── z-util-expr-groovy/   #   Groovy 参考宿主（test 域）
│   │   ├── z-util-expr-lua/      #   Lua 参考宿主（test 域）
│   │   ├── z-util-expr-sql/      #   内存 SQL：把行数据当表查（join / group by / 聚合）
│   │   └── z-util-expr-obj/      #   对象整形：二维表 → 任意高维结构（15 个算子）
│   └── z-util-parser/            # 格式解析家族（pom 聚合，8 格式，词法层统一 G4 动态词法）
│       ├── z-util-parser-json/   #   JSONParser + JsonObject/JsonArray + 序列化注解
│       ├── z-util-parser-xml/    #   XDocument / XElement / XPath / 注解绑定
│       ├── z-util-parser-yaml/   #   YamlG4Parser + SnakeYamlBackend 门面
│       ├── z-util-parser-csv/    #   CsvReader / CsvWriter / 编码探测
│       ├── z-util-parser-toml/   #   TomlParser / TomlG4Parser
│       ├── z-util-parser-ini/    #   IniParser / IniG4Parser
│       ├── z-util-parser-properties/
│       └── z-util-parser-proto/  #   ProtoParser / ProtoG4Parser
├── z-util-flow/                  # 内存工作流工具包（DAG + BPMN 解析 + 状态机/token runtime）
├── z-util-visualization/         # Swing 图表与算法可视化（包名历史拼写 visuallization）
├── z-util-jdbc/                  # 数据源注册 + 动态查询 + 内存 SQL + ORM + 读写分离/分片/分布式事务 + 自研 ZPoolDataSource
├── z-util-http/                  # HTTP 聚合壳 + 三个子件（根 <modules> 直接列出三子件）
│   ├── z-util-http-core/         #   JDK HttpClient 执行器 / curl 解析 / SSE
│   ├── z-util-http-proxy/        #   注解式声明 + JDK 动态代理
│   └── z-util-http-server/       #   JDK com.sun.net.httpserver 简易服务
├── z-util-math/                  # NumPy/Pandas 风格数据结构
├── z-util-ml/                    # 机器学习（教学/练手性质）
├── z-util-monitor/               # JVM / 线程池 / OS / 网络监控 + 时序采样 + 指标导出
├── z-util-msg/                   # 消息通道家族（pom 聚合：core/mail/webhook/sms）
├── z-util-devops/                # DevOps 三件（pom 聚合：git / docker / nexus）
├── z-util-distribute/            # 分布式 ID：Snowflake / Segment / NanoId / UUID v7
├── z-util-text/                  # 分词 / BM25 / token 估算 / 哈希向量 / Markdown 切块
├── z-util-cron/                  # cron 解析 + 下次触发（POSIX / Quartz 方言）
├── z-util-kv/                    # 嵌入式有序 KV（LSM-Tree：WAL/MemTable/SSTable/压缩/快照）
├── z-util-pattern/               # GoF + 行为模式 + 校验原语（pom 聚合，18 个子件）
│   └── … chain/command/composite/event/factory/ioc/memento/pool/register/spi/state/stream/
│         strategy/template/validation/visitor/builder/cache
├── z-util-ch/                    # 中文工具：中文判断/身份证/金额/星期
├── z-util-strategy/              # 决策引擎：决策包 / 灰度 / 试运行 / 对照组 / 可解释 trace
├── z-util-strategy-center/       # 总决策中心统筹层：多场景登记 + 判定分发 + 检索路由
├── z-util-strategy-admin/        # 总决策中心 REST 面（JDK HttpServer）+ laya 桥接
├── z-util-sensitive/             # 敏感识别引擎：敏感词 DFA + PII 校验位 + 脱敏
├── z-util-cli/                   # 命令行解析（Default + OptionGroup + HelpFormatter）
├── z-util-bc/                    # 字节码 + 源码工具集（自研 class 模型 / 编织 / 内存编译）
├── z-util-serialize/             # 跨语言 schema-first 编解码（pom 聚合，5 个子件）
├── z-util-codegen/               # 编译期代码生成引擎（pom 聚合，7 个子件）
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
`resilience.CircuitBreaker`、`lang.concurrency.NameThreadFactory`。

### 3.2 语言处理家族 `z-util-dsl`（kernel / expr / parser）

- **kernel**：自研词法 / 语法 / AST，运行时可动态加载 `.g4` 语法文件（`DynamicLexer` / `G4TreeParser`）；
- **expr**：7 个引擎各管一种语言、**彼此不共用 SPI**：`zlang`（自研 ZScript，主力，词法 `ZlangLexer.g4` + 语法
  `ZlangParser.g4` 均 G4 驱动，`ZHandler` 枚举逐语法点产 `ZOpcode` 指令，`ZOptimizer` 多趟优化，`ZVm` 栈式执行含行断点/单步调试；
  AI-friendly：`require`/`ensure` 契约、`check` 断言、`caps` 能力声明、`intent` 意图、结构化诊断 `toDiagnostic()`、`ZLang.manifest()` 机器可读清单，见 `12-zlang-ai-friendly.md`；
  三 DSL 融合：EL 表达式即 ZScript 原生表达式/`->` lambda、内置 `query(sql, tables?)` 调内存 SQL、内置 `shape(spec, input?, tables?)` 调对象整形且槽位可写 lambda，见 `13-dsl-fusion.md`）、
  `ElEvaluator`、`ExpressionEngine`（自研 JS 引擎雏形）、`VirtualTableEngine`（内存 SQL）、`ObjEngine`（对象整形，`ObjFunction` 可插拔函数槽位）；
  groovy / luaj 已降 test 域作语义参考宿主（39 场景三引擎对拍）。
- **parser**：8 种格式各一个解析器（JSON / XML / YAML / CSV / TOML / INI / properties / proto），
  词法层统一走 G4 动态词法（`DynamicLexer` + `.g4`）。

### 3.3 数据与存储 `z-util-jdbc` / `z-util-pattern-cache` / `z-util-bc` / `z-util-kv` / `z-util-serialize`

- `z-util-jdbc`：`context.DataSourceRegistry`（默认数据源为自研 `ZPoolDataSource`）、`dialect.Dialects`、
  `query.Query` / `Criteria` / `QueryCompiler`、`memory.InMemoryTables`、`respository.CrudRepository`、
  读写分离 / 分库分表 / 分布式事务 / 自研注释 ORM（`@Select`/`@Insert` 等，MyBatis 注解已退场）。
- `z-util-pattern-cache`：进程内缓存（TTL + LRU / W-TinyLFU + builder），无 Redis / 远端后端。
- `z-util-bc`：自研字节码模型 + 编织 + 内存编译 + 源码面（org.ow2.asm 已于 2026-12-28 退场）。
- `z-util-kv`：嵌入式 LSM-Tree KV（WAL / MemTable / SSTable / Bloom / 分级压缩 / 快照）。
- `z-util-serialize`：Z-Serialize 线格式，线格式规范见 `_doc/001_arch/06-wire-format.md`。

### 3.4 决策与风控 `z-util-strategy*` / `z-util-sensitive`

- `z-util-strategy`：`DecisionEngine`（双槽原子切换）、`DecisionPackage`、`TrafficPolicy`、`ControlPolicy`
  等；设计见 `_doc/001_arch/04-strategy-engine.md`。
- `z-util-strategy-center` / `-admin`：多场景决策中心 + 可执行 REST 面；见 `_doc/001_arch/05-strategy-center.md`。
- `z-util-sensitive`：`SensitiveDetector` / `DfaMatcher` / `WordDictionary` + PII 规则；见
  `_doc/001_arch/03-sensitive-detect-engine.md`。

### 3.5 其它单件模块

| 模块 | 一句话 |
|---|---|
| `z-util-flow` | 内存工作流：`bpmn.BpmnXmlParser` / `engine.runtime.WorkflowRuntimeEngine` / `FileWorkflowPersistencePlugin` |
| `z-util-media` | 图像处理、验证码、GIF、二维码（encoder + decoder） |
| `z-util-math` | NumPy/Pandas 风格结构（`Numpy` / `NdArray` / `DataFrame` / `Series` / `CSVReader`） |
| `z-util-ml` | 教学性质的 ML（`nn.Sequential` / `tree.DecisionTree` / `clustering.KMeans` / `reinforcement.QLearning` 等） |
| `z-util-monitor` | `JvmMonitor` / `OsMonitor` / `NetMonitor` / `MetricsRegistry` + `HtmlExporter` / `JsonExporter` + 告警 |
| `z-util-text` | `MixedTokenizer` / `Bm25Index` / `TokenEstimator` / `HashingEmbedding` / `MarkdownChunker` |
| `z-util-cron` | `CronExpression.parsePosix` / `parseQuartz` / `nextFireAfter` |
| `z-util-kv` | `KvStore` / `WriteBatch` / `Snapshot` / `Options`（WAL + SSTable + 压缩） |
| `z-util-msg` | 统一消息通道（`msg-core` + mail / webhook / sms 子件）；`Msg` / `MsgRegistry` / `WebhookChannel` 家族 |
| `z-util-ioc` | `Injector` / `Module` / `Scopes` / `ClassPathApplicationContext` / `AopProxyPostProcessor` |
| `z-util-aop` | `@Advise` / `@Intercept` / `ProxyFactory` |
| `z-util-distribute` | `SnowflakeIdWorker` / `SegmentIdGenerator` / `NanoId` / `UuidV7` |
| `z-util-cli` | `CLI` / `CommandLine` / `DefaultParser` / `OptionGroup` / `HelpFormatter` |
| `z-util-ch` | `ChineseTextUtil` / `IdcardUtil` / `MoneyUtil` / `NumberChineseUtil` / `WeekUtil` |
| `z-util-visualization` | Swing 图表与算法可视化（`chart.*` / `swing.AlgoVisualizer`） |
| `z-util-doc` | 纯 JDK 文档读写（`doc-define` 通用层 + txt/docx/pdf/xlsx/pptx/ppt/xls/ole/rtf/odf/html/epub/word 子件；xlsx/docx/pptx/pdf 均带零依赖写入器），零 POI/PDFBox |
| `z-util-codegen` | 编译期代码生成：Lombok 性质特性集 + MapStruct 性质转换集（7 个子件） |
| `z-util-devops-git` | JGit / Shell 的 Git 能力 + 自研 GitHub REST 封装（JDK HttpClient，github-api 已退场） |

## 4. 对外集成 / 上下游

**本仓无对外 HTTP 边界** —— 这是库，不监听端口。`z-util-http` 的 `AllPathHttpServer` /
`z-util-strategy-admin` 的 `DecisionCenterHttpServer` 都基于 JDK `com.sun.net.httpserver.HttpServer`，
**端口由调用方传入**，本仓不设默认端口。

**上游第三方依赖（根 POM `<dependencyManagement>` 124 条自供）：** `log4j 2.26.1` / `slf4j 2.0.16`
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

1. **无父链的独立 POM 树**：根 POM 不写 `<parent>`、不 import 外部 BOM，124 条
   `dependencyManagement` 全部自供；发布出去的根 pom 在 repo1 可被任何消费者独立解析。
   DM 集合 = 已发布集合：100 条自家构件（90 jar + 10 聚合 pom），模块 POM 内第三方字面版本 0 处。
2. **聚合件 10 个、jar 件 92 个**：`z-util-dsl` / `-expr` / `-parser` / `-pattern` / `-serialize` /
   `-codegen` / `-doc` / `-msg` / `-devops` / `-all` 只做模块编排，不产 jar。
3. **自研优先的运行时栈**：HTTP 客户端（JDK HttpClient 封装）、JSON（`parser-json`）、连接池
   （`ZPoolDataSource`）、字节码（`z-util-bc`）、文档解析（`z-util-doc`）、脚本语言（ZScript）
   均自研，第三方依赖面收敛到日志 + JUnit + 少量运行时必需件。
4. **expr 7 引擎各管一种语言、互不共用 SPI**：避免「万能表达式引擎」变成大杂烩；groovy/luaj
   只留在 test 域做对拍参考。
5. **OBJ 不带语法解析器**：程序形状就是 JSON（保序 Map/List 树），取数链
   「库里取数 → 内存 SQL 出二维表 → OBJ 抬成渲染结构」三段可独立替换。
6. **缓存只做进程内**：`z-util-pattern-cache` 明确不引 Redis / 远端后端。
7. **决策中心零 Web 栈**：`z-util-strategy-admin` 用 JDK HttpServer，不引 Spring 家族。

## 6. 目录结构

本仓是纯 Java 库，源码按「模块目录 = Maven 模块」组织，每个模块内是
`src/main/java/com/zifang/util/…` 的标准包树（包根逐模块实测，几处历史命名与模块名不一致，见下）：

```
z-util/
├── pom.xml
├── z-util-core/src/main/java/com/zifang/util/core/
├── z-util-dsl/
│   ├── z-util-dsl-kernel/src/main/java/com/zifang/util/dsl/          # g4/ + token/
│   ├── z-util-expr/
│   │   ├── z-util-expr-zlang/src/main/java/com/zifang/util/zlang/
│   │   ├── z-util-expr-el/src/main/java/com/zifang/util/expr/el/
│   │   ├── z-util-expr-groovy/src/main/java/com/zifang/util/expr/groovy/
│   │   ├── z-util-expr-lua/src/main/java/com/zifang/util/expr/lua/
│   │   ├── z-util-expr-obj/src/main/java/com/zifang/util/expr/obj/
│   │   ├── z-util-expr-sql/src/main/java/com/zifang/util/expr/sql/
│   │   └── z-util-expr-js/src/main/java/com/zifang/util/expression/   # 包名是 expression 不是 expr
│   └── z-util-parser/
│       ├── z-util-parser-json/src/main/java/com/zifang/util/json/     # 包名是 json 不是 parser
│       ├── z-util-parser-xml/src/main/java/com/zifang/util/xml/
│       ├── z-util-parser-yaml/src/main/java/com/zifang/util/yaml/
│       └── … csv / toml / ini / properties / proto
├── z-util-flow/src/main/java/com/zifang/util/flow/
├── z-util-http/
│   ├── z-util-http-core/src/main/java/com/zifang/util/http/{base,client,parser,sse}/
│   ├── z-util-http-proxy/src/main/java/com/zifang/util/http/client/
│   └── z-util-http-server/src/main/java/com/zifang/util/http/server/
├── z-util-jdbc/src/main/java/com/zifang/util/db/                       # 包名是 db 不是 jdbc
├── z-util-pattern/z-util-pattern-*/src/main/java/com/zifang/util/core/pattern/<模式名>/
├── z-util-serialize/
│   ├── z-util-serialize-core/src/main/java/com/zifang/util/serialize/core/{compress,crypto}/
│   ├── z-util-serialize-codegen/src/main/java/com/zifang/util/serialize/codegen/
│   ├── z-util-serialize-formats/src/main/java/com/zifang/util/serialize/formats/json/
│   ├── z-util-serialize-it/src/test/java/com/zifang/util/serialize/bench/
│   └── z-util-serialize-schema/src/main/java/com/zifang/util/serialize/annotation/
├── z-util-codegen/z-util-codegen-*/src/main/java/…                    # annotations/core/bean/mapper/service/meta + it
├── z-util-doc/z-util-doc-*/src/main/java/…                            # define + 各格式子件
├── z-util-msg/z-util-msg-*/src/main/java/…                            # core/mail/webhook/sms
├── z-util-bc/src/main/java/com/zifang/util/bc/{bytecode,compile,weave,source}/
├── z-util-devops/
│   ├── z-util-devops-git/src/main/java/com/zifang/util/devops/git/
│   ├── z-util-devops-docker/src/main/java/com/zifang/util/devops/docker/
│   └── z-util-devops-nexus/src/main/java/com/zifang/util/devops/nexus/
├── z-util-math/src/main/java/com/zifang/util/numpy/                   # 包名是 numpy
├── z-util-media/src/main/java/com/zifang/util/media/
├── z-util-visualization/src/main/java/com/zifang/util/visuallization/ # 历史拼写：visuallization
├── z-util-distribute/src/main/java/com/zifang/util/distributes/sequence/
├── z-util-strategy/src/main/java/com/zifang/util/strategy/{rule,loader}/
├── z-util-sensitive/src/main/java/com/zifang/util/sensitive/pii/
├── z-util-{text,cron,kv,ml,monitor,strategy-center,strategy-admin,cli,ch,flow}/
├── z-util-{ioc,aop}/
├── z-util-all/                                                        # 总装件（只含 DM），无源码
└── _doc/
    ├── 001_arch/     # 13 篇架构文档
    ├── 003_script/   # 文档校验 / 发布 / 构建脚本
    └── 006_release/  # 2 篇发布文档
```
