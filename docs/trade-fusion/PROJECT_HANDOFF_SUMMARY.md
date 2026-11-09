# Billing 商贸融合项目总览（交接版）

> **2026-11-09 收口更新**：本文件记录的是 P4-R5 closure 之前的状态。R5 已在
> `feature/trade-fusion-p4-r1-closure` 完成收口，Schema V17 / 93 表 / 4 视图，
> 全量 1260/0/0/17、15/15 真实 GUI、Mimosa 0 findings、保护资产 6/6 未变。
> 当前状态与证据入口以
> `docs/trade-fusion/p4-r5-closure-r1/P4_R5_FINAL_ACCEPTANCE.md` 为准。

- 生成日期：2026-11-08
- 当前 HEAD：`26201f8`
- 分支：`feature/trade-fusion-p4-r1-closure`
- 当前 Schema：V15 / 91 表
- 当前阶段：P4-R5 库存作业中心 = `PARTIAL`
- 代码位置：`C:\Users\L.L\Desktop\billing`
- 说明：本文件汇总现有各阶段文档与当前代码/测试事实，作为交接入口；原阶段文档和截图保留在各自目录，未删除、未覆盖。

---

## 1. 项目是什么

Billing 是本地离线家庭账本产品。本项目把旧系统“小管家商贸通”的采购、销售、库存、往来、资金、退货退款、库存作业能力融合进 Billing 的 JavaFX 桌面应用。

硬边界：

- 不修改真实用户账本 `%LOCALAPPDATA%\Billing`。
- 不修改正式发行目录 `dist/Billing`、`release-personal/Billing`。
- 不修改旧系统 112 个原件。
- 不执行生产迁移、不修复旧 MDB、不伪造历史业务或会计结论。
- 所有新业务测试使用隔离临时 SQLite。
- 未 push 远程；未 reset --hard；未 clean 用户未跟踪目录。

---

## 2. 当前质量基线

```text
全量回归：1182 tests / 0 failures / 0 errors / 10 skipped
BUILD SUCCESS，5:20
GUI：8 个方法单独执行通过
独立 Mimosa：0 findings
scanId：scan-2026-11-08T09-47-31.269Z-1de421808c52
seal：sha256:f94bd6a92073a02d198d996ae3ebbc05e26e8f9fef3d8e1b985d8544a51831d1
保护资产：6/6 SHA-256 未变
旧系统原件：112/112
根日志：31 个未变
Git Hook scanner_enobufs：NOT_VERIFIED
```

10 个跳过：

- 8 个真实 JavaFX GUI E2E（需要 `BILLING_P4_R2_GUI_DIR` 环境变量）。
- 2 个既有备份迁移测试。

8 个 GUI 方法：

```text
twoIdentityPurchaseClosureThroughRealWindows        采购闭环
twoIdentitySalesClosureThroughRealWindows           销售闭环
supplierPaymentClosureThroughRealWindows            付款/结算
returnRefundClosureThroughRealWindows               R4 退货退款
mergedRefundQualityClosureThroughRealWindows        R4 合并退款/质量
returnRefundPaginationThroughRealWindows            R4 45+45+45+45 分页
fundFlowPerformanceThroughRealWindows               10k 资金流水
transferPartialThroughRealWindows                   R5 调拨
```

---

## 3. 阶段总览

| 阶段 | 内容 | 当前状态 |
|---|---|---|
| P0 | 工程接管、保护资产、需求/旧资产登记 | 完成 |
| P1 | 应用平台、V3 商贸基础、幂等/审计 | 完成 |
| P2 | 采购/销售/库存/应收/收款/应付/付款/退款/订单/调拨/盘点/领料基础 | 完成 |
| P3 | 复式会计、成本引擎、期间、凭证生命周期 | 代码门禁完成；生产迁移/会计政策/税务/法定报表仍 BLOCKED/PARTIAL |
| P4-R1 | 采购 GUI 闭环 | PASS |
| P4-R2 | 销售 GUI 闭环 | PASS |
| P4-R3 | 结算/应收应付/资金/往来/对账 | PASS |
| P4-R4 | 退货/退款/合并退款/质量处置/冲正 | PASS（R4-CLOSURE-R1 收口后） |
| P4-R5 | 库存作业中心 | PARTIAL |
| P5 | 现代 UI/专业报表/智能业务中心 | 未开始 |

