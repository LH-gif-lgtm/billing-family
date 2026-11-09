# P4-R5-CLOSURE-R1 未闭合事项

更新日期：2026-11-09。产品基线 `a898520`，本轮收口提交见 `P4_R5_COMMIT_CHAIN.md`。

## 1. 原 P0/P1 缺陷

| 问题 | 状态 | 证据 |
|---|---|---|
| R5-P0-01 无会话创建库存单 | 已收口 | `TradeInventoryAccessService` + 通用库存单据会话检查；`InventoryLedgerTest.noFamilySessionCannotReadLedger` |
| R5-P0-02 通用审核自审 | 已修复 | `TradeDocumentService.approve` 库存类型自审拦截；`approveInternal` 仅供内部子单 |
| R5-P0-03 只读冲正空移动调拨 | 已收口 | `TRANSFER_REVERSE` + 仓范围；`InventoryOperationsTest` |
| R5-P1-04 退料成本 0 | 已修复 | `returnMaterial` 读取 IN 成本分录；测试断言 500 |
| R5-P1-05 在途成本串账 | 已修复 | 母单来源层分配；`InventoryTransitCostTest` 15 项 |
| R5-P1-06 报损重放 | 已修复 | 共用幂等过账；`scrapReplayDoesNotRepeatProgressOrMoves` |
| R5-P1-07 盘点净零移动 | 已修复 | V16 流水水位；`stocktakeRejectsNetZeroInterveningMovements` |
| R5-P0-08 质量超量 | 已修复 | 累计 ACTIVE + 待过账数量；3+2+5/并发/GUI |

## 2. 本轮已完成

统一台账、筛选、分页、卡片、流水穿透、原始单据；独立数量/成本复算及篡改负例；细粒度动作/仓权限、成本/导出独立、拒绝审计、V17 种子；质量部分报损 3+2+5、并发、冲正；报损/调拨冲正 GUI 二次确认；7 组 R5 GUI + 8 组既有 GUI；1k/5k/10k 性能；5×2×3 视觉；全量 1260/0/0/17；Mimosa 0；资产 6/6、旧原件 112/112、根日志 31。

## 3. 残余限制（不是未完成功能）

1. Git Hook `scanner_enobufs`：`NOT_VERIFIED`；独立 Mimosa 0 findings 不能替代 Hook。
2. 3 个 DPI 档位是 JavaFX 逻辑字号缩放模拟；未改变操作系统 DPI。宿主系统缩放约 125%。
3. 没有预留库存模型；“可用=账面-预留（预留=0）”是明确口径。
4. 总览分页在 Service 层对 V17 读模型执行；流水为 SQL `LIMIT/OFFSET`。10k 实测 105ms；更大规模需 SQL 下推。
5. 未执行生产迁移、未连接真实用户账本、未修改正式发行目录、未 push 远程。
6. 未做远程渗透/供应链投毒演练；安全结论限于独立扫描与手工复核。

## 4. 状态

```text
P4-R5-CLOSURE-R1：PASS（范围见最终验收）
```

上述残余限制不构成本轮 P0/P1 未闭合；不得把它们写成“已消除”。
