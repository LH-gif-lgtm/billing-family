# V4.4 资金往来与凭证中心验收

- 日期：2026-11-16；结论：**收付款/核销/应收应付/凭证/冲销均由正式服务提供；现代数据集读取同一子账与凭证事实**

## 1. 已具备

- 资金：收款、付款、内部转账、退款、冲正；`TradeFundLedgerRepository` 统一流水。
- 核销：`ReceiptAllocationTest`/`SupplierPaymentLifecycleTest` 覆盖部分/多次收付款、分配与剩余。
- 应收应付：`TradeSettlementRepository`/`TradePayableRepository`；D-11=B 双口径账龄服务。
- 凭证：`TradeVoucherService`/`TradeVoucherTraceService`；来源 DOCUMENT/FUND_TRANSFER/OPERATION_EVENT 穿透；COST 遮蔽。
- 数据集：funds-accounts/flows/settlements/writeoff/unallocated、party-ar/ap/aging/summary 均来自正式子账。

## 2. 本轮验证

| 测试 | 结果 |
|---|---|
| `ReceiptAllocationTest` | 3 / 0 / 0 / 0 |
| `SupplierPaymentLifecycleTest` | 3 / 0 / 0 / 0 |
| `TradeVoucherEngineTest` | 4 / 0 / 0 / 0 |
| `TradeVoucherTraceServiceTest` | 3 / 0 / 0 / 0 |
| 正式 GUI E2E（历史） | 收付款/核销/退款/凭证穿透覆盖 |
| 适配器 | 资金/往来/账龄数据集行值与权限测试 PASS |
| 金向量 | `TradeAgingGoldenVectorTest` 2、`TradePayableAgingGoldenVectorTest` 1、`TradeProfitGoldenVectorTest` 4 PASS |

## 3. 检查点

- 重复收款/付款：幂等 + 状态；超额核销被拒绝；部分核销保留余额。
- 账龄：开票口径与到期逾期口径分开，未混合。
- 凭证穿透：无 COST 时金额遮蔽；来源缺失显示标注而非抛错。
- 资金流水：收/付/转账/退款/冲正统一流水，期初资金无统一流水行（已知口径）。

## 4. 未完成

- 现代统一入口复用正式商贸 FXML；未另建独立资金面板。
- 真实打印机/真实第二用户未验。
- 正式数据未接（C 阶段）。
- 本轮 GUI 子集未重跑（按用户暂停该命令）；沿用历史 20 项 GUI E2E 证据与未变主源码。
