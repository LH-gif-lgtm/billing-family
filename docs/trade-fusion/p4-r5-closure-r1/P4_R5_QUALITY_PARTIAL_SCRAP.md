# P4-R5 质量报损部分数量

## 1. 规则

- 质量记录状态必须为 `DAMAGED` 或 `UNSALEABLE`。
- 报损仓库必须等于质量记录当前仓；来源退货必须已过账。
- 报损行 SKU 必须等于质量 SKU，数量必须为正。
- 单次与累计数量不得超过质量数量。
- 累计 = 已 ACTIVE 报损 + 其他 DRAFT/SUBMITTED/APPROVED 报损 + 本次请求。
- 过账在事务内再次校验，防止并发绕过。

## 2. 3+2+5

质量数量 10：

1. 创建 3（剩余 10→7），提交。
2. 创建 2（剩余 7→5），提交。
3. 创建 5（剩余 5→0），提交。
4. 审核/过账三张单据，累计 ACTIVE=10，剩余=0。
5. 第四张 1 件在创建阶段即拒绝。

`QualityWorkflowTest.qualityScrapSupportsThreePlusTwoPlusFiveAndReversal` 与 GUI `qualityPartialScrapThroughRealWindows` 覆盖。

## 3. 并发

- `concurrentQualityScrapCreatesCannotExceedRemaining`：两个线程同时各创建 3 件，只有一个成功；另一个收到业务拒绝。
- `sharedPostCannotBypassQualityLimitAndFailureRollsBack`：即使通过通用单据入口直接过账，累计超限仍拒绝，库存/成本/状态回滚。

## 4. 冲正

报损冲正走 `voidScrap` → 通用 `voidPosted`，原单据置 VOIDED，库存恢复，成本反向。质量累计只统计 ACTIVE；冲正后释放额度，可重新创建。冲正保留原质量报损关联历史，不物理删除。

## 5. V16 约束

V16 删除 `ux_biz_quality_scrap_active`，改为 `ix_biz_quality_scrap_active_quantity`，允许同一质量记录多条 ACTIVE；累计上限由 Service 事务校验，不依赖单列唯一索引。

## 6. GUI

质量处置页选择 `DAMAGED`/`UNSALEABLE` 记录 → “质量报损”：显示质量数量、剩余可报损、本次数量、原因、创建后立即提交；数量超限或剩余为 0 时拒绝；创建后在报损页提交/审核/过账/冲正。

## 7. 证据

- `TradeDocumentService.validateScrapQuality`
- `TradeInventoryOperationService.createScrap/postScrap/qualityScrapRemaining`
- `TradeInventoryOperationRepository.pendingScrappedQuantity`
- `QualityWorkflowTest`
- `evidence/gui-quality-scrap/`
