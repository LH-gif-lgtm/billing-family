# R3_EXISTING_ETL_AUDIT

## 1. 已有导入链路

| 组件 | 输入 | 目标 | 事务/幂等 | 适用旧 Access |
|---|---|---|---|---|
| `CsvParser` | CSV（UTF-8/GBK，自动分隔符） | `TabularSource` | 只读解析 | 否 |
| `ExcelParser` | .xls/.xlsx（POI，公式只读缓存） | `TabularSource` | 只读解析 | 否 |
| `ImportService.preview` | `TabularSource` + 列映射 | `ImportPreview` | 预览不落库 | 否 |
| `ImportService.execute` | 预览 + profile | 家庭 `txn` / `import_batch` | 批次、撤销 | 否 |
| `HistoricalImportRepairService` | 旧家庭导入批次 | `txn.import_batch_id` 修复 | 确认后写 | 否 |

## 2. 结论

- 现有“导入”是**家庭账单 CSV/Excel**，不是旧商贸 Access 账套迁移。
- 现有代码不读取 `.mdb`，不识别 `p_purchase`/`s_sale`/`a_pay`/`bill_goods`。
- 现有 `ImportBatch` 只覆盖家庭 `txn`，不能作为旧商贸迁移批次账。
- 因此 R3 新增独立 `etl_r3.py`，只写隔离 staging，不接入产品默认运行路径。

## 3. R3 ETL 与产品代码的边界

```text
产品运行路径：AppServices -> Database -> V12 -> biz_*（未改）
R3 迁移路径：etl_r3.py -> target/r3-staging/staging.db（独立 V12）
审计路径：target/r3-staging/staging_audit.db（独立 sidecar）
```

- 未新增 Java Repository/Service SQL。
- 未修改 `AppServices`、`Database`、`Migrator`。
- 未把 staging 路径加入产品配置。
- 未新增 V13 迁移记录表；迁移台账在独立 sidecar，避免改正式 Schema。

## 4. 缺口

| 缺口 | 影响 | 状态 |
|---|---|---|
| 无正式 Java ETL 模块 | 当前 ETL 是 Python 参考实现，不是产品内功能 | OPEN |
| 无迁移台账表（V12 内） | 依赖 sidecar；生产化需设计 V13 或独立审计库 | DESIGN_REQUIRED |
| 无附件存储方案 | 只登记，不复制 | BLOCKED |
| 无旧操作员身份映射 | 使用系统迁移账号 | PARTIAL |
| 无生产回滚编排 | 仅设计+staging 演练 | NOT_VERIFIED |

**结论：现有 ETL 审计为 PARTIAL；R3 的 staging ETL 是新增隔离工具，不是生产迁移授权。**
