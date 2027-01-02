# ZScript 脚本执行能力：异常处理 / 多分支 / 模块 / 预算 / 对象整形原生化

> 日期：2027-01-01。对象：`z-util-expr-zlang`（`com.zifang.util.zlang` 与 `com.zifang.util.zlang.shape`；同日原 `z-util-expr-obj` 的整形能力并入并退场）。
> 结论先行：ZLang（ZScript）收口为唯一表达式/脚本语言后，本轮补齐「脚本执行」五件套——
> **try/catch/finally + throw**、**switch/case/default**、**import 模块**、**执行预算**、
> **对象整形算子 + 聚合原生化**；词法/语法仍由 `.g4` 驱动，管线不变
> （`ZHandler` 44 常量 → `ZOpcode` 51 条指令 → `ZOptimizer` 感知异常处理器 → `ZVm` 异常表分发），
> 内置函数白名单 40 → **60**，既有 93 个 zlang 测试零改动全绿。

## 1. 特性一览

| 能力 | 语法 | 运行面 | 失败口径 |
|------|------|--------|----------|
| 异常捕获 | `try { ... } catch (e) { ... } finally { ... }`（catch/finally 可省其一，catch 变量可省） | `ZChunk.handlers` 异常表 + 栈截断 + 异常对象压栈 | `e` 为 Map：`code/message/line/function/stack/hint` |
| 抛出 | `throw expr` | `THROW` 指令：字符串→消息，Map 可带 `code/message/line` | 顶层未捕获为 `ZLangException`（默认码 `E_THROW`） |
| 异常保证 | `finally` | 正常/异常/catch 三路都执行；`return/break/continue` 退出前内联执行（可嵌套多层） | 异常路径 finally 跑完后原样重抛 |
| 多分支 | `switch expr { case v: ... default: ... }` | 逐 case 顺序比较、首个命中直接跳入（后续 case 表达式不再求值）、可 fallthrough、`break` 退出 | 无命中且无 default 直接跳过 |
| 模块 | `import name` / `import name as alias` / `import { a, b as c } from name`；`export fn` / `export NAME =` / `export { ... }` / `export ... from` / `export * [as ns] from` | 显式 export 模式只暴露显式导出，无 export 时兼容自动导出顶层绑定；重导出加载结束解析、显式优先于星号；按 VM 缓存、循环导入报错 | `E_IMPORT` / `E_SYNTAX` |
| 执行预算 | `ZLang.maxSteps(long)` / `maxDepth(int)`（默认 512）/ `timeoutMillis(long)` | 步数每指令检查、深度在闭包调用处检查、墙钟每 1024 条指令检查；每次 run/call 重置 | `E_LIMIT`（脚本 **catch 不可拦截**） |
| 对象整形原生化 | `rows.select(...)` / `shape` 同款槽位（表达式字符串或 ZScript lambda） | 13 个整形内置 + 7 个聚合内置统一委托 `ZEngine.shapeNative` → `ZShapeEngine` | 与 `shape()` 完全同语义；错误定位到脚本调用点 |

## 2. 异常处理（try / catch / finally / throw）

### 2.1 语法（`ZlangLexer.g4` / `ZlangParser.g4`）

```antlr
tryStmt    : KW_TRY block (NEWLINE | SEMICOLON)* (catchClause (NEWLINE | SEMICOLON)*)? finallyClause? ;
catchClause: KW_CATCH (NEWLINE | SEMICOLON)* (LPAREN IDENT RPAREN)? (NEWLINE | SEMICOLON)* block ;
finallyClause : KW_FINALLY block ;
throwStmt  : KW_THROW expression ;
```

新增关键字：`try` `catch` `finally` `throw`（`ZTokenType.KW_*` + `ZTokenizer.keywordOf`）。

### 2.2 编译与运行语义

- **异常表**：`ZChunk.handlers` 存 `TryHandler{start, end, target, stackDepth}`；`ZVm.execute` 在每条指令外 `try/catch RuntimeException`，
  `handleRaised` 找首个覆盖当前 PC 的处理器：截栈到 `handler.stackDepth` → 压入异常对象 Map → 跳 `target`
  （catch 入口 `DEFINE e` / 无变量时 `POP`）。
- **异常对象**：`{code, message, line, function, stack, hint}`，由 `ZLangException` 补全调用栈后构造；
  `throw` 的 Map 可自定义 `code` / `message` / `line`；`throw` 字符串得到 `E_THROW`。
