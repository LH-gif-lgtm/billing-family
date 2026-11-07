# P4_AR_AP_FUND_UI_REPORT

## 实现

- 往来资金 Tab 显示：
  - 应收未核销合计
  - 应付未核销合计
  - 资金账户表（编码、名称、类型、币种、状态）
- 工作台统计卡显示应收/应付。

## 未实现

- 应收/应付明细列表
- 客户/供应商往来详情
- 账龄
- 收款/付款录入
- 核销分配、部分/多单核销
- 未分配款、退款、冲正
- 资金流水、内部转账

## 服务层

`TradeSettlementService`、`TradePayableService`、`TradeFundTransferService`、`TradeReversalService` 已存在；  
P4 未接 UI 写操作。

```text
汇总只读：PASS
收付款/核销 GUI：NOT_IMPLEMENTED
P4-6 门禁：BLOCKED
```
