# ZScript 多引擎语法特性对比与吸收建议

> 日期：2026-12-31（2027-01-01 收口：EL 与对象整形能力并入 `z-util-expr`，`z-util-expr-el` / `z-util-expr-obj` 退场；2027-01-02 退役参考宿主模块 `z-util-expr-groovy` / `z-util-expr-lua` / `z-util-expr-js`，同时原 `z-util-expr-sql` 整体并入 `z-util-expr` 并新增原生 SQL 语句语法面）。
> 对象：根级模块 `z-util-expr`（2027-01-02 从原 `z-util-dsl/z-util-expr` 聚合层提升并完整占据该坐标；含 shape / sql 子包）；原 js / groovy / lua 仅作为语法参考来源保留在本文档说明中。
> 结论先行：**吸收 8 项语法糖进 ZScript，未吸收项逐条给出原因**；zlang 的词法、语法、产码、
> 指令集、优化、执行、断点调试全部自研零依赖（`z-util-expr` 的 test 域直连 groovy/luaj 做 39 场景对拍，运行时零第三方依赖）。

## 1. 语法面盘点与参考语法来源

> 2027-01-02：原参考宿主模块 `z-util-expr-js` / `z-util-expr-groovy` / `z-util-expr-lua` 已退役删除，仅保留 `z-util-expr`（已提升为根级模块；含原 `z-util-expr-sql` 的 SQL 引擎与原生 SQL 语法）。下表的 Groovy / Lua / JS 行为保留的**参考语法来源**说明；三引擎语义对拍改由 `z-util-expr` 的 test 域直连 `groovy 3.0.19` / `luaj-jse 3.0.1` 承载（`CrossEngineParityTest`，运行时零第三方依赖）。

| 引擎 / 参考来源 | 定位 | 语法形态 | 对 zlang 的参考价值 |
|------|------|----------|---------------------|
| `z-util-expr`（在役） | 自研主力脚本语言 ZScript | 语句块 `{}`、`if/elif/else`、`while`、`for-in`、`fn`、闭包、list/map/range、字符串插值、Elvis `?:`、安全导航 `?.`、方法式内置调用、Java 互操作 | 承载者：吸收其他语言的优质糖 |
| `z-util-expr`（在役，含 `sql` 子包） | 自研主力脚本语言 ZScript + 内存 SQL（VirtualTableEngine） | 语句块、`if/elif/else`、`while`、`for-in`、`fn`、闭包、list/map/range、插值、Elvis、安全导航、方法式内置调用、原生 SQL 语句（`SELECT/INSERT/UPDATE/DELETE`）、`in` 谓词 | 承载者：吸收其他语言的优质糖；原 SQL 语句面已通过 G4 软关键字 + `sqlStmt` 规则原生融入（详见 `13-dsl-fusion.md`） |
| Groovy（原 `z-util-expr-groovy`，已退役） | Groovy 3.0.19 参考宿主（原 test 域） | 动态脚本全集：Elvis、安全导航、GString 插值、`**` 幂、`+=` 等复合赋值、`.method()` 链、Map 字面量、闭包 `->` | **主要糖来源**：Elvis/安全导航/方法式调用已吸收，另吸收 `**`/复合赋值/`->` lambda |
| Lua（原 `z-util-expr-lua`，已退役） | LuaJ 3.0.1 参考宿主（原 test 域） | `and/or` 返回操作数、`not` 关键字、`~=`、`..` 拼接、`#` 长度、表、闭包 | **关键字运算符** `and/or/not` 与「and/or 返回操作数」语义参考 |
| JS（原 `z-util-expr-js`，已退役） | 自研 JS 引擎雏形（lexer + 指令执行） | 表达式级算术/比较、指令栈 | 作为「指令枚举」先例；其指令模型较薄，不作语法来源 |

## 2. 吸收清单（本轮落地 8 项）

