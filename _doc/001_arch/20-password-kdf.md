# 20 · 口令哈希与密钥派生原语（encrypt 包）

## 现状核查结论

- `z-ctc` 的 `UserServiceImpl` / `AcAuthServiceImpl` / `AcAccountServiceImpl` 直接使用
  Spring Security `BCrypt` 做登录口令哈希，存量密码库不强行迁移。
- `z-mist-common` 的 `MistCrypto` 内联 `PBKDF2WithHmacSHA256`（120000 次）派生 AES-GCM
  主密钥，属于秘密存储边界，由 `z-mist` 负责存储与轮换。
- `z-util-core` 此前无通用口令/KDF 原语。本轮只补通用原语，**不接管**秘密存储/轮换（仍归 z-mist），
  也不把 z-ctc 的密码哈希逻辑下沉到 core。

## 新增 API（`com.zifang.util.core.encrypt`）

### `PasswordHasher`

| 项 | 说明 |
| --- | --- |
| 编码 | `alg$iterations$saltBase64$hashBase64`（自描述，便于轮换参数） |
| 算法 | `pbkdf2_sha256`（默认）/ `pbkdf2_sha512` |
| 默认迭代 | 210000（`MIN_ITERATIONS=1000`，`MAX_ITERATIONS=10000000`） |
| 盐/输出 | 随机盐 16 字节，派生 256 bit |
| `hash(char[])` | 默认 210000 次、SHA256、随机盐 |
| `hash(char[], int iterations)` / `hash(char[], int, String algorithm)` | 显式参数 |
| `verify(char[] raw, String encoded)` | 常量时间比较（`MessageDigest.isEqual`）；格式非法、未知算法、弱参数（迭代越界/盐或哈希为空）一律 fail-closed 返回 `false` |
| `needsRehash(String encoded)` | 参数弱于当前默认值时返回 `true`（用于登录成功后渐进升级） |
| `deriveKey(char[] raw, byte[] salt, int iterations, int keyBits, String algorithm)` | 通用 PBKDF2 派生；校验 salt 非空、keyBits 为正且 `%8==0`；`PBEKeySpec` 用完清口令 |

### `Hkdf`（RFC 5869，HMAC-SHA256）

- `extract(byte[] salt, byte[] ikm)`：null/空 salt 归一为 32 字节零盐，输出 32 字节 PRK。
- `expand(byte[] prk, byte[] info, int length)`：校验 PRK >= 32 字节、输出长度 `[1, 255*32]`。
- `deriveKey(byte[] ikm, byte[] salt, byte[] info, int length)`：extract + expand 一步完成。

## 测试

```bash
JAVA_HOME=<jdk17> mvn -o -q -pl z-util-core test -Dtest=PasswordHasherTest
```

`PasswordHasherTest` 覆盖编码格式、验证明文/错误密码、随机盐差异、SHA512、畸形编码 fail-closed、
`needsRehash` 默认参数、弱参数异常与 `deriveKey` 确定性 + RFC 5869 Test Case 1 向量。
