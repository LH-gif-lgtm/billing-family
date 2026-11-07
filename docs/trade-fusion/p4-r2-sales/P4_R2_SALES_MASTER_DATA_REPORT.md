# P4_R2_SALES_MASTER_DATA_REPORT

## 1. 复用范围

销售基础资料复用采购模块已有体系，不新建第二套商品/客户/仓库：

- 商品、SKU、单位、仓库：`TradeMasterDataService` / `TradeMasterDataRepository`。
- 供应商/客户：`biz_party` + `biz_party_role`。
- 资金账户：`biz_fund_account`。

## 2. 客户

销售订单只允许选择：

- 状态 ACTIVE；
- 角色包含 CUSTOMER；
- 单位、SKU、商品、仓库均有效。

新建往来单位时可选择：

```text
SUPPLIER
CUSTOMER
BOTH
```

`BOTH` 实际写入 SUPPLIER + CUSTOMER 两个角色。

停用客户后：

- 新建销售订单被 `TradeOrderService.validate` 拒绝。
- 历史销售订单仍可读取。
- 客户详情“最近销售订单”仍显示历史。

## 3. 商品/SKU

销售订单校验：

- SKU 存在且 ACTIVE。
- 所属商品 ACTIVE。
- 单位 ACTIVE。
- 同一订单不能重复 SKU。

停用 SKU/商品后不能新建销售订单，也不能继续出库。

## 4. 仓库

- 销售订单仓库必须 ACTIVE。
- 出库仓库固定取订单仓库，页面不能改错仓库。
- 服务会再次校验订单仓库 ACTIVE。

## 5. 资金账户

新增 `TradeActionDialogs.newFundAccount`：

- 编码、名称、类型（CASH/BANK/WECHAT/ALIPAY/OTHER）。
- 资金账户页面显示 `fundLedger.netForAccount` 净额。
- 收款必须选择 ACTIVE 资金账户。

## 6. GUI 验证

真实 JavaFX 销售 E2E 完成：

- 新增单位并编辑。
- 新增 SKU-A / SKU-B 商品。
- 新增往来单位 CUST01，角色 BOTH。
- 新增仓库 WH01。
- 新增资金账户 RC-CASH。
- 客户详情显示销售历史。

截图：

- `s00-goods-management.png`
- `s00-customer-management.png`
- `s00-warehouse-management.png`
- `s00-unit-management.png`
- `s00-fund-account.png`
- `s20b-customer-sales-history.png`

## 7. 测试

- 销售订单测试覆盖停用客户后禁止新订单。
- 出库测试覆盖停用 SKU 后禁止出库。
- 采购回归测试覆盖商品/SKU/仓库/单位停用规则。

## 8. 限制

- 收款方式没有独立 `biz_payment.method` 列；使用资金账户 `account_type` 表达。
- 没有新增客户专属表；客户/供应商统一往来单位。
- 资金账户编辑/停用 UI 尚未提供（本轮只新增）。

## 9. 结论

```text
客户角色与停用：PASS
商品/SKU/仓库校验：PASS
资金账户新增与净额：PASS
客户销售历史：PASS
复用采购主数据：PASS
```
