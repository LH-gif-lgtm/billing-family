# P4-R5-CLOSURE-R1 最终验收

- 日期：2026-11-09
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`a898520f206a4afe2465f2e6a9ead379ff57139d`
- 复核修复：`242db5e`（默认拒绝仓范围 + SQL 下推分页）
- 收口提交：`f40cd91`（实现）、`6212f87`（测试）、`495ab3b`（文档/证据）、最终 HEAD 见提交链
- Schema：V17 / 93 表 / 4 视图
- 全量回归：`1261 / 0 / 0 / 17`，BUILD SUCCESS，05:19
- 真实 JavaFX：15/15 方法通过（7 组 R5 + 8 组既有业务），427.0s
- 独立 Mimosa：0 findings
- 保护资产：6/6 SHA-256 未变；旧原件 112/112；根日志 31 个

## 1. 判定

```text
P4-R5-CLOSURE-R1：PASS
```

判定范围：本轮隔离 SQLite、真实 Service、真实 JavaFX Stage、独立扫描和证据链。  
不包含：生产库迁移、正式会计/税务结论、远程渗透测试、真实用户账本操作。

## 2. 验收门禁

| 门禁 | 结果 | 证据 |
|---|---|---|
| 统一库存总览 | PASS | `P4_R5_INVENTORY_LEDGER.md`；`gui-ledger/r5-ledger-overview.png` |
| SKU/商品/仓库/分类/状态/数量/金额筛选 | PASS | `InventoryLedgerTest`；GUI 关键词/仓库/分类/状态/数量/金额控件 |
| 数据库分页 20/50/100 | PASS（总览/流水均为 SQL LIMIT/OFFSET） | `P4_R5_INVENTORY_LEDGER.md` |
| SKU 库存卡片 | PASS | `gui-ledger/r5-ledger-card.png` |
| 库存流水穿透 | PASS | `gui-ledger/r5-ledger-flow.png`；`r5-ledger-document.png` |
| 独立数量复算 | PASS | `InventoryLedgerTest.independentRecomputePassesAndDetectsTamperedFacts` |
| 独立成本复算 | PASS | 同上；成本池/分录/层/权限/差异 |
| 质量报损部分数量 3+2+5 | PASS | `gui-quality-scrap/`；`QualityWorkflowTest` |
| 报损冲正 GUI | PASS | `gui-scrap/r5-scrap-reverse-confirm.png` |
| 调拨冲正 GUI | PASS | `P4_R5_REVERSAL_GUI.md`；调拨 E2E 回归 |
| 细粒度库存权限 | PASS | `P4_R5_PERMISSION_MATRIX.md`；`InventoryAccessFoundationTest` |
| 七组 GUI E2E | PASS（7/7） | `P4_R5_GUI_E2E_REPORT.md` |
| 1k/5k/10k 性能 | PASS | `P4_R5_PERFORMANCE_REPORT.md` |
| 5×2×3 视觉矩阵 | PASS（30 图 + 页面截图） | `P4_R5_VISUAL_ACCEPTANCE.md` |
| 全量测试 | PASS | `evidence/r3-final-after/full-regression.txt` |
| 采购/销售/结算/退货退款回归 | PASS（8/8 既有 GUI） | `evidence/r3-final-after/gui-all.txt` |
| 独立安全审计 | PASS（0 findings） | `evidence/r3-final-after/mimosa-report.md` |
| 保护资产未变化 | PASS | `P4_R5_ASSET_AUDIT.md` |
| 文档与提交链 | PASS | `P4_R5_COMMIT_CHAIN.md` |

## 3. 新增证据摘要

```text
Mimosa scanId: scan-2026-11-09T05-55-03.000Z-97b6eea28c64
Mimosa seal:   sha256:7eaa13a7dcac5c3619a8f8e7b329403df7233498fe46e6a11ded7951cca5a7c0
GUI:           15 tests / 0 failures / 0 errors / 427.0s
Full:          1261 tests / 0 failures / 0 errors / 17 skipped / 05:12
Perf 10k:      repo first 138ms, service 296ms, FX 132ms
```

## 4. 残余限制

- Git Hook `scanner_enobufs` 仍为 `NOT_VERIFIED`；独立 Mimosa 0 findings 不等于 Hook 通过。
- 3 个 DPI 档位是 JavaFX 逻辑字号缩放模拟（100/125/150），未改变操作系统 DPI；宿主当前系统缩放约 125%。见视觉报告。
- 当前没有预留库存事实；“可用=账面-预留（预留=0）”是明确口径，不是伪造预留。
- 升级/新绑定后默认不授予任何仓库范围；管理员需在库存“权限”页显式授权功能与仓。
- 本轮未执行生产迁移、未连接真实用户账本、未修改正式发行目录。
- 性能数据是单机基线，不是容量承诺。

## 5. 结论

P4-R5 的库存作业、台账、权限、复算、质量部分报损、冲正、GUI、性能、视觉、安全和证据链已闭合。  
在上述范围内，本轮状态为 `PASS`；残余限制已单列，未写成已完成。