- **finally 编译布局**：
  - catch + finally：`try → JUMP → catch → finally 正常段 → JUMP end → finally 异常段（DEFINE ex; finally; LOAD ex; THROW）→ end`；
    try 正常与 catch 正常汇入 finally 正常段；异常段处理器覆盖 `[tryStart, catchEnd)`，异常在 try 或 catch 抛出时先跑 finally 再重抛；
  - 仅 finally：失败路径跳独立异常段跑 finally 后重抛，正常路径跳到 finally 正常段；
  - 仅 catch：try 成功跳过 catch，失败跳 catch 入口。
- **早退与 finally**：`ZCompiler` 维护 `pendingFinals` 栈，`RETURN` / `BREAK` / `CONTINUE` 在跳转前按深度差由内向外
  内联编译待执行 finally（编译期间清空栈避免 return-in-finally 递归；break/switch 用独立 `BreakContext`，continue 只认 `LoopContext`）。
- **循环内 try 的栈基线**：`for-in` 在 VM 栈上保留迭代器；`ZCompiler.iterDepth` 记录嵌套 for-in 层数并写入
  `TryHandler.stackDepth`，异常截栈时保住外层迭代器（`try` 落在 `for` 体内循环继续正常）。
- **不可捕获码**：`E_LIMIT`（预算耗尽）与 `E_DEBUG_ABORT`（调试 hook 主动中止）在 `handleRaised` 直接放行，
  且预算检查在 `step()` 的 try/catch 之外执行，脚本 `try/catch` 拦不住。
- **优化器适配**：`ZOptimizer` 把 `handler.target` 计入 `jumpTargets` 保证可达；`splice` 替换指令段后
  对 `handler.start/end/target` 逐边界重映射（`remapBoundary`），常量折叠/跳转线程化/死代码消除不破坏异常表。

### 2.3 示例

```
fn parse(text) {
  try {
    if text == "" { throw {code: "E_EMPTY", message: "空输入"} }
    return int(text)
  } catch (e) {
    return "ERR:" + e.code
  } finally {
    log.push("parse:" + text)
  }
}
```

## 3. switch / case / default

- `switch expr { ... }`：判别值存入编译器临时变量（`__z_switch_N`，不污染用户命名空间）；
  依次生成每个 `case` 的 `LOAD temp; <case expr>; EQ; JUMP_IF_TRUE bodyStart`；
  首个命中直接跳入对应 case 体，**后续 case 表达式不会被求值**（无副作用泄漏）；默认跳转 `default` 体或 end。
- 语义与 C/JS 一致：**落空继承（fallthrough）**，需要终止时写 `break`；`default` 可位于任意位置；
  无匹配且无 default 时整段跳过。
- `switch` 体使用独立 `BreakContext`：`break` 只退出 switch 不退出外层循环；`continue` 仍寻找外层 `LoopContext`
  （在 switch 内的循环里合法）。
- 语句必须先有 `case/default` 标签，否则报 `E_SYNTAX`「switch 内语句必须位于 case/default 之后」。

## 4. import 模块

- 宿主侧注册：`ZLang.create().module("mathx", "fn add(a,b){ return a+b }\nPI = 3")`；
  脚本侧 `import mathx`、`import mathx as m` 或具名 `import { add, PI as pi } from mathx`（可多行）。
- 显式导出：`export fn name(...) {...}`、`export NAME = expr`、`export { local as out }`；模块出现任一显式
  export 时只暴露显式导出（未导出顶层绑定对导入方不可见）；无 export 语句的模块沿用自动导出全部顶层绑定兼容旧脚本。
- 重导出：`export { a, b as c } from mod`、`export * from mod`、`export * as ns from mod`；模块加载结束时解析，
  显式导出优先于星号，星号同名冲突/具名导入缺失导出/导出未定义本地绑定/重导出缺失均报 `E_IMPORT`，
  重复导出名或 `export` 出现在函数/块内报 `E_SYNTAX`，重导出环沿用 `loadingModules` 检测。
- 执行模型（`ZVm.loadModule`）：模块源码用同一编译器编译并优化，在独立 `ZScope`（父作用域为宿主 globals）执行，
  顶层绑定（函数/变量）经 `ZScope.ownSnapshot()` 导出为 Map 绑定到当前作用域别名；
  模块导出里的 `ZClosure` 可经成员调用 `m.add(1, 2)`（`CALL_MEMBER` 对 Map 成员为闭包时直调）。
