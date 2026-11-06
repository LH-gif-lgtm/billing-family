# R4_FINAL_ACCEPTANCE_REPORT

- 起始 HEAD：`ccf8d845a5b08f77308dc514156cb544c1d8f98d`
- 分支：`feature/trade-fusion-r4-readiness`
- R4 本地提交：见最终回复（未 push）
- Schema：V12，82 表，未改
- 最终结论：**STAGING_READY / PRODUCTION_BLOCKED**

## 1. 实际完成

| 工作包 | 结果 |
|---|---|
| P0 基线 | PASS；295 资产、1125 测试、V12 校验 |
| R4-A 账套身份 | **UNKNOWN/CONFLICT**；286 条匹配记录 |
| R4-B 付款调查 | 25 为 0；23 为 6 笔/2,164.50；104 笔 FC 非付款；D+G |
| R4-C AR/AP | 25 AR 27,685.00；25 AP 330,478.70；23 AR 净额 0；23 AP 296,764.50；FIFO 重建 |
| R4-D 附件 | 48 个登记；0 个业务附件；复制/SHA/损坏/回滚 PASS |
| R4-E 政策 | 0 个 CONFIRMED；制度/税率/核定 BLOCKED |
| R4-F 迁移彩排 | staging PASS；生产 NOT_VERIFIED |
| 不变量 | 14/14 PASS |
| 全量测试 | 1125/0/0/2 |
| 安全扫描 | 0 findings（非绝对保证） |

## 2. 23/25 最终判断

```text
关系：UNKNOWN/CONFLICT
```

- 88 个 23 客户/供应商编码在 25 中都存在；
- 只有 13 个同名同角色；
- 75 个不同；商品仅 9/48 同名；
- 例：23 `00061=红湾（供应商）`，25 `00061=飞子同学（客户）`。

**不能合并，不能按编码承接期初。**

## 3. 付款最终判断

```text
25：a_pay 0；10 个备份均 0；o_sysLog 无付款动作；104 笔 FC 是费用
23：a_pay 6 / 2,164.50；有采购单号
分类：D+G；25 可恢复 0；23 可恢复 6
```

25 的 330,478.70 是“采购减已记录付款”，不是已证明期末应付。

## 4. 应收应付最终对账

| 项目 | 25 | 23 |
|---|---:|---:|
| 销售发票 | 707 | 654 |
| 销售金额 | 498,177.50 | 465,215.40 |
| 收款 | 470,492.50 | 465,215.40 |
| AR 未收 | **27,685.00** | **225.00** |
| AR 多收 | 0.00 | 225.00 |
| AR 净额 | 27,685.00 | 0.00 |
| 采购发票 | 541 | 544 |
| 采购金额 | 330,478.70 | 298,929.00 |
| 付款 | 0.00 | 2,164.50 |
| AP 未付 | **330,478.70** | **296,764.50** |

- 23 的 225/225 说明旧系统按客户结算，不是逐票核销。
- 25 无付款，AP 不能称已证明。

## 5. 附件

```text
48 个文件：34 xls 导入模板/示例 + 14 apt 报表版式
业务凭证附件：0
单据关联：0
B_goods_picture=0；CRM_ClientFiles=0
```

复制/SHA/重复/损坏/回滚机制 PASS，但“附件迁移完成”为 **BLOCKED**。

## 6. 会计/税务

```text
CONFIRMED 政策：0
建账框架：VERIFIED
个体工商户会计制度全文：PARTIAL
小企业会计准则适用：NOT CONFIRMED
2026-2027 增值税：VERIFIED
2025 历史税务：BLOCKED
个税核定：BLOCKED
正式科目/报表：BLOCKED
```

## 7. 迁移/恢复

```text
source 10,444 = migrated 10,437 + excluded 7 + unprocessed 0
target 24,361
二次运行 0 新增 / 7,110 跳过
failure-at 100 -> 0 业务行
备份/恢复 SHA 一致；82 表/2,446 单据/3,404 行/162 库存一致
损坏备份检出；只读写入拒绝
```

## 8. 分级

```text
STAGING_READY：YES
MIGRATION_READY：NO
PRODUCTION_BLOCKED：YES
PRODUCTION_READY：NO
```

## 9. 十四项验收

| # | 项目 | 结论 |
|---|---|---|
| 1 | 工程基线 | PASS |
| 2 | 受保护资产 | PASS（295/295） |
| 3 | 历史账套关系 | BLOCKED/UNKNOWN |
| 4 | 付款缺失 | BLOCKED（25） |
| 5 | 应收应付 | PARTIAL（FIFO 重建） |
| 6 | 核销关系 | PARTIAL（无原始分配） |
| 7 | 附件 | 48/48 登记；0 业务附件 |
| 8 | 会计政策 | BLOCKED |
| 9 | 税务规则 | PARTIAL/BLOCKED |
| 10 | 数据库不变量 | PASS（14/14） |
| 11 | ETL | PASS（staging） |
| 12 | 备份恢复 | PASS（staging）/NOT_VERIFIED（生产） |
| 13 | 故障注入 | 13 PASS / 1 PARTIAL / 1 NOT_VERIFIED |
| 14 | 生产授权 | NO |

## 10. 结论

```text
R4 完成了可自主执行的取证、匹配、分配、附件、政策与 staging 彩排；
但 23/25 身份、25 付款、附件、正式政策、生产恢复仍未闭合。
不得进入生产迁移；不得宣称 MIGRATION_READY。
```

下一步见 `R4_NEXT_PHASE_RECOMMENDATION.md` 与 `R4_USER_CONFIRMATION_REQUIRED.md`。
