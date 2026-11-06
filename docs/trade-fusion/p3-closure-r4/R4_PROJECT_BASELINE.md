# R4_PROJECT_BASELINE

- 执行日期：2026-11-06
- 实际起始 HEAD：`ccf8d845a5b08f77308dc514156cb544c1d8f98d`
- 分支：`feature/trade-fusion-r4-readiness`（从 ccf8d84 新建）
- 工作区：仅有既有未跟踪目录 `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/`；未清理
- 未执行 reset/checkout/clean；未 push

## 工程基线

```text
Java 21.0.11
Maven 3.9.9
JavaFX 21.0.12
SQLite JDBC 3.53.4.0
JUnit 5.12.2
Schema V12：82 表 / 84 索引 / 8 触发器 / 2 视图
```

## 资产基线

- `R4_BASELINE_ASSET_HASHES.csv`：295 项
  - 6 个受保护账本/发行物
  - 31 个根日志
  - 112 个旧原件（MDB/MJP/APT/Excel/程序/媒体）
  - 146 个 R3 交付/证据文件
- 全部记录路径、大小、mtime、SHA-256、protected 标记。

## 测试基线

```text
mvn -B clean verify
BUILD SUCCESS
Tests run: 1125, Failures: 0, Errors: 0, Skipped: 2
Total time: 4:26 min
```

## 已知历史事实

| 项目 | 25 | 23 |
|---|---:|---:|
| 期间 | 2025-01-01..2026-09-30 | 2023-07-01..2024-12-31 |
| 客户 | 81 | 62 |
| 供应商 | 25 | 26 |
| 商品 | 44 | 48 |
| 应收 | 27,685.00 | 0.00 |
| 应付 | 330,478.70 | 296,764.50 |
| 资金净额 | 451,627.00 | 475,683.90 |
| 库存 | 118 / 1,182.08 | 44 / 559.66 |
| a_pay | 0 | 6 / 2,164.50 |

## 关键未决

- 23/25 主体关系：UNKNOWN/CONFLICT，不能合并。
- 25 付款：D+G，无法确认未录入/删除。
- 48 个 Excel/APT：模板/版式，不是业务凭证附件。
- 会计制度/科目/税务：无 CONFIRMED 依据。
- 生产备份/恢复：未演练。

## 结论

```text
P0 基线：PASS
Schema：V12 未改
受保护资产：PASS（295 项）
测试：PASS（1125/0/0/2）
生产迁移：NO
```
