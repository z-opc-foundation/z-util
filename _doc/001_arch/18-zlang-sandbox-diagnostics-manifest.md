# 18 · ZLang 公共库能力（沙箱 / 能力声明 / 诊断 / Manifest）

## 目标

把原先散落在 `z-script` 的 ZLang 沙箱、能力声明、诊断与 manifest 上收为
`z-util-expr-zlang` 公共库能力；`z-script` 只保留薄适配层（异常类型映射 + Groovy 专用策略），
不在 z-util 重新造脚本平台。

## 公共库 API（`com.zifang.util.zlang`）

| 类型 | 职责 |
| --- | --- |
| `ZLangSandbox` | 统一入口：`eval(source, params)` 表达式模式（默认 `hostAccess=false`，禁止类型引用/构造器/宿主反射，仅保留只读数据访问与常用集合/字符串方法）；`eval(..., timeoutMs)` 墙钟超时；`runScript(source, params)` / `runScript(..., timeoutMs)` 脚本模式（VM 执行预算 `timeoutMillis`）；`ZLangSandbox(boolean hostAccess)` 可显式放宽 |
| `ZLangSecurityException` | 沙箱/能力拦截统一异常，`code()` 默认 `E_SANDBOX` |
| `ZLangTimeoutException` | 超时/中断统一异常 |
| `ZLangManifest` | `of(sourceCode)` 调 `ZLang.compile(sourceCode).manifest()`；`engine()` 输出 engine 级清单（language=zlang、engine=z-util-expr-zlang、manifestVersion=1、modes=[expression,script]、pipeline=[g4-lexer,g4-parser,ZHandler,ZOpcode,ZOptimizer,ZVm]、handlers=ZHandler 常量数、opcodes=ZOpcode 常量数、capabilities=ZCapabilities.KNOWN、sandbox 策略、diagnosticCodes）；`engineJson()` 输出 JSON |
| `ZLangDiagnostics` | `of(Throwable)` 结构化诊断 Map：`ZLangException` 走 `toDiagnostic()`（severity=error），`ZLangSecurityException` 归 `E_SANDBOX` 并附 caps 提示，`ZLangTimeoutException` 归 `E_TIMEOUT`，其他归 `E_RUNTIME` |

失败翻译规则（`ZLangSandbox.translate`）：沿 cause 链检查所有 `ZLangException`；
`E_LIMIT` 且消息含“超时” → `ZLangTimeoutException`；`E_CAP` 或沙箱拒绝消息
（`ZLang sandbox` / `not allowed` / `Host bean` / `未定义函数` / `语法错误` / 未知能力 / 能力未声明）
→ `ZLangSecurityException`；其余保留 `ZLangException`。

## z-script 消费方式

- `z-script/z-script-engine/.../sandbox/ZLangSandbox`：保留类名与 `eval(String, Map)` 签名，
  内部委托 `com.zifang.util.zlang.ZLangSandbox`，仅把公共异常映射为
  `ScriptSecurityException` / `ScriptTimeoutException`。
- `ScriptEngine.manifestOfZlang(sourceCode)`：直接委托 `ZLangManifest.of`。
- README 能力表与 ZLANG 章节已同步说明薄适配层定位。

## 能力声明（既有）

`caps [io, clock, host]` 未声明即受限（`E_CAP` / `E_CAPS`），未声明任何 caps 视为不受限；
`require`/`ensure`/`check` 对应 `E_CONTRACT`/`E_ASSERT`；运行时执行预算对应 `E_LIMIT`（脚本不可捕获）。
详见 [`12-zlang-ai-friendly.md`](12-zlang-ai-friendly.md) 与
[`14-zlang-script-execution.md`](14-zlang-script-execution.md)。

## 测试

```bash
JAVA_HOME=<jdk17> mvn -o -q -pl z-util-dsl/z-util-expr/z-util-expr-zlang test -Dtest=ZLangPublicApiTest
```

覆盖表达式沙箱数据访问与 `getClass().forName`/宿主对象反射拦截、脚本 modes caps 拦截、
`while true` 超时 `ZLangTimeoutException`、`ZLangManifest.of/engine/engineJson` 与语法错误诊断分类。