| # | 语法糖 | 来源 | 落地形态 | 优点 | 代价/约束 |
|---|--------|------|----------|------|-----------|
| 1 | `??` 空合并 | 通用（C#/Kotlin/JS） | `coalesce` 规则，左操作数为 null 才取右，短路 | 比 `?:`（falsy 触发）精确地区分「只有 null」 | 新 token `COALESCE`；优先级高于三目 `?:` 的首操作数边界、低于逻辑或 `||` |
| 2 | `**` 幂运算 | Groovy / Python | `power` 规则，右结合（`2**3**2`=512）；左侧一元负号优先级更低（`-2**2`=`-(2**2)`），右侧允许一元（`2 ** -1`） | 省去 `pow(a,b)` 函数调用，数学表达自然 | 新 token `POW` + 指令 `POW` |
| 3 | `+= -= *= /= %=` | Groovy / JS | `assignOp` 规则 + `ASSIGNMENT` 分支，索引/成员同样支持 | 累加/累乘写法紧凑，减少重复左值 | 仅 5 种算术复合；位运算未引入故无 `&=` 等 |
| 4 | `and / or / not` | Lua / Python | 关键字 token `KW_AND/KW_OR/KW_NOT` 与 `&&/\|\|/!` 等同 | 可读性高，跨语言习惯兼容 | 需在 lexer 关键字区声明；`and/or` 保持返回操作数语义 |
| 5 | `->` lambda | Groovy（`->` 闭包） | `x -> expr` 与 `(a,b) -> expr` 两种参数形态（`() -> expr` 零参亦支持） | 高阶函数传参一行搞定（`map(xs, x -> x*2)`） | 仅表达式体（无 block 体）；与 `fn` 声明互补 |
| 6 | `in` 成员判定 | Python / SQL | `value in container` 比较层规则，支持 list/map/string/range | 条件判断直白（`k in m`、`"a" in s`） | 与 `for x in y` 共用关键字 `KW_IN`；新增 `IN` 指令 |
| 7 | `${expr}` 插值 | JS 模板串 / Groovy GString | 与既有 `{expr}` 并存，双引号串内两种写法均可 | 熟悉度最高；与 `{expr}` 不冲突（`$` 只在紧跟 `{` 时触发） | 词法层仍整段收串，片段化在适配层（ZTokenizer） |
| 8 | `for (x in y)` 括号可选 | 通用面试题式兼容 | `forStmt` 两条分支：带/不带括号均可 | 习惯 C 系或 Python 系都对 | 括号仅语法糖，无运行时成本 |

## 3. 未吸收与理由

| 候选语法 | 来源 | 不吸收理由 |
|----------|------|-----------|
| `=>` 箭头表达式 | C# / JS | 与 `->` 语义完全重复，加一套 token 只是增大 lexer 歧义面 |
| `?.` 之外的安全索引 `?[` | Kotlin | 场景稀少（数组 null 已被 `?.`+`in` 覆盖），暂无需求 |
| 管道 `\|>` | Elixir / JS | 方法式调用（`"a,b".split(",").join("-")`）已提供等价链式表达 |
| `~=` 不等 | Lua | 已有 `!=`，不引入第二套不等号 |
| `..` 拼接字符串 | Lua | 已有 `+` 拼接（与 Groovy/JS 一致），`..` 保留给区间 `1..5` |
| `#` 长度前缀 | Lua | 已有 `len(x)` 与 `.size` 属性，`#` 易与注释冲突 |
| 三元链式 `a ?: b ?: c` | 通用 | 已通过 `?:` 右结合与 `??` 链式覆盖（`a ?? b ?? 7`） |
| 位运算 `& \| ^ << >>` | 通用 | 脚本层定位为数据/配置脚本，无位操作场景；若未来出现再按规则新增 |
| 解构赋值 `a, b = ...` | Python | 语法歧义（与序列/元组）与编译复杂度不匹配当前需求 |
| 块级 lambda `(x) -> { ... }` | Groovy | 表达式体已满足高阶函数；块体可用 `fn` 具名函数 |

