# 19 · 跨仓兼容性矩阵（fleet_compat_matrix.py）

## 目的

建立消费方依赖可见性与契约测试矩阵的入口：持续统计组织内各兄弟仓对 z-util 构件的
版本引用与版本管理钉，发现相对当前 z-util 版本的漂移，并与 `z-boot` BOM 升级联动。

## 用法

```bash
python3 _doc/003_script/fleet_compat_matrix.py             # markdown 报告
python3 _doc/003_script/fleet_compat_matrix.py --json      # JSON 报告
python3 _doc/003_script/fleet_compat_matrix.py --check     # 存在漂移退出 1
python3 _doc/003_script/fleet_compat_matrix.py --root <org根>  # 指定组织根（自测）
python3 _doc/003_script/test_fleet_compat_matrix.py        # 脚本自测（11 项断言）
```

实现要点：
- 仓根按 `.git` 向上定位（不按固定层数上溯）；默认组织根为仓根父目录。
- 扫描各仓所有 `pom.xml`（跳过 `target`/`node_modules`/`.git` 等），合并仓内 `<properties>`
  后迭代解析 `${...}`（含 `${revision}`、`${z-util.version}`、`${project.version}`）。
- 识别两类信息：`z-util*` 构件依赖版本（含 `dependencyManagement`）与
  `z-util.version` 版本管理属性钉。
- 漂移判定：解析后的具体版本与当前 z-util 仓版本（根 pom `revision`/`version`）不一致；
  `inherited`/未解析占位符不计入漂移但如实列出。

## 当前矩阵实测（2026-01-01）

扫描 86 个兄弟仓，其中 71 个引用 z-util（数据来自 `--json` 实跑，随后续升级会变化）：

- 当前 z-util 版本：`1.2.23`
- 引用最多的构件：`z-util-core` 182 个 POM、`z-util-bc` 11 个、`z-util-cron` 5 个、
  `z-util-aop` 4 个、`z-util-cli` 4 个；`z-script` 7 个 POM 已钉 `1.2.23`（无漂移）。
- 45 个仓存在版本漂移；21 处版本钉落后：`z-boot-parent` 为 `1.2.16`，
  其余分布在 `1.2.13` ~ `1.2.22`（含 z-mist `1.2.6` 类历史存量）。
- 典型差异：`z-ctc` 为 `1.2.19`，`z-mist` 为 `1.2.6`，`z-boot` 混有 `1.2.14`/`1.2.16`。

## 与 z-boot BOM 升级联动口径

1. z-util 发版后先跑 `--json` 留档基线，再按仓分批抬版本；`z-boot-parent` 的
   `<z-util.version>` 是车队级总闸，抬它前先用 `--check` 列出受影响消费仓。
2. `z-boot` 适配层（`z-boot-web-starter` 的 `contract/*`）需在 BOM 升级后跑契约测试
   （`ContractAdapterTest`）与消费方冒烟，确认 `TraceIdFilter`、异常映射、
   `Result`/`ResultCode` 行为在升级后不回归。
3. `--check` 用于 CI/发版门禁时只对**目标升级批次**启用；历史存量仓按清单逐步收敛，
   不把存量漂移混入本次门禁失败。
4. 本矩阵是「静态依赖盘点」；行为兼容由各仓契约/冒烟测试保障（如 z-util 的
   `CrossLanguageGoldenTest`、`SchemaCompatibilityTest`、`ZLangPublicApiTest` 与
   z-boot `ContractAdapterTest` 共同构成最小契约测试矩阵）。
