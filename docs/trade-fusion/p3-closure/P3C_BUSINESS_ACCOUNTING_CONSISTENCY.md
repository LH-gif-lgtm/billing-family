# P3C-P6 业务与会计一致性

- 日期：2026-11-06
- 范围：现有 Billing 商贸业务 → 库存/成本/往来/资金 → 会计事件 → 凭证。
- 结论：**PARTIAL**。已实现业务链由自动化测试覆盖；旧账历史证据不足，不能把测试通过等同于旧账一致性。

## 1. 映射与证据

| 业务操作 | 财务影响 | 现有证据 | 状态 |
|---|---|---|---|
| 采购入库 | 库存+、应付+、成本层+ | `TradeBusinessFlowTest`、`TradeCostEngineTest`、`TradeVoucherEngineTest` | VERIFIED（测试库） |
| 采购付款 | 资金-、应付- | `TradeF2Test`、`TradeVoucherEngineTest` | VERIFIED |
| 采购退货 | 库存-、应付-、成本来源/替代 | `TradeF2Test`、`TradeCostEngineTest.fifoConsumedSourceLayer...` | VERIFIED |
| 供应商退款 | 资金+、应付- | `TradeF2Test`、`TradeAccountingOperationEventTest` | VERIFIED |
| 销售出库 | 库存-、成本+、应收+ | `TradeVoucherEngineTest`、`TradeCostEngineTest` | VERIFIED |
| 销售收款 | 资金+、预收/应收 | `TradeVoucherEngineTest` | VERIFIED |
| 销售退货 | 库存+、成本-、应收- | `TradeF2Test`、`TradeCostEngineTest` | VERIFIED |
| 客户退款 | 资金-、退款义务 | `TradeF2Test` | VERIFIED |
| 库存调拨 | 仓库数量、成本守恒 | `TradeOrderTransferTest`、`TradeCostEngineTest.transfer...` | VERIFIED |
| 盘点 | 数量、成本差异 | `TradeOrderTransferTest`、`TradeCostEngineTest.stocktake...` | VERIFIED |
| 报损/领料 | 库存-、费用/成本 | `TradeOrderTransferTest`、`TradeCostEngineTest` | VERIFIED |
| 应收应付抵销 | 往来余额，不产生资金 | `TradeF2Test`、`TradeVoucherEngineTest` | VERIFIED |
| 内部转账 | 资金账户守恒、不产生损益 | `TradeF2Test`、`TradeVoucherEngineTest` | VERIFIED |
| 手工凭证 | 总账与辅助账差异 | `TradeVoucherLifecycleTest` | VERIFIED（只写总账） |
| 单据撤销 | 库存/成本反做 + 反向凭证 | `TradeF2Test`、`TradeVoucherEngineTest.documentVoid...` | VERIFIED |

## 2. 关键不变量

- 每个业务事件可追溯到源单据/源操作（`source_document_id`/`source_type/source_id`）；
- 同一源事件 + 规则版本只生成一次有效凭证；
- 冲销必须指回原凭证；
- 失败整笔回滚；制证失败可重试；
- 已关闭期间不能直接改写；
- 手工凭证不能改库存数量/银行实际余额；
- 总账与 AR/AP/资金/成本对账差异在结账时阻断。

## 3. 未验证/缺口

- 旧 Access 业务与 Billing 凭证的逐笔一致性未建立（旧系统无复式凭证）；
- 旧销售 498,177.50 / 收款 470,492.50 / 应收差额 27,685.00 未与客户余额闭合；
- 旧采购 330,478.70 应付与旧报表应付不一致；
- 旧库存 118/1,182.08 与旧报表库存不一致；
- 税额/折扣/退货/调拨/盘点等旧业务缺少实际样本；
- 真实账套未迁移，所有验证只在临时测试库。

## 4. 结论

**PARTIAL**：新系统业务-会计链有自动化测试证据；旧账业务-会计一致性 **BLOCKED**，等待历史余额、税务和黄金样本。
