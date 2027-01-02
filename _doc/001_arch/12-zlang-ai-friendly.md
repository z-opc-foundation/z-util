# ZScript 的 AI-friendly 特性（面向 Agent 的语言设计）

> 日期：2026-12-31。对象：`z-util-expr-zlang`（`com.zifang.util.zlang`）。
> 背景：调研「为 AI Agent 设计的编程语言」共性后，把对 Agent 友好的语法与运行面能力吸收进 ZScript，
> 并在既有 G4 → ZHandler 枚举 → ZOpcode 枚举 → ZOptimizer → ZVm 管线上落地（未改 VM 语义契约，仅增 1 条 `ASSERT` 指令）。

## 1. 调研结论：Agent 友好语言的共性

围绕「专门给 Agent 用的语言」这一方向，公开社区（如 `awesome-ai-programming-languages` 清单）把相关语言/框架归为：
Agent-First / AI-Native 通用语言、LLM Prompt 语言、Agent 编排 DSL、可验证/契约型、概率编程、可微/算力语言及实验性语言等。
综合这些项目的设计文档，**对 Agent 友好**收敛为 6 条共性（ZScript 逐条对照落地）：

| # | 共性 | 为什么对 Agent 重要 | ZScript 落地 |
|---|------|--------------------|--------------|
| 1 | 显式契约（require/ensure/check） | Agent 自己写的代码可被机器判定对错，失败信息直接给出违反的条件 | `require expr: msg` / `ensure expr: msg`（函数前后置契约，提升到入口/所有出口）；`check expr: msg` 运行期断言 |
| 2 | 显式效果 / 能力（capabilities） | 最小权限：Agent 生成的脚本不能偷偷 IO、读时钟、碰宿主对象 | `caps [io, clock, host]` 顶层声明；违者 `E_CAP`；未声明=不受限（兼容旧脚本） |
| 3 | 显式意图（intent） | 人能/Agent 能回读「这段程序想干什么」 | `intent "..."` 顶层声明，写入 `ZChunk.intent` 与 manifest |
| 4 | 结构化、机器可读的诊断 | Agent 靠错误码 + 行号 + 调用栈自动修复，不用正则抠文本 | `ZLangException.code()/function()/stack()/hint()/toDiagnostic()`；`E_CONTRACT`/`E_ASSERT`/`E_CAP`/`E_CAPS`/`E_INTENT`/`E_SYNTAX`/`E_UNDEFINED_VAR`… |
| 5 | 机器可读的程序表示 | Agent 回读函数签名/契约/规模，不必解析源码 | `ZLang.manifest()` 确定性 JSON（intent/caps/unrestricted/instructions/functions[{name,params,arity,line,requires,ensures,instructions}]） |
| 6 | 规范语法 + 确定性 | 同源必同码；优化不改语义 | 既有 G4 全管线：常量折叠/分支化简/跳转线程化/死代码消除/窥孔；契约与断言在优化后仍生效 |

## 2. 语法（G4 层新增）

`ZlangLexer.g4` 新增关键字：`check`、`require`、`ensure`、`caps`、`intent`（`ZTokenType` 对应 `KW_*`）。
`ZlangParser.g4` statement 增 5 条规则：

```antlr
checkStmt   : KW_CHECK expression (COLON expression)? ;
requireStmt : KW_REQUIRE expression (COLON expression)? ;
ensureStmt  : KW_ENSURE expression (COLON expression)? ;
capsStmt    : KW_CAPS LBRACKET (IDENT (COMMA IDENT)*)? RBRACKET ;
intentStmt  : KW_INTENT (DqString | SqString) ;
```

示例：

```
intent "校验除法商"
caps [clock]

fn divide(a, b) {
  require b != 0: "b 不能为 0"
  q = a / b
  ensure q * b <= a: "商上界"
  return q
}
```

### 2.1 契约语义（require / ensure）

- **阶段提升**：`require` 一律提升到函数入口（先于函数体首条语句求值，源码写在函数体任意位置都不影响）；
  `ensure` 提升到**所有出口**——显式 `return`（`RETURN` handler 注入）与函数末尾隐式返回出口。
- **位置约束**：只允许出现在函数体顶层；程序顶层或嵌套 `if` 块内报 `E_CONTRACT`。
- **消息**：可选；缺省用「前置条件不满足 / 后置条件不满足 / 断言失败」；可为动态插值表达式（`"bad value: {x}"`）。
- **嵌套函数独立**：内层 `fn` 由各自 `compileFunction` 收集契约，互不串扰。
- **元数据**：条件表达式渲染成源码文本（`b != 0`、`q * b <= a`）写入 `ZFunctionProto.requires/ensures`，进而进 manifest。

### 2.2 运行期断言（check）

就地求值（不提升）：条件 falsy → `E_ASSERT`；`check` 位置不受顶层/函数体限制（可在循环、分支、函数内）。