## 4. 吸收后的架构（G4 → Handler 枚举 → 指令枚举 → 优化 → VM）

```
源码
  │ ZTokenizer           DynamicLexer + ZlangLexer.g4（关键字/多字符运算符/字符串整段）
  ▼
G4TreeParser + ZlangParser.g4   保留规则层级的语法树（节点类型=规则名）
  │
  ▼
ZHandler 枚举（44 个常量）        每个语法规则一个 handler：compile(ZCompiler, ASTNode) 发射 ZOpcode
  │  如 RANGE→MAKE_RANGE、COALESCE→DUP/JUMP_IF_NOT_NULL、LAMBDA→compileLambda+MAKE_CLOSURE
  ▼
ZChunk（code + constants + names）
  │
  ▼
ZOptimizer 多趟不动点            常量折叠 → 分支化简 → 跳转线程化 → 死代码消除 → 窥孔
  │  所有改写经 splice 同步重映射跳转目标（含 ITER_NEXT）
  ▼
ZVm 栈式虚拟机                     逐指令执行 ZOpcode（51 个枚举；含 ASSERT 契约/断言校验与 IMPORT_NAMED 具名导入）；帧/词法链/闭包/异常行号
  │  调试面：行断点（按行进入触发一次）、函数断点、单步回调、ZDebugFrame 快照
  ▼
执行结果
```

- 词法、语法均由 `.g4` 驱动：`ZlangLexer.g4`（23 个 `.g4` 之一）+ `ZlangParser.g4`；
  新增语法点 = **改 g4 增规则 + 加 ZHandler 常量**，VM 指令集不变时无需改 `ZVm`。
- 底层最小指令集完全枚举：`ZOpcode` 51 个，编码统一为 `(opcode, a, b, line)`；
  `a` 为常量/名字池下标或跳转目标或计数，`b` 为调用参数个数，`line` 为源码行号（调试/报错定位）。
- 码表：`ZChunk.codeTable()` 导出 `ZCodeTable`，每条指令固定 4 个 int（`opcode.code()`/`a`/`b`/`line`），
  支持 `toWordArray()/fromWords(int[])` 与 `toByteArray()/fromBytes(byte[])`（大端 4 字节/int）无损往返，
  `instructions()` 还原为 `ZInsn` 列表；`ZOpcode.code()/of(int)` 提供码表编号映射。
- 性能：`ZTokenizer` 通过 `ThreadLocal<DynamicLexer>` 每线程复用已加载 `ZlangLexer.g4` 的词法器（G4 解析与规则正则编译只做一次）；
  `DynamicLexer` 按规则声明顺序缓存规则名与 `Matcher`，每个 token 仅 `reset/region` 复用，不再重复遍历 Map 与创建 Matcher。
- 后续演进（2027-01-01 脚本执行五件套：try/catch/finally、switch、import 模块、执行预算、对象整形算子与聚合原生化（13 整形内置 + 7 聚合内置））见 `14-zlang-script-execution.md`；2027-01-02 模块系统（显式 export、具名导入、重导出）再增 `EXPORT` handler 与 `IMPORT_NAMED` 指令：`ZHandler` 39→44、`ZOpcode` 48→51、内置白名单 40→60。
- 优化可观察：`1 + 2 * 3` 被常量折叠成单条 `CONST 7`；`if false {...}` 死分支清除后结果不变。

## 5. 断点调试面（2026-12-31 新增）

