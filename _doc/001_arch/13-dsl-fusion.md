# 三 DSL 融合：表达式 / SQL / 对象整形统一进 ZScript

> 日期：2026-12-31（2027-01-01 收口：EL 与对象整形能力并入 `z-util-expr-zlang`，`z-util-expr-el` / `z-util-expr-obj` 退场）。
> 对象：`z-util-expr-zlang`（`com.zifang.util.zlang` 与 `com.zifang.util.zlang.shape`）+ `z-util-expr-sql`。
> 结论先行：表达式、SQL、对象整形都是「处理对象的 DSL」，不再各写一套表达式与管线，而是**融合成同一门语言**——
> 表达式即 ZScript 原生表达式与 `->` lambda；SQL 变为 ZScript 内置 `query(...)`；
> 对象整形变为 ZScript 内置 `shape(...)`，原先只能写表达式字符串的槽位（where/select/order/group/keyBy/tree/pivot/set/模板）
> 现在可直接放 ZScript lambda。融合后对外只剩 `ZLang` / `ZEvaluator` / `ZExpression` / `ZShapeEngine` / `VirtualTableEngine` 一套入口。

## 1. 为什么融合

融合前的取数链是「三段各说各话」：

```
DB → [SQL 引擎] 二维表 → [对象整形引擎 + ZLang 表达式] 高维对象 → 渲染层
```

- **表达式**（原 EL，现 `ZEvaluator` / `ZExpression`）：只能求值单个表达式，槽位里写 `"amount * 1.13"` 这种字符串，语法与 ZScript 高度重叠却又不同（`#name`、属性/方法链）；
- **SQL**（`VirtualTableEngine`）：内存表查询，自带一套 G4 SQL 语法，产物是 `List<Map>`；
- **对象整形**（原 OBJ，现 `ZShapeEngine`）：把二维表整形成任意结构，表达式槽位只能写表达式字符串，逻辑稍复杂就必须拆成多层模板或写回 Java。

三者本质都是「对对象/行做求值、过滤、整形」，却分别维护三套语法、三套错误语义、三套值模型。
融合后：**一门语言（ZScript）里既有表达式与闭包，又能调 SQL 查询，又能用对象整形**，
复杂逻辑写 lambda 而不是满屏表达式字符串。

## 2. 融合形态（一张表看全）

| 层 | 融合前 | 融合后 | 现行入口 |
|----|--------|--------|----------|
| 表达式 | `ElEvaluator.eval("amount * 1.13", row)`（已退场） | ZScript 原生表达式 `r.amount * 1.13`、`r -> r.amount * 1.13` 闭包 | `ZEvaluator` / `ZExpression`（`z-util-expr-zlang`） |
| SQL | `VirtualTableEngine.query(sql)` | 内置函数 `query(sql, tables?)` | `VirtualTableEngine`（`z-util-expr-sql`） |
| 整形 | `ObjEngine.shape(spec, value)`，槽位只能写表达式字符串（已退场） | 内置函数 `shape(spec, input?, tables?)`，槽位可写 ZScript lambda / map / list 字面量 | `ZShapeEngine` / `GroupAgg` / `TableSource` / `ShapeFunction`（`z-util-expr-zlang`） |

## 3. 槽位层：ShapeFunction 可插拔函数槽位

`z-util-expr-zlang` 的 `shape` 子包提供 `ShapeFunction`（`@FunctionalInterface`：`Object apply(Object input)`）与
`ShapeFunction.Resolver`（把宿主可调用值解析成 `ShapeFunction`，解析不了返回 `null`）。

`ZShapeEngine` 提供 `ZShapeEngine(TableSource source, ShapeFunction.Resolver resolver)` 重载（另有
无参、仅 `TableSource` 与带 `hostAccess` 的重载）。槽位求值统一走：

- 槽位值是 `ShapeFunction`（或 resolver 认得的可调用值）→ 按槽位语义以当前上下文调用它；
- 否则按表达式字符串路径求值（表达式模式错误直接抛出，整形错误统一包为 `ZShapeException`）。

按槽位语义传参（`ShapeFunction` 契约）：

| 槽位类别 | 代表槽位 | 传入上下文 |
|----------|----------|------------|
| 行级 | `select.fields` 的数组项/对象值、`where.expr`、`order.by` 的 `expr`/`field`/元素、`group.by`、`pivot.by`/`on`、`keyBy.key`、`tree.id`/`parent`、`set.expr` | 当前行 `Map<String,Object>` |
| 聚合级 | `group.agg` / `fold.agg` 的值、`pivot.value` | 组内行数组 `List<Map>` |
| 模板级 | `into`、`set.value`、嵌套模板字段、`${}` 插值 | 当前上下文对象（行 / 分组行） |

关键实现点：

- `Templates.eval` 在模板值本身就是函数时直接以 `context` 调它，之后才走字符串/List/Map 分支；
- `pivot.value` 是函数时由函数自行聚合（不再包一层 `SUM(...)`），缺格仍按 `COUNT` 补 `0L`、其余补 `null`；
- 分组/透视里函数型 `by` 没有列名，产出键按位置生成 `group0` / `pivot0` / `field0`（字符串槽位仍走 `Values.label`）。

## 4. ZScript 侧：`ZEngine` 桥接与内置原语

