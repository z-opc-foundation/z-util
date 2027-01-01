# 16 · JSON Schema 校验（parser-json 统一校验层）

## 定位

`z-util-parser-json` 新增 `com.zifang.util.json.schema` 包，提供**零第三方依赖**的
JSON Schema（draft-07 子集）结构/参数校验，用于跨仓 API 契约、配置文档与脚本入参约束。
不新建平台仓，也不替代既有 `z-util-pattern-validation`（后者是注解式 Bean 校验）。

## 公开 API

| 类型 | 说明 |
| --- | --- |
| `JsonSchema` | 不可变 schema 载体；`parse(String schemaJson)` 从 JSON 文本构造，`of(Object schema)` 接受 `Map`/`JsonObject`；`validate(Object instance)` 与 `validateJson(String instanceJson)` 执行校验 |
| `JsonSchemaValidator` | 静态入口：`validate(String schemaJson, String instanceJson)`、`validate(JsonSchema, Object)`、`validateJson(JsonSchema, String)` |
| `SchemaValidationResult` | `isValid()`、`getViolations()`、`firstMessage()`；空列表/null 视为合法 |
| `SchemaViolation` | `path`（`$` / `$.field` / `$.arr[0]`）、`keyword`、`message`，`toString()` 形如 `$ [type]: ...` |

## 支持的关键字

- `type`：字符串或字符串数组，取值 `object`/`array`/`string`/`number`/`integer`/`boolean`/`null`；
  `integer` 接受无小数部分的 `BigDecimal`/浮点（如 `2.0`）。
- `enum`、`const`：数字按数值比较（`1` 与 `1.0` 等价）。
- 字符串：`minLength`/`maxLength`（按 Unicode code point 计数）、`pattern`（Java 正则 `find` 语义）。
- 数值：`minimum`/`maximum`/`exclusiveMinimum`/`exclusiveMaximum`（`BigDecimal` 比较）。
- 对象：`required`、`properties`、`additionalProperties`（布尔或子 schema）。
- 数组：`items`（单 schema 或元组数组）、`minItems`/`maxItems`。

不支持远程 `$ref`、`format` 与组合关键字（`allOf`/`anyOf`/`oneOf`/`not`）；
`title`/`description`/`$schema` 等注解关键字被忽略。

## 失败早暴露

schema 关键字结构在 `JsonSchema.parse`/`of` 构造时即校验（`JsonSchemaValidator.validateSchema`）：
未知 `type`、非法正则、负 `minLength`/`minItems`、非数值 `minimum`、非列表 `required`、
非法 `additionalProperties`/`items` 均在构造期抛 `IllegalArgumentException`，不会拖到某个实例类型才暴露。

## 测试

```bash
JAVA_HOME=<jdk17> mvn -o -q -pl z-util-dsl/z-util-parser/z-util-parser-json test
```

`JsonSchemaValidatorTest` 覆盖合法/多违规路径、required、嵌套对象、`additionalProperties` schema、
元组 `items`、enum/nullable/const、`JsonObject` 实例、畸形 schema/实例与结果对象语义。
