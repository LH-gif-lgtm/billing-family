# P4_R1_BASELINE_AUDIT

- 起始 HEAD：`e5c494c345bd13f7be69a3e0161806ecbcb4bbf9`
- 分支：`feature/trade-fusion-p4-r1-closure`
- Schema 起点：V12 / 82 表；本轮升级 V13
- 现有 UI：商贸只读工作台 + 身份绑定按钮
- 现有服务：TradeIdentityService、TradeMasterDataService CRUD、订单/履约/库存/成本/应付
- 起始测试：1131 / 0 / 0 / 2
- 保护资产：6 个正式账本/发行物未变

## 真实代码检查

- `TradeOrderRepository` 缺少提交/审核字段；`approve` 仅改状态。
- `TradeIdentityService` 绑定基于 identityId，但无 DB 唯一约束。
- 工作台没有采购写页面。
- 订单表无 approved_by/submitted_by。

```text
P0：PASS
```