历史阶段文档仍保留在：

```text
docs/trade-fusion/
  p3-closure*/
  p4-r1*/
  p4-r2-sales/
  p4-r3-settlement/
  p4-r4-returns-refunds/
  p4-r4-closure-r1/
  p4-r5-inventory-operations/
```

---

## 4. 已可用的业务主链

### 4.1 采购

- 采购订单创建、编辑、提交、独立审核、退回修改。
- 双 Billing 身份登录；A 提交、B 审核；A 自审被拒。
- 分批采购入库；库存、成本、应付同事务。
- 采购源单/来源行、供应商、仓库、SKU 校验。
- 采购 GUI E2E 通过。

### 4.2 销售

- 销售订单创建、编辑、提交、独立审核。
- 分批销售出库；库存减少、成本出库、应收形成。
- 销售收款、核销、未分配收款。
- 销售 GUI E2E 通过。

### 4.3 结算/往来/资金

- 应付、供应商付款、付款核销、部分付款、多应付分配。
- 应收、客户收款、收款核销、部分收款。
- 预付款/未分配付款、预收款/未分配收款。
- 付款/收款冲正；资金流水；资金账户净额。
- 往来中心、应收/应付/资金对账。
- 采购/销售/结算 GUI 回归通过。

### 4.4 退货/退款/质量

- 采购退货、销售退货；来源单据/来源行、累计可退数量。
- 销售退货质量处置：可售/待检/破损/不可售。
- 质量记录、质量事件、质检转仓；库存/成本走正式调拨。
- 供应商退款（IN）、客户退款（OUT）、部分退款、未退余额。
- 合并退款：一笔退款单分配多条退货义务；退款单冲正。
- 退货冲正；已退款/已质检退货的安全阻断。
- R4 GUI 分页与合并退款/质量 GUI E2E 通过。

### 4.5 库存作业（R5 核心）

- 多仓库调拨：来源仓 → 在途仓 `SYS-TRANSIT` → 目标仓，支持部分调出/部分调入。
- 盘点：完整快照、盘盈/盘亏、快照过期拒绝。
- 报损：DAMAGE 单、库存 OUT、成本结转；质量记录关联 Service。
- 内部领料：部门/项目/用途、部分发料、部分退料、超发/超退拒绝。
- 审核分离：制单人/提交人不能自审。
- 所有库存变化走正式库存流水和成本引擎；不直接 UPDATE 余额。
- 调拨真实 GUI E2E 通过。

---

## 5. 数据库与核心模型

### 5.1 迁移

```text
V1  家庭账本基础
V2  家庭安全
V3  商贸基础
V4  单据/库存/应收/收款
V5  应付/付款/退款
V6  订单履约/盘点
V7  原额留痕/抵销/转账/冲正
V8  非单据会计事件
V9  成本引擎
V10 科目/凭证/总账
V11 凭证生命周期
V12 成本更正依据
V13 商贸身份/审批留痕
V14 合并退款/质量处置
V15 库存作业进度/移动/盘点快照/质量报损关联
```

当前 91 表。V14/V15 都是追加式，不重建采购/销售/退货核心表。

### 5.2 单据与状态

`biz_document` 状态：

```text
DRAFT → SUBMITTED → APPROVED → POSTED → VOIDED
```

- 单据类型：采购、销售、调拨、盘点、报损、领料等。
- 部分执行状态不塞进 `biz_document.status`，由 V15 进度表派生：
  - `biz_inventory_progress`
  - `biz_inventory_move`

### 5.3 库存/成本

