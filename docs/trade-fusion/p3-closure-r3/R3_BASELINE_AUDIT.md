# R3_BASELINE_AUDIT

- 执行日期：2026-11-06
- 分支：`feature/trade-fusion`
- 实际 HEAD：`2a6853ec1b8649bcefa3dd6957782584acd43f4c`
- 上一阶段记录 HEAD：`2a6853e`，一致
- 工作树：仅 3 个既有未跟踪目录（`billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/`）和本轮新增 `docs/trade-fusion/p3-closure-r3/`
- 未执行 reset/checkout/clean；未覆盖未跟踪文件

## 工具链

```text
Java   21.0.11 LTS
Maven  3.9.9
JavaFX 21.0.12
SQLite JDBC 3.53.4.0
JUnit  5.12.2
```

## Git 基线

`git status --porcelain` 在 R3 开始时不显示已跟踪修改：

```text
?? billing-acceptance/
?? docs/merge-analysis/
?? docs/project-cleanup/
```

最近提交：

```text
2a6853e docs(r2): add P3 closure R2 historical accounting audit
a407459 docs(p3): record final P3-CLOSURE security scan
a5f8450 docs(p3): add P3-CLOSURE audit, policy and golden samples
e7cc7ce docs(p3): record post-commit P3-FINAL scan
4429285 feat(p3): add voucher lifecycle, manual vouchers and cost corrections
```

## Schema

- 任务书写的“66 表”是旧描述；**实际 V12 为 82 张表**。
- 本次用 V1–V12 迁移在隔离 SQLite 中实际建库：82 tables / 84 indexes / 8 triggers / 2 views。
- 迁移脚本 SHA-256 与 `Migrator` 固定值 12/12 一致（见 `R3_SCHEMA_AUDIT.md`）。
- 未修改 V12，未引入 V13。

## 测试基线

- 本轮 P0 前最近一次全量：1125 tests / 0 failures / 0 errors / 2 skipped。
- R2 提交前实际执行 `mvn -B clean verify`：BUILD SUCCESS，4:17。
- R3 结束前将重新执行全量回归，见 `R3_TEST_REPORT.md`。

## 已有 ETL / 导入实现

| 代码 | 实际能力 | 与旧 Access 迁移的关系 |
|---|---|---|
| `com.billing.importer.CsvParser` | 家庭账单 CSV，编码/分隔符/表头探测 | 不读取 MDB，不可用于旧账 |
| `com.billing.importer.ExcelParser` | 家庭账单 .xls/.xlsx，公式只读缓存值 | 不读取旧 Access，不可用于旧账 |
| `ImportService` / `ImportWizardDialog` | 家庭账单预览、执行、撤销 | 目标表是 `txn`，不是 `biz_*` |
| `HistoricalImportRepairService` | 修复旧家庭导入批次归属 | 与商贸旧账无关 |
| 旧系统 MDB 迁移 | **本轮前不存在** | R3 新增隔离 ETL，不改产品运行路径 |

结论：项目已有“家庭账单 Excel/CSV 导入”，但**没有**旧 Access 商贸账套的迁移引擎；R3 的 `etl_r3.py` 是首个隔离 staging 实现。

## 本轮约束

- 只写 `target/r3-staging*` 与 `docs/trade-fusion/p3-closure-r3/`
- 旧原件全部临时复制 + `Mode=Read`；副本哈希与原件一致
- 未连接真实 `%LOCALAPPDATA%\Billing`、根 `data/billing.db`、`dist`、`release-personal`
- 未 push