`z-util-expr-zlang` 的 `ZEngine`（`com.zifang.util.zlang`）直接使用自身的 `shape` 子包与 `z-util-expr-sql`（全为纯 JDK 内部件），
**ZScript 运行时仍零第三方依赖**。`ZBuiltins` 注册两个新内置函数：

- `query(sql)` / `query(sql, tables)`：在 `VirtualTableEngine` 上执行 SQL；`tables` 是「表名 → 行数组」的 map；
- `shape(spec)` / `shape(spec, input)` / `shape(spec, input, tables)`：用 `ZShapeEngine` 执行整形程序；
  `spec` 里的 ZScript 闭包经 `ZEngine` 包装成 `ShapeFunction` 注入 `ZShapeEngine(TableSource, Resolver)`。

要点：

- **闭包包装**：`ZClosure` → `ShapeFunction`，0 参闭包不收上下文，1 参闭包收当前行 / 组内行数组 / 模板上下文，按原 `ZCaller` 回调执行；脚本词法作用域（闭包捕获）照常可见；
- **值模型收敛**：`ZEngine.adapt` 把宿主结果递归收敛进 ZScript 值模型——`Long`/`Integer` 窄化、`BigDecimal`（`scale<=0` 转整型否则 `double`）、`Float`→`double`、`Short`/`Byte`→`int`、`Object[]`→`List`，所以 `query`/`shape` 的产物可直接参与脚本算术与比较；
- **错误口径**：`shape` 的 `ZShapeException` 包装为 `ZLangException("shape 执行失败: ...", line)`，`query` 的 `SqlException` 包装为 `ZLangException("query 执行失败: ...", line)`，行号定位到脚本调用点；`ShapeFunction` 内的脚本 lambda 抛出的 `ZLangException` 原样透传；
- **能力归属**：`query` / `shape` 与 `map`/`filter` 同为纯计算内置，`ZCapabilities.builtinCapability` 返回 `null`，不受 `caps []` 门禁拦截。
- **对象整形原生化（2027-01-01，详见 `14-zlang-script-execution.md`）**：`ZBuiltins` 新增 13 个整形内置（`select/where/order/limit/one/group/fold/keyBy/tree/pivot/unpivot/get/set`）与 7 个聚合内置（`sum/avg/count/count_distinct/first/last/distinct`），全部经 `ZEngine.shapeNative` 委托 `ZShapeEngine`（语义唯一），内置白名单 40→**60**；同时修复 `Templates.WHOLE` 贪婪正则对多段模板 `${name}:${score}` 的误判（收紧为 `^\s*\$\{([^{}]*)\}\s*$`）。

### 4.1 模板槽位与 ZScript 字符串插值

ZScript 双引号串的 `${...}` / `{...}` 是**脚本自己的插值**，会先在脚本层求值（例如 `"${amount}"` 在脚本里就是变量引用）。
要在 `shape` 的模板槽位里把 `${列名}` 原样交给 `ZShapeEngine`，**用单引号串** `'${amount}'`（单引号不插值），或直接写 lambda `r -> r.amount`。

## 5. 融合后的写法示例

```java
// 老写法：SQL 引擎 + 对象整形引擎 + 表达式字符串拼接
List<Map<String,Object>> rows = vt.query("SELECT region, city, amount FROM sales");
Object shaped = new ZShapeEngine(TableSource.of(Map.of("sales", rows))).shape(
    Map.of("op","group", "by","region", "agg", Map.of("total","SUM(amount)")));

// 融合写法：同一门 ZScript
Object out = ZLang.create().eval("""
    sales = [
      {region: "华东", city: "杭州", amount: 120, qty: 3},
      {region: "华东", city: "上海", amount: 80,  qty: 2},
      {region: "华南", city: "深圳", amount: 300, qty: 5}
    ]
    rows = query("SELECT region, SUM(amount) AS total FROM sales GROUP BY region", {sales: sales})
    shape([
      {op: "from", rows: rows},
      {op: "where", expr: r -> r.total >= 100},
      {op: "select", fields: {region: "region", total: r -> r.total * 2}},
      {op: "order", by: {expr: r -> r.total, dir: "desc"}}
    ])
    """);
```

槽位里表达式字符串与 lambda 可以混写：`{op: "select", fields: {region: "region", tax: r -> r.amount * 1.13}}`。

## 6. 编译层顺手修的一处链式后缀

`ZHandler.POSTFIX` 原先只在「裸标识符 + 单个调用后缀」时发 `CALL_NAMED`；现在首个后缀是调用就用 `CALL_NAMED`，
后续后缀（`shape(...)[0].v`、`query(...).size()` 这类内置调用后继续取下标/成员）继续正常串链。原有调用语义（变量优先、内置兜底）不变。

## 7. 测试守卫

- `z-util-expr-zlang`（`shape` 子包测试已随能力并入同模块）：`ZLangFusionTest`（14）：表达式即原生表达式、`query` 建表与聚合、`shape` 表达式字符串槽位与 lambda 槽位、闭包捕获作用域、group/fold/pivot/keyBy/tree/set/map 函数槽位、`from.table`/`from.sql` 配 `tables`、错误行号与错误码、`caps []` 放行纯计算；`ShapeFunctionTest` 覆盖行级/聚合级/模板级函数槽位与 resolver 解析宿主可调用值；
- 下游回归：`z-util-flow`（272）、`z-util-jdbc`（176）、`z-util-strategy`（137）全绿，`z-util-expr-sql` 去掉 core 依赖（TRIM 内联 JDK trim）后 358 个测试保持全绿。
