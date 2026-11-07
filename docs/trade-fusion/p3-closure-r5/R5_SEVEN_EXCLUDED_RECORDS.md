# R5_SEVEN_EXCLUDED_RECORDS

- 来源排除：7 条
- 当前处置：**只读历史档案保全，不生效**
- 档案：`R5_EVIDENCE/R5_SEVEN_EXCLUDED_ARCHIVE.jsonl`
- 档案 SHA-256：`b851c15f0f5a89ce69318f6e3540b93434df1af5b82e00bcbe240aba75576fcc`
- 未修改 V12；未把草稿伪造成已审/已过账

## 1. 7 条构成

| 账套 | 表 | 主键 | 类型 | 原状态 | 处理 |
|---|---|---|---|---|---|
| 23 | p_purchase | 378 | 采购单头 | 未审核 | READ_ONLY_ARCHIVE |
| 23 | p_purchasepart | 378/1 | 采购明细 | 未审核 | READ_ONLY_ARCHIVE |
| 23 | s_sale | 638 | 销售单头 | 未审核 | READ_ONLY_ARCHIVE |
| 23 | s_salepart | 638/1 | 销售明细 | 未审核 | READ_ONLY_ARCHIVE |
| 23 | s_salepart | 638/2 | 销售明细 | 未审核 | READ_ONLY_ARCHIVE |
| 25 | s_sale | 267 | 销售单头 | 未审核 | READ_ONLY_ARCHIVE |
| 25 | s_salepart | 267/1 | 销售明细 | 未审核 | READ_ONLY_ARCHIVE |

## 2. 调查结论

- 3 张单据均为旧库 `billstate=0` 的未审核记录，不是已作废记录。
- 4 条明细均依赖对应单据；没有发现其他独立业务关联。
- 旧库没有“草稿审核历史”表；无法证明它们曾被审核过。
- 新系统 V12 的 `biz_document` 允许 DRAFT，但本次没有把它们导入为可生效业务，避免影响库存/应收应付/会计。
- 采用 sidecar JSONL 保存完整原始字段（含单头/明细），不进入 `biz_*`，不产生库存、资金、往来或凭证。
- 没有新增 V13；如果未来要产品化“历史草稿只读档案”，需单独设计 V13 和权限/查询界面。

## 3. 影响

```text
库存：0 影响
应收/应付：0 影响
资金：0 影响
会计凭证：0 影响
正式业务：0 影响
可追溯：完整原始行 + 来源主键
```

## 4. 验收

| 要求 | 结果 |
|---|---|
| 7 条全部可追溯 | PASS |
| 不伪造审核/过账 | PASS |
| 不影响余额 | PASS |
| 不修改 V12 | PASS |
| 可独立查询 | PASS（JSONL） |
| 产品内可查询 | NOT_IMPLEMENTED（需 V13/界面） |

## 5. 结论

```text
7 条排除记录：READ_ONLY_HISTORICAL_ARCHIVE
业务生效：NO
历史保全：PASS
产品化档案表：NOT_IMPLEMENTED
```

这不是“已迁移”，也不是“已删除”；是**不生效的只读历史保全**。
