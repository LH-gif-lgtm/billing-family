# R5_MIGRATION_REHEARSAL_REPORT

- 环境：`target/r5-rehearsal/staging/db`
- 来源：23/25 只读副本
- 结论：**staging 彩排 PASS；生产同构/授权 BLOCKED**

## 1. 结果

```text
batch R3-20261107-162535
status COMPLETED
inserted_rows 24,361
MIGRATED 10,437
EXCLUDED 7
```

| 目标 | 行数 |
|---|---:|
| 商品 | 92 |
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

## 2. 幂等/回滚

```text
二次运行：0 新增 / 7,110 跳过
failure-at 100：0 业务行
真实 kill：0 业务行 / integrity ok / 重跑 24,361
```

## 3. 备份/恢复

```text
SHA 57e16aba90e90294c71109327c05906cefec85a158323e87f8bcd766d80c5e2b
2,446 单据 / 3,404 行 / 880 收款 / 3,404 库存 / 74 余额
```

## 4. 七条排除

- 3 张未审单 + 4 条明细
- 只读 JSONL 保全，SHA `b851c15f...`
- 不影响业务

## 5. 限制

- 未用 Windows 安装程序/不同 SID；
- ETL 为 Python；
- 生产备份/恢复未演练；
- 会计/税务未确认。

## 6. 结论

```text
STAGING_READY：YES
REHEARSAL_VERIFIED：PARTIAL（staging 技术彩排；生产同构/Windows 未验证）
MIGRATION_READY：NO
PRODUCTION_BLOCKED：YES
```
