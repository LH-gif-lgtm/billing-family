# R4_F_MIGRATION_REHEARSAL_REPORT

- 环境：独立 `target/r4-staging/db`
- 来源：25/23 只读副本
- 目标：V12 staging，82 表
- 结论：**STAGING REHEARSAL PASS；生产迁移未授权**

## 1. 首跑

```text
status COMPLETED
inserted_rows 24,361
scope 23,25
MIGRATED 10,437
EXCLUDED 7
```

| 目标 | 行数 |
|---|---:|
| 商品 | 92 |
| SKU | 92 |
| 客户/供应商 | 194 |
| 仓库 | 2 |
| 单据 | 2,446 |
| 单据行 | 3,404 |
| 库存流水 | 3,404 |
| 成本分录 | 3,404 |
| 收款 | 880 |
| 付款 | 6 |
| 应收 | 1,352 |
| 应付 | 1,085 |
| 库存余额 | 74 |

## 2. 金额/数量

```text
采购行金额        629,407.70
销售行金额        963,842.90（含退货转正）
库存净额          1,741.74（23+25 合计，非合并余额）
库存数量          162.0000
收款              935,707.90
付款                2,164.50
应付余额          627,243.20（23+25 合计）
```

## 3. 零损失

```text
来源 10,444 = 迁移 10,437 + 去重 0 + 排除 7 + 未处理 0
```

7 个排除：3 张未审单 + 4 行；全部登记。

## 4. 幂等

二次运行：

```text
inserted_rows 0
SKIPPED_IDEMPOTENT 7,110
```

## 5. 备份/恢复

- 备份 SHA 与源一致。
- 恢复 SHA 与备份一致。
- 恢复后 82 表/2,446 单据/3,404 行/库存 162 一致。
- 损坏备份可被 integrity_check 检出。

## 6. 结论

```text
staging 迁移：PASS
staging 零损失：PASS（行/金额/数量）
staging 幂等：PASS
staging 备份恢复：PASS
生产迁移：NOT AUTHORIZED
```

**不得把本报告当作生产迁移授权。**