### 2.3 能力声明（caps）

- 仅程序顶层、仅一次、无重复；合法能力集合 `io` / `clock` / `host`（`ZCapabilities.KNOWN`），非法报 `E_CAPS`。
- 门禁点：
  - `io` → 内置 `print`；
  - `clock` → 内置 `now`；
  - `host` → 绑定 Java 对象的成员读取（`MEMBER_GET`/`MEMBER_GET_SAFE`，排除 Map/ZRange/ZEntry/String/List/Number/Boolean/ZClosure 等脚本自有值）与 Java 方法调用（`CALL_MEMBER` 反射分支）。
- 检查在 `CALL_NAMED`/`CALL_MEMBER` 内置分支、`CALL_MEMBER` Java 分支、`MEMBER_GET`/`MEMBER_GET_SAFE` 进行；
  `ZVm.run` 与 `ZLag.call`（`applyProgramCaps`）均生效——闭包回调、宿主经 `call()` 进脚本函数同样受限。
- **向后兼容**：未写 `caps` 的脚本 `chunk.capabilities == null`，不受限，既有脚本行为不变。

### 2.4 意图声明（intent）

仅顶层、仅一次；只接受非插值字符串字面量（插值串报 `E_INTENT`）；写入 `chunk.intent` 并出现在 manifest。

## 3. 结构化诊断

`ZLangException` 在保留「第 N 行: 消息」人类可读格式的同时，提供机器可读面：

| 成员 | 说明 |
|------|------|
| `code()` | 错误码：`E_SYNTAX` / `E_UNDEFINED_VAR` / `E_UNDEFINED_FN` / `E_ARG_COUNT` / `E_NOT_CALLABLE` / `E_INDEX` / `E_DIV_ZERO` / `E_MOD_ZERO` / `E_CONTRACT` / `E_ASSERT` / `E_CAP` / `E_CAPS` / `E_INTENT` / `E_TYPE` / `E_THROW` / `E_IMPORT` / `E_LIMIT` / `E_DEBUG_ABORT` / `E_RUNTIME` |
| `line()` | 源码行号 |
| `function()` | 抛出点所在函数名（VM 抛界 `enrich()` 补齐） |
| `stack()` | ZScript 调用栈文本（`<main>` 在前、被调帧在后，与 `ZDebugFrame` 一致） |
| `hint()` | 按错误码给出的中文修复建议 |
| `toDiagnostic()` | `LinkedHashMap`：`code/message/line/function/stack/hint` |
| `ZLangException.of(code, msg, line)` | 显式错误码构造（契约/能力等新特性用）；旧 throw 点由消息前缀 `inferCode` 自动归类 |

## 4. manifest()：机器可读程序清单

`ZLang.manifest()` 返回确定性 JSON（零第三方依赖，手写转义），未编译返回 `null`：

```json
{"language":"zscript","version":1,"intent":"整除校验","caps":["clock"],"unrestricted":false,"instructions":N,
 "functions":[{"name":"divide","params":["a","b"],"arity":2,"line":3,
               "requires":["b != 0"],"ensures":["q * b <= a"],"instructions":N}]}
```

- `caps`：未声明为 `null` 且 `unrestricted:true`。
- `functions`：递归收集常量池中的 `ZFunctionProto`（含嵌套函数/匿名函数）。
- 同一源码两次 `manifest()` 逐字节一致。

## 5. 指令集变化

`ZOpcode` 47 → **48**：新增 `ASSERT`（`a`=种类 0=check / 1=require / 2=ensure，压栈顺序 `[cond, msg]` → `[]`）。
2027-01-01 脚本执行能力落地再增 `THROW` / `IMPORT` 至 **50**，`ZHandler` 39→43；2027-01-02 模块系统再增 `IMPORT_NAMED` 至 **51**，`ZHandler` 43→44（新增 `EXPORT`）；try/catch/finally + throw、switch/case/default、import 模块、执行预算、对象整形算子与聚合原生化（13 整形内置 + 7 聚合内置）详见 `14-zlang-script-execution.md`。
`ZOptimizer` 各趟不误删 `ASSERT`（无副作用折叠规则只针对纯算术常量）。

## 6. 测试守卫

- 新增 `ZLangAiFriendlyTest`（26）：契约提升/取默认文案/动态消息/嵌套函数/非法位置、ensure 覆盖显式与隐式出口、
  check 通过/失败/循环内、caps 门禁（print/now/host 成员与调用/闭包内回调/宿主 call 入口/空 caps/校验错误）、
  intent 记录与校验、结构化诊断（toDiagnostic/常见错误码/行号）、manifest（字段/确定性/转义/嵌套函数）、
  断点与优化后契约仍生效；
- 既有 48 测试（`ZLangTest` 22 / `ZLangPipelineTest` 14 / `ZLangDebugTest` 9 / `CrossEngineParityTest` 3 类）保持全绿（合计 74）。