| API | 说明 |
|-----|------|
| `ZLang.breakpoint(int line)` | 任意函数/主程序的源码行断点（通配） |
| `ZLang.breakpoint(String fn, int line)` | 限定函数的源码行断点 |
| `ZLang.onBreak(ZVm.DebugHook)` | 命中回调，返回 `false` 中止执行（抛 `调试器中止执行`） |
| `ZLang.onStep(ZVm.StepHook)` | 每条指令执行前单步回调 |
| `ZLang.lastBreakFrame()` | 最近一次命中时的 `ZDebugFrame`（变量/栈快照，定格在断点时刻） |
| `ZLang.clearBreakpoints()` | 清空断点 |
| `ZDebugFrame` | `line()/function()/depth()/pc()/has()/get()/variables()/stackTrace()/vm()` |
| `ZLang.session(source)` / `session()` | 创建普通执行 `ZSession`；`run()` 同步执行或 `start()` 后台执行，`lastSession()` 可取最近一次会话 |
| `ZSession` 公共信息面 | `vm()`（拿 VM 实例）、`chunk()`、`sessionId()/mode()/isDebug()`、`status()/stopReason()/result()/error()`、`startedAtMillis()/finishedAtMillis()/durationMillis()` |
| `ZSession` 日志与导出 | `logs()`/`logMessages()`/`logText()`/`log()` 捕获脚本 print（`output`）、VM trace（`trace`）、错误与宿主/调试事件（`info`/`debug`）；`export()/exportJson()` 导出会话 id/模式/耗时/步数/快照/历史/日志/结果 |
| `ZLang.debugSession(source)` / `debugSession()` | 创建交互式 `ZDebugSession`（继承 `ZSession`，后台线程执行，暂停后等待外部命令） |
| `ZDebugSession.start()/awaitPaused()/awaitTerminated()` | 启动与等待暂停/结束；`status()` 为 `NEW/RUNNING/PAUSED/FINISHED/FAILED/ABORTED` |
| `ZDebugSession.resume()/stepInto()/stepOver()/stepOut()/abort()` | 从暂停点继续、单步进入/跳过/跳出、中止执行 |
| `ZDebugSession.addBreakpoint(ZBreakpoint)` / `updateBreakpoint` / `removeBreakpoint` / `clearBreakpoints` | 注册/替换/移除断点对象；暂停期间也可动态增删改，`breakpoint(int)`/`breakpoint(fn,int)` 为便捷重载 |
| `ZBreakpoint` | 断点对象：`id`、`line`、`function`（null=任意函数）、`enabled`、`condition`（ZScript 条件表达式，当前帧变量上下文求值）、`hitCount`（0=每次；N=第 N 次条件命中停一次）、`label()`/`withXxx()`；会话支持多个断点同会话并存 |
| `ZDebugSession.breakpoints()/breakpointLabels()/breakpointById()/hits()` | 断点对象列表、标签、按 id 查询与有效命中计数 |
| `ZDebugSession.snapshot()` / `history()` | 最近一次/全部 `ZDebugSnapshot`（状态、停止原因、帧、变量、调用栈、断点、步数） |
| `ZDebugSession.export()` / `exportJson()` | 导出完整会话状态与历史轨迹（确定性 JSON，零依赖） |

断点绑定**源码行**（指令携带 `line`）：同一行只在进入该行时命中一次，循环回边/跳转落地后重新进入；
常量折叠后原行号被保留，断点仍落在对应源码行。交互式会话在测试/宿主编排侧可阻塞等待暂停后按步进命令恢复，
且会话暂停/终止快照可导出给界面、日志或外部调试器消费。

### 5.1 多脚本工程（2027-01-02 新增，像大项目一样组织脚本集合）

