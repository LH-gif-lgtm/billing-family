# P4_R5_SCRAP_REPORT

## 1. 实现

- 母单 `DAMAGE`，仓库、SKU、数量、报损原因，草稿/提交/审核/过账。
- 过账使用正式库存 OUT 和成本引擎；不生成采购费用/应付。
- 进度表记录 `scrapped_scaled`，防止重复报损。
- `biz_quality_scrap` 支持质量记录→报损单关联，ACTIVE 唯一；冲正时标记 VOID。

## 2. 测试

`InventoryOperationsTest.scrapAndStocktake`：

```text
采购 20，报损 2 → 库存 18，成本 9000
```

通过。

## 3. GUI

- 库存 → 报损：新建、提交、审核、过账。
- 质量处置页尚未提供“从质量记录报损”按钮；Service 已有质量关联能力。

## 4. 结果

```text
普通报损 Service：PASS
质量报损关联 Service：已实现（未 GUI E2E）
报损 GUI 基础入口：已实现（未 GUI E2E）
```

## 5. 边界

- 质量报损按质量记录整行数量处理；部分报损未开放。
- 报损冲正 Service 已实现，GUI 未开放。