- `biz_stock_balance`：SKU×仓库当前结存，禁止负数。
- `biz_stock_ledger`：每次库存变化流水。
- `biz_cost_pool`：SKU×仓库成本池；不同仓库独立。
- `biz_cost_layer`：FIFO 层。
- `biz_cost_entry`：成本分录。
- 调拨：来源成本 → 在途 → 目标成本，不产生销售/采购利润。
- 报损/领料/盘亏：按当前成本出库；退料/盘盈按规则回库。

### 5.4 R5 追加表

```text
biz_inventory_progress   单据行进度：shipped/received/issued/returned/scrapped
biz_inventory_move       每次部分移动 + 子单据 + 成本 + 质量来源
biz_stocktake_snapshot   完整盘点快照
biz_quality_scrap        质量记录 → 报损单关联
SYS-TRANSIT              调拨在途系统仓（非默认仓）
```

### 5.5 关键服务

```text
TradeDocumentService                 通用单据状态/过账/冲正
TradeInventoryOperationService       R5 调拨/领料/报损/部分执行
TradeStockTransferService            调拨子单据
TradeStocktakeService                盘点快照/差异
TradeCostService                     MAVG/FIFO 成本
TradeReturnService                   采购/销售退货
TradeRefundService                   单笔/合并退款
TradeQualityService                  质量处置/质检转仓
TradeReversalService                 收款/付款/退款冲正
```

---

## 6. R5 已完成与未完成

### 已完成

| 项 | 状态 |
|---|---|
| V15 追加式迁移 | 完成 |
| 多仓库调拨/在途/部分调入 | 完成 |
| 调拨成本守恒/冲正 Service | 完成 |
| 调拨真实 GUI E2E | 通过 |
| 盘点快照/盘盈盘亏/过期拒绝 | 完成 |
| 报损/质量报损关联 Service | 完成 |
| 领料/退料/部分发料/超发超退 | 完成 |
| 审核分离 | 完成 |
| 库存流水/成本分录 | 子单据正式写入 |
| 全量回归 | 1182/0/0/10 |

### 未完成

1. 统一库存总览、SKU/仓库/分类/数量/金额筛选、数据库分页。
2. 库存卡片、流水穿透、库存台账中心。
3. 7 组 R5 GUI E2E 只完成调拨 1 组；盘点/报损/质量报损/领料/退料/综合查询未做 GUI E2E。
4. 1k/5k/10k SKU 库存性能未测量。
5. R5 5×2×3 视觉矩阵未完成。
6. 细粒度库存权限、导出权限未实现；当前统一使用 `TradeModule.INVENTORY`。
7. 全库独立库存复算脚本未完成。
8. 质量报损只支持整行，部分数量未开放。
9. 报损/调拨冲正 GUI 入口未开放。
10. 盘点复盘通过新建任务，不是同一任务多版本。
11. `scanner_enobufs` Hook 未验证。

因此：

```text
P4-R5-INVENTORY-OPERATIONS：PARTIAL
```

---

## 7. 测试与构建

### 构建/全量

```bash
mvn -B clean verify
```

预期：

```text
Tests run: 1182, Failures: 0, Errors: 0, Skipped: 10
```

### GUI

所有 GUI 方法都需要：

```bash
BILLING_P4_R2_GUI_DIR="C:/path/to/output" \
mvn -B -Dtest=TradeGuiE2ETest#<method> test
```

例：

```bash
BILLING_P4_R2_GUI_DIR="C:/temp/r5-shots" \
mvn -B -Dtest=TradeGuiE2ETest#transferPartialThroughRealWindows test
```

普通 `mvn verify` 不会跑这 8 个方法，必须单独执行。

### 测试数据

- 全部使用 `TempDb`/临时 SQLite。
- 不连接真实用户账本。
- 测试期间固定 2026-11 业务期间。

---

## 8. 交接注意事项

