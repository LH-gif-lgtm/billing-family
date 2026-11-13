# 期初建账隔离计划与校验

日期：2026-11-13  
实现：`p5-modern/billing-integration/.../finance/OpeningBalancePlan.java`  
测试：`OpeningBalancePlanTest`（7 项）

## 1. 为什么需要

在讨论取消真实 MDB 历史迁移时，发现正式代码只有：

- `TradeDocumentType.OPENING_BALANCE` 伪类型（不生成普通单据）；
- UI 状态文本 `OPENING_BALANCE_UNCONFIRMED`。

没有完整的期初库存、应收、应付、资金录入与平衡校验。取消迁移后，空白商贸
账套需要一个安全、可验证的期初建账路径；本类先提供**隔离计划与校验**，
不写数据库、不接正式 Service/Repository。

## 2. 已实现能力

输入：

- 期初日；
- 现金行：账户、金额、来源；
- 应收行：往来方、金额、开票日、到期日（可空）、来源；
- 应付行：往来方、金额、来源；
- 库存行：SKU、仓库、数量、单位成本、来源；
- 申报权益。

校验：

- 金额/数量/单位成本非负；库存数量必须大于零；
- 现金账户、应收 `party+invoiceDate`、应付 `party`、库存 `sku+warehouse`
  不允许重复；
- 期初应收开票日不得晚于期初日；
- 库存金额 = 数量 × 单位成本，`HALF_UP` 到 2 位；
- `资产 = 现金 + 应收 + 库存`；
- `负债 = 应付`；
- `计算权益 = 资产 − 负债`；
- `差额 = 计算权益 − 申报权益`；差额为 0 才 `DRAFT_VALID`，否则
  `DRAFT_UNBALANCED`（不抛异常，便于修正）。

输出：

- `Plan`：各合计、资产/负债/计算权益/申报权益/差额、平衡状态、说明；
- `renderPreview`：草稿预览，明确“不写数据库”。

## 3. 实测

```text
mvn -o -B -f p5-modern/pom.xml -pl billing-integration -am test \
  -Dtest=ApprovedFinancePolicyTest,OpeningBalancePlanTest \
  -Dsurefire.failIfNoSpecifiedTests=false
Tests run: 32, Failures: 0, Errors: 0, Skipped: 0
```

其中 `OpeningBalancePlanTest` 7 项：

- 平衡计划：现金 1000 + 应收 500 + 库存 200 = 资产 1700；应付 300；
  权益 1400 → `DRAFT_VALID`；
- 同一供应商多张应付（100+200）允许，不误判重复；
- 申报权益少 100 → `DRAFT_UNBALANCED`，差额 100；
- 重复现金/库存/应付键拒绝；
- 负金额、零库存数量、开票日晚于期初日拒绝；
- 库存金额 3×12.345 = 37.04（HALF_UP）；
- 预览显示合计、状态与库存行，不写数据库。

## 4. 尚未实现（不得宣称已支持）

- 受权写入库存、往来、总账与现金账户的正式入口；
- 期初计划审批、审计留痕、反向冲销/重开；
- 期初库存与现有成本池/层的衔接（FIFO/MOVING_AVERAGE）；
- 期初 AR/AP 与账龄、核销、信用台账的衔接；
- 空白商贸账套的完整 GUI E2E 与真实会计验证。

这些必须通过正式 Service/Repository、权限与审计设计后另行实施；当前计划
只能作为隔离校验/预览，不得直接改库或写真实账本。

## 5. 与 MDB 范围变更的关系

- 若取消真实 MDB 迁移，本计划提供“如何安全建立期初”的校验基础；
- 但**写入路径仍未完成**，因此不能把“取消迁移”直接写成“期初建账已完成”；
- 迁移代码/测试/证据保留，未删除；
- 真实 MDB 兼容仍 NOT_VERIFIED，范围变更待用户确认。