- 缓存与安全：`loadedModules` 按模块名每 VM 缓存一次（重复 import 不重复执行）；
  `loadingModules` 检测循环导入报 `E_IMPORT`「循环导入模块」；未注册模块报 `E_IMPORT`「未知模块」；
  模块只见宿主 globals 与自身顶层绑定，看不到调用方的局部变量。
- 模块内写 `caps` 时在模块执行期间临时生效，结束后恢复外层能力集合；模块内 `import` 可嵌套解析（同 VM 缓存/环检测）。
- 约束：模块源由宿主预注册或经 `ZProjectLoader` 从工程目录/内存脚本树加载（脚本本身无文件系统/反射加载面），与 ZScript 安全边界一致。

## 5. 执行预算

`ZLang` 与 `ZVm` 均提供链式 API（默认 `maxSteps=0` 不限、`maxDepth=512`、`timeoutMillis=0` 不限）：

```java
Object v = ZLang.create()
    .module("m", src)
    .maxSteps(100_000)
    .maxDepth(64)
    .timeoutMillis(2_000)
    .eval(script);
```

- `steps` 每执行一条指令自增；超过 `maxSteps` 抛 `E_LIMIT`「执行步数超限」。
- 闭包调用前检查 `frames.size() >= maxDepth` 抛 `E_LIMIT`「调用深度超限」（默认 512 兜底防 Java 栈溢出）。
- 墙钟每 1024 步检查一次 `System.nanoTime() > deadlineNanos`，超时抛 `E_LIMIT`「执行超时」。
- 每次顶层 `run()` / `callClosure()`（frames 为空时）重置步数与 deadline；同一 VM 重复执行互不累计。
- `ZVm.copyDebugStateTo` 一并复制三个预算值，`ZLang.compile` 重新编译后预算保持生效。

## 6. 对象整形算子与聚合原生化

`ZBuiltins` 在保留 `shape(spec)` 的同时，新增 20 个内置函数（13 整形 + 7 聚合；`map`/`filter` 复用既有内置，`from` 为表源入口由 `query`/`tables` 覆盖），全部经 `ZEngine.shapeNative(caller, spec, input, line)`
构造 `ZShapeEngine`（注入 `ZClosure → ShapeFunction` resolver）执行，**语义只有 `ZShapeEngine` 一份**；
方法式调用（`.` 后缀）因 `CALL_MEMBER` 对 List/Map 接收者自动前插参数而自然成立（`rows.where(...).order(...).select(...)`）。

### 6.1 13 个整形内置

| 内置 | 签名 | 等价整形步骤 |
|------|------|---------------|
| `select` | `select(rows, fields?)`；fields 为列名数组或 `{输出列: 字段/表达式/lambda}`，省略则原样拷贝 | `{op:"select", fields}` |
| `where` | `where(rows, expr)`；expr 为表达式字符串或 `r -> bool` | `{op:"where", expr}` |
| `order` | `order(rows, by, ...)`；`by` 支持 `"amount desc"`、多键变参、lambda、`{expr,dir}` | `{op:"order", by}` |
| `limit` | `limit(rows, n, offset?)` | `{op:"limit", n, offset}` |
| `one` | `one(rows, index?)`；越界返回 `null` | `{op:"one", index}` |
| `group` | `group(rows, by, agg?, opts?)`；`agg` 值可表达式 `"SUM(amount)"` 或 lambda（收组内行数组）；`opts` 可带 `items/into/as`（`as` 需写 `"as": "map"`） | `{op:"group", ...}` |
| `fold` | `fold(rows, agg?, opts?)`；整表聚合成单对象 | `{op:"fold", ...}` |
| `keyBy` | `keyBy(rows, key, into?)`；key 重复报错 | `{op:"keyBy", key, into}` |
| `tree` | `tree(rows, id, parent, children?)` 或 `tree(rows, {id,parent,children})`；孤儿当根、环检测报错 | `{op:"tree", ...}` |
| `pivot` | `pivot(rows, by, on, value?, agg?)` 或 `pivot(rows, optsMap)` | `{op:"pivot", ...}` |
| `unpivot` | `unpivot(rows, cols?, keep?, as?)` 或 `unpivot(rows, optsMap)` | `{op:"unpivot", ...}` |
| `get` | `get(target, path)`；点路径 / 列表下标（`"items.1.name"`）；`.get("...")` 方法式 | `{op:"get", path}` |
| `set` | `set(target, path, valueOrLambda)`；lambda 槽走 `expr`（读持有 path 的容器），普通值走模板槽（`'${name}:${score}'` 单引号串可写多段插值）；返回新对象不改原值 | `{op:"set", path, expr/value}` |