1. **SYS-TRANSIT 是系统仓**
   - 任何“取第一个仓库”的代码都不能假设它是业务主仓。
   - 仓库列表已把 `SYS-TRANSIT` 排到最后；仍建议按编码/明确选择。

2. **列表查询返回单据头**
   - `searchInventory` 返回的 `TradeDocument` 没有 lines。
   - 执行动作前用 `trade.documents().find(id)` 加载完整单据。

3. **调拨/领料是母子单据**
   - 母单不一定有库存流水。
   - 库存流水、成本分录在子单据；审计需关联看。

4. **盘点不冻结库存**
   - 快照 + 过账校验；期间有流水会拒绝，要求复盘。
   - 零差异盘点不会生成单据。

5. **退料成本是平均已发料成本**
   - 可能有分币舍入；严格追溯需继续增强成本层。

6. **保护资产**
   - 不要修改 `data/billing.db`、`dist/Billing/**`、`release-personal/**`、旧系统 112 原件、根 `logs/`。
   - 测试只用临时库。

7. **Hook**
   - `scanner_enobufs` 为 `NOT_VERIFIED`；独立 Mimosa 0 不等于 Hook 通过。

---

## 9. 建议后续开发顺序

1. 库存台账中心：
   - 总览、筛选、分页、库存卡片、流水穿透。
2. 补 6 组库存 GUI E2E：
   - 盘点、普通报损、质量报损、领料、退料、综合查询。
3. 库存 1k/5k/10k SKU 性能。
4. R5 5 分辨率 × 2 主题 × 3 缩放视觉矩阵。
5. 细粒度库存权限与导出权限。
6. 全库库存独立复算脚本。
7. 质量报损 UI/部分报损、报损/调拨冲正 GUI。
8. 之后再进入 P5 库存追溯/风险/决策/专业报表。

---

## 10. 当前提交

```text
398a5c6 docs(p4): record R4 closure commits
ac563d7 feat(p4): add inventory operations and in-transit transfer
b1e0482 test(p4): cover inventory operations and transfer GUI
876dfb7 docs(p4): record inventory operations partial acceptance
26201f8 docs(p4): record inventory operations closure commits
```

当前 HEAD：`26201f8`。

未 push、未 reset --hard、未 clean；工作区仅剩用户原有未跟踪目录：

```text
billing-acceptance/
docs/merge-analysis/
docs/project-cleanup/
```

---

## 11. 文档入口

- R5 总验收：
  `docs/trade-fusion/p4-r5-inventory-operations/P4_R5_FINAL_ACCEPTANCE.md`
- R5 未完成项：
  `docs/trade-fusion/p4-r5-inventory-operations/P4_R5_OPEN_ISSUES.md`
- R5 架构：
  `docs/trade-fusion/p4-r5-inventory-operations/P4_R5_INVENTORY_ARCHITECTURE.md`
- R5 数据库：
  `docs/trade-fusion/p4-r5-inventory-operations/P4_R5_DATABASE_DESIGN.md`
- R5 测试：
  `docs/trade-fusion/p4-r5-inventory-operations/P4_R5_TEST_REPORT.md`
- R4 收口：
  `docs/trade-fusion/p4-r4-closure-r1/P4_R4_FINAL_ACCEPTANCE.md`
- R3：
  `docs/trade-fusion/p4-r3-settlement/P4_R3_FINAL_ACCEPTANCE.md`
- R2：
  `docs/trade-fusion/p4-r2-sales/P4_R2_FINAL_ACCEPTANCE.md`
- R1：
  `docs/trade-fusion/p4-r1-closure-r2/P4_R1_R2_FINAL_ACCEPTANCE.md`
- P3 生产阻塞：
  `docs/trade-fusion/p3-closure-r5/R5_FINAL_ADMISSION_REPORT.md`
- 总保护资产：
  `docs/trade-fusion/PROTECTED_ASSETS.md`
- 旧资产登记：
  `docs/trade-fusion/LEGACY_ASSET_REGISTER.csv`