| API | 说明 |
|-----|------|
| `ZProject.create()` | 创建工程；`.script(path, source)` 注册脚本（默认以文件名去扩展名作为 import 模块名，重名用 `.script(path, moduleName, source)` 指定），`.entry(path)` / `.entry(path#function)` 指定入口脚本与入口函数（缺省单脚本即入口，或多脚本存在 `main.zs`/`main.zlang`） |
| `ZProjectLoader`（抽象） / `ZLocalProjectLoader` / `ZMemoryProjectLoader` | 工程加载器（类 IDEA 打开工程）：抽象基类统一 `.entry(path)` / `.entry(path#function)` / `.entry(path, function)`、`.extensions("zs", ...)`、`.recursive(boolean)`、`.includeHidden(boolean)`、`.bind(...)`/`maxSteps/maxDepth/timeoutMillis` 与重复导入名校验/入口校验/构建流程；本地文件式 `ZProjectLoader.of(dir或file)`/`local(dir)` 扫描目录树或单个脚本文件（每次 `load()` 重新读盘刷新）；内存式 `ZProjectLoader.memory()` 以 `.file(path, source)`（覆盖即更新）、`.files(map)`、`.remove(path)`、`.clear()`、`.paths()`、`.source(path)` 维护虚拟脚本树；两者均支持一键运行 `.run()`（内存式不抛受检 IOException），并提供静态 `ZProjectLoader.run(dir)` / `run(dir, entrySpec)` / `runSource(source)` |
| `ZProject.load(Path dir)` / `load(dir, entry)` | 本地加载器 `ZProjectLoader.of(dir)...load()` 的便捷入口：递归扫描 `.zs`/`.zlang`（UTF-8，相对路径作脚本路径，默认跳过隐藏路径段）；本地与内存加载器共用过滤选项与校验口径，生成等价的 `ZProject`（脚本清单/依赖/拓扑/目录树/清单一致） |
| `ZProject.tree()` / `ZProjectFolder` / `ZScriptFile` | 工程目录树视图：`name()/path()/isRoot()/folders()/scripts()/folder(path)/findScript(path)/allScripts()/scriptCount()/toMap()`；文件夹与脚本按名称排序，清单 `manifest()`/`export()` 同步包含 `tree` |
| `ZProject.compile()` | 编译全部脚本与入口：一次性校验语法、跨文件 import/重导出（未知模块/循环导入报 `E_IMPORT`，错误带脚本路径与行号）、入口函数存在性（缺失报 `E_PROJECT`）、结构错误；重复调用可重建 |
| `ZProject.scripts()/script(path)/entryPath()/entryFunction()/entrySpec()/dependencies()/imports()/executionOrder()/chunks()/chunk(path)` | 脚本清单与描述（路径/模块名/行数）、入口解析（脚本/函数）、依赖图（脚本→直接依赖脚本路径，含具名导入与重导出）、拓扑顺序、各脚本编译字节码 |
| `ZProject.run()` / `run(args...)` / `lang()` / `session()` / `debugSession()` / `lastSession()` | 同步运行入口（先跑入口脚本顶层，再以对应参数调用入口函数；未指定入口函数时传参报 `E_PROJECT`）；工程级普通/调试会话（独立 VM 与日志，入口函数同样生效），调试会话可配合 `ZBreakpoint.script(path)` 跨脚本下断点 |
| 脚本归属 | `ZChunk.sourceName` 随入口/模块/函数体 chunk 传播；`ZSessionLog.script()`、`ZDebugFrame.script()`、`ZDebugSnapshot.script()`、`ZLangException.script()`、调用栈前缀（`脚本:函数:行`）均带来源脚本；`ZBreakpoint` 支持 `script` 属性（`forScript(script, line)` / builder `.script(path)` / `withScript`） |
| `ZProject.manifest()` / `export()` / `exportJson()` | 确定性 JSON 工程清单（入口/入口函数/脚本/模块/行数/导入/依赖/指令数/拓扑顺序）与会话合并导出 |
| `ZLang.runSource(source)` | 缺省引擎直接编译并运行一段脚本（简单场景一键入口） |

### 5.2 模块系统（2027-01-02 新增，import / export）

- 导入：`import mod` / `import mod as alias`（命名空间对象）；`import { a, b as c } from mod`（具名导入，支持多行与尾逗号）。
- 导出：`export fn name(...) { ... }`、`export NAME = expr`、`export { a, b as c }`、
  `export { a, b as c } from mod`、`export * from mod`、`export * as ns from mod`。