### 6.2 7 个聚合内置（与 `Aggregates` 语义一致）

| 内置 | 行为 |
|------|------|
| `sum(rows, selector?, distinct?)` | 忽略 `null`；全整型返回整数（`ZRuntime.narrow`），含浮点返回 double；非数值报 `E_TYPE`「聚合只接受数值列」 |
| `avg(rows, selector?, distinct?)` | 忽略 `null`；空集返回 `null` |
| `count(rows, selector?, distinct?)` | 无 selector 时 `count(list)`=长度 / `count(map)`=键数；有 selector 时统计非 `null` 值；第三参 true 去重 |
| `count_distinct(rows, selector?)` | 非 `null` 值去重计数；无 selector 对 list 元素去重计数 |
| `first(rows, selector?, distinct?)` / `last(...)` | 忽略 `null` 取首/末值；空集 `null` |
| `distinct(list)` / `distinct(rows, selector)` | 保序去重；带 selector 时抽取非 `null` 字段/lambda 值后去重 |

- selector 可为字段名/点路径字符串或 `r -> ...` lambda；无 selector 时直接聚合 list 元素（`sum([1,2,3])`）。
- 去重键与 `Values.key` 一致：整值数字规范化（`1` 与 `1.0` 同键）。
- 聚合值提取统一经 `ZRuntime.adapt`，与 ZScript 值模型一致。

### 6.3 两处顺手修复

- **Map 字面量引号字符串键**：`ZHandler.MAP_ENTRY` 原先只特判裸 `IDENT` 键，`{"as": "map"}` 这类引号键
  会因无 `DqString`/`SqString` handler 报错；现在引号键（含双引号插值串）按字符串字面量产出。
  （`as` 成为关键字后，`"as"` 键请加引号。）
- **ZShapeEngine 模板多段插值**：`Templates.WHOLE` 原正则 `^\s*\$\{(.*)}\s*$` 贪婪吞并多段模板，
  导致 `${name}:${score}` 被当成单个表达式 `name}:${score`；收紧为 `^\s*\$\{([^{}]*)}\s*$`，
  单段保留原类型、多段按字符串拼接的口径恢复正确。

## 7. 诊断错误码扩展

| 错误码 | 触发 | hint |
|--------|------|------|
| `E_THROW` | 脚本 `throw` 字符串/未指定 code 的异常 | 用 try/catch 捕获，异常对象含 code/message/line/function/stack/hint |
| `E_IMPORT` | 未知模块 / 循环导入 / 模块未导出指定名称 / 重导出缺失 / `export *` 冲突 | 检查模块名、显式 export 名称与重导出链；`ZProject` 的 `dependencies()` 可回读依赖图 |
| `E_LIMIT` | maxSteps / timeoutMillis / maxDepth 超限 | 检查死循环或无限递归，或调高预算；该码不可被脚本 catch 拦截 |

`E_SYNTAX` 归类补充 `break` / `continue` / `switch ` / `try 至少` / `import ` / `export` 非顶层或重复导出名 / `throw 只能` 前缀消息。

## 8. 测试守卫

- 新增 `ZLangScriptExecTest`（25）：throw/error map/runtime 错误码/嵌套重抛/无变量 catch、finally 正常+catch 双路径、
  仅 finally 正常与异常传播、return/break/continue 触发 finally、for 循环内 try 保持迭代器、
  switch 命中/fallthrough/默认位置/无 default/字符串 case/break 不越界、模块导出与别名/宿主绑定可见/未知模块/循环导入/缓存、
  maxSteps/maxDepth/timeout 及不可捕获性、预算不影响正常脚本；
- 新增 `ZLangShapingNativeTest`（18）：13 整形算子（含方法式链、闭包槽位、map 模式、pivot/unpivot 往返、树、路径 get/set 不可变与模板）、
  7 聚合内置（EL/字段/lambda/标量列表/去重/null 忽略/非数值报错）、与 `shape`/`query` 互操作；
- 新增 `ZLangModuleSystemTest`（6）与 `ZLangEntryLoaderTest`（5）：显式导出/具名导入/重导出/星号冲突/错误归属、
  多 `main` 入口选择与入参、会话调试入口归属、简单缺省 API 与本地/内存加载器等价；
- 合计：`z-util-expr-zlang` 合并原 `z-util-expr-obj` 的 64 个整形测试后全部 321 测试全绿；
  验证命令 `mvn -o test -pl z-util-dsl/z-util-expr/z-util-expr-zlang -am`。
