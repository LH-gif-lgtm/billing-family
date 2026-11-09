# P4-R5 细粒度库存权限矩阵

## 1. 动作

`InventoryAction`：

```text
OVERVIEW, DETAIL, LEDGER, COST, EXPORT
TRANSFER_CREATE/SUBMIT/APPROVE/EXECUTE/REVERSE
STOCKTAKE_CREATE/APPROVE/POST
SCRAP_CREATE/APPROVE/POST/REVERSE
MATERIAL_CREATE/APPROVE/ISSUE/RETURN
QUALITY_SCRAP
```

## 2. 入口映射

| 动作 | Service 入口 | 仓范围 |
|---|---|---|
| TRANSFER_CREATE | `createTransfer` | 来源仓 |
| TRANSFER_SUBMIT | `submitTransfer` | 来源仓 |
| TRANSFER_APPROVE | `approveTransfer` | 来源仓 |
| TRANSFER_EXECUTE | `ship` / `receive` | 来源仓 / 目标仓 |
| TRANSFER_REVERSE | `reverseTransfer` | 来源仓 + 目标仓 |
| STOCKTAKE_CREATE | `createStocktake` / `submitStocktake` | 盘点仓 |
| STOCKTAKE_APPROVE | `approveStocktake` / `approveOperation` | 盘点仓 |
| STOCKTAKE_POST | `postStocktake` | 盘点仓 |
| SCRAP_CREATE | `createScrap` / `submitScrap` | 报损仓 |
| SCRAP_APPROVE | `approveScrap` | 报损仓 |
| SCRAP_POST | `postScrap` | 报损仓 |
| SCRAP_REVERSE | `voidScrap` | 报损仓 |
| MATERIAL_CREATE | `createMaterialRequest` / `submitMaterial` | 领料仓 |
| MATERIAL_APPROVE | `approveMaterial` | 领料仓 |
| MATERIAL_ISSUE | `issue` | 领料仓 |
| MATERIAL_RETURN | `returnMaterial` | 领料仓 |
| QUALITY_SCRAP | 质量报损创建/过账 | 质量当前仓 |

## 3. 会话与防冒用

- `requireCurrentOperator` 要求当前 `SecuritySession` 身份与操作员 `identity_id` 一致。
- 旧库存 Service 入口统一经 `TradeInventoryAccessService`；无会话直接拒绝。
- 通用 `TradeDocumentService` 对库存单据类型增加会话检查。
- 库存单据审核（通用 `approve` 与专用入口）禁止制单人/提交人自审。

## 4. 仓范围

- 功能权限与仓权限取交集；空仓范围表示没有任何可见仓，绝不表示全部仓。
- `SYS-TRANSIT` 不直接授权，只能通过原调拨单操作。
- 新仓不自动继承授权。
- 总览/卡片/流水按 `DETAIL`/`LEDGER` 仓范围过滤。
- 成本列单独 `COST`；导出单独 `EXPORT`。

## 5. 默认授权与升级

- 新绑定管理员：`TradeIdentityService.bindCurrent(fullManager=true)` 只种子功能动作；**不授予任何仓库范围**，COST/EXPORT 也不自动授予。
- V17 数据迁移：对已有 `INVENTORY` 模块权限按旧操作映射功能动作；`BROWSE` 只映射 OVERVIEW/DETAIL/LEDGER，绝不派生 COST/EXPORT；**不写入任何仓权限行**。旧操作员升级后默认看不到任何仓，必须由管理员在“权限”页显式授权。
- 管理员在库存工作台“权限”页分别保存功能权限和仓权限；`SYS-TRANSIT` 不可直接授权。
- 撤销立即生效：`SecuritySession.notifyPermissionsChanged` + 每次请求重新读权限，无缓存。

## 6. 拒绝审计

`TradeInventoryAccessService` 捕获拒绝后写 `inventory.access.denied`，结果 `DENIED`；记录当前会话身份（无会话记 `unauthenticated`）和目标 operatorId，不信任调用方提交的身份。

## 7. 证据

- `TradeInventoryAccessService`
- `TradeIdentityService`
- `TradeInventoryOperationService`
- `TradeDocumentService`
- `InventoryAccessFoundationTest`
- `InventoryLedgerTest.readerSeesOnlyAuthorizedWarehouseAndMaskedCost`