- 口径：模块出现任一显式 `export` 语句时只暴露显式导出（未导出绑定对导入方不可见）；
  无 `export` 语句的模块沿用兼容口径自动导出全部顶层绑定。
- 重导出在模块加载结束解析：显式导出优先于 `export *`；`export *` 同名冲突、具名导入不存在的导出、
  导出未定义本地绑定、重导出缺失绑定均报 `E_IMPORT`；重复导出名、导出名重复导入绑定、`export` 非顶层报 `E_SYNTAX`；
  重导出环沿用 `loadingModules` 检测报 `E_IMPORT`。
- 工程依赖扫描覆盖 `IMPORT`、`IMPORT_NAMED` 与重导出 `fromModule`，`dependencies()`/`imports()`/`executionOrder()` 一致。

## 6. 测试守卫

- `ZLangTest`（22）＋ `CrossEngineParityTest`（39 场景 zlang/groovy/lua 三引擎对拍，zlang test 域直连 groovy/luaj）保持全绿；
- `ZLangPipelineTest`（15）：管线/枚举指令/常量折叠/优化幂等/8 项语法糖/语法错误中文消息/复用词法器重复编译；
- `ZCodeTableTest`（4）：码表整型与大端字节往返、opcode 编号、非法码表拒绝、engine manifest 管线元数据；
- `ZLangDebugTest`（9）：行断点单次命中、函数断点变量与栈、循环多次命中、通配断点、单步、
  中止执行、compile 保留断点、优化后行号绑定、lastBreakFrame/clearBreakpoints；
- `ZLangSessionTest`（4）：普通会话同步/异步执行、VM 实例同一性、print/trace/error/宿主日志捕获、
  会话导出；调试会话共享同一会话抽象与日志/vm 信息；
- `ZLangDebugSessionTest`（11）：暂停/恢复、Step Over/Into/Out、暂停期动态断点、断点对象属性
  （id/函数/启用/条件/hitCount/多断点/替换/移除）、条件与命中计数门控、旧断点导入、中止、脚本错误终态、
  非法控制调用、快照与历史 JSON 导出；
- `ZLangProjectTest`（10）：多脚本入口/传递 import/依赖图与拓扑顺序、绑定与预算、未知模块与循环导入
  校验（含脚本与行号）、结构错误 `E_PROJECT`、重名与显式模块名、单脚本/`main.zs` 默认入口、语法错误脚本归属、
  会话日志/错误/调用栈/导出脚本归属、按脚本断点与快照、目录加载（含重复导入名/空目录）；
- `ZLangProjectLoaderTest`（5）：目录树扫描与文件夹树视图（`tree()/folder()/findScript()/allScripts()`）、
  入口/绑定/预算与单文件模式、重新 `load()` 读取磁盘变更、扩展名/递归/隐藏路径选项与重复导入名守卫、
  加载工程的会话日志归属与按脚本断点；
- `ZLangMemoryProjectLoaderTest`（4）：内存式加载器构建虚拟脚本树与脚本归属日志、覆盖/移除/清空后的重载、
  扩展名/递归/隐藏路径/绑定/预算/入口与重复导入名校验、本地与内存两种加载方式的工程清单与运行结果等价；
- `ZLangModuleSystemTest`（6）：显式导出隐藏私有绑定、具名/别名/多行导入、隐式自动导出兼容、
  重导出 `export ... from`/`export *`/`export * as` 与依赖拓扑、显式优先与星号冲突、导入导出错误码与脚本归属；
- `ZLangEntryLoaderTest`（5）：`runSource`/`ZProjectLoader.run`/内存 `.run()` 简单缺省、多 `main` 入口选择、
  入口参数与编译期校验、入口函数会话/调试归属、本地与内存入口工程等价；
  zlang 模块合计 321 测试全绿；
- kernel：`G4TreeParserTest`（6）＋`DynamicLexerTest`（15，含规则/Matcher 跨输入复用）＋全量 130 个测试全绿，支撑 G4 语法树与失败行定位。
