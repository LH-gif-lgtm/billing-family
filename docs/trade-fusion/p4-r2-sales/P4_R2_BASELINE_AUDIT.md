# P4_R2_BASELINE_AUDIT

- 日期：2026-11-07
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`9fd3f39a8696e1ed2b1e45a2335c306d72d09ffc`
- Schema：V13 / 82 表（本轮未升级）
- Java：21
- JavaFX：21.0.12
- SQLite：3.53.4.0
- Maven：3.9.9
- JUnit：5.12.2

## 1. 起始工作区

```text
?? billing-acceptance/
?? docs/merge-analysis/
?? docs/project-cleanup/
```

用户原有未跟踪目录未触碰。已跟踪工作区干净。

## 2. 销售模块现状审计

### 已有服务

- `TradeOrderService`：采购/销售订单共用，`Create.purchase` 区分类型。
- `TradeOrderFulfillmentService`：`receive` 采购收货，`ship` 销售出库。
- `TradeDocumentService.post`：
  - 销售收入在 **销售出库单过账成功时** 生成应收；
  - 订单创建/审核本身不生成应收；
  - 每次分批出库生成独立出库单和独立应收；
  - 销售出库按成本引擎结转。
- `TradeSettlementService`：
  - 收款是独立事实；
  - 一笔收款可多次核销；
  - 一次核销对应一张应收；
  - 核销受“收款未分配额”和“应收余额”双约束；
  - 跨客户核销拒绝；
  - 核销写资金流水与业务事件。
- `TradeCostService`：MAVG/FIFO 成本池与分录。
- `TradeIdentityService` / `TradeAuthorizationService`：身份与权限。

### 已有缺口

- 销售订单 GUI 只读。
- 没有销售审核页。
- 没有销售出库页。
- 没有应收查询页。
- 没有收款登记/核销页。
- 没有客户销售历史。
- 没有资金账户新建 UI。
- 没有销售 GUI E2E。
- 收款备注没有独立字段；本轮通过审计 change_summary 持久化。
- 收款方式没有独立列；本轮用资金账户 `account_type` 表达。

## 3. 关键业务契约

```text
订单创建/审核：不产生应收、不扣库存
销售出库过账：扣库存 + 结转成本 + 生成应收
收款登记：增加资金账户流水，不直接改应收
收款核销：减少收款未分配额 + 减少应收余额
```

本轮不修改该契约，只通过 GUI 暴露真实服务。

## 4. 保护资产起始值

```text
release-personal/Billing/Billing.exe      0bb30c47…efeaf91
release-personal/Billing/app/billing.jar  124fb674…2cb8c
dist/Billing/Billing.exe                  91278cf4…7c053
dist/Billing/app/billing.jar              a10e6148…edc8f3b
dist/Billing/data/billing.db              dffde84c…4be3
data/billing.db                           c00d9065…d5ae
```

旧原件清单：112 个。

## 5. 结论

```text
基线读取：PASS
Schema 稳定性：V13 未改
销售服务能力：已有，缺口主要在 GUI 与测试
保护资产：起始值一致
```
