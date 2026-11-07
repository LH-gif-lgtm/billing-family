# P4_R4_PERMISSION_SECURITY_REPORT

## 1. 身份

- GUI 动作通过 `TradeIdentityService` + `SecuritySession` 取当前 Billing 身份。
- 页面不接收可信 `operatorId` 参数。
- 商贸操作员由 `biz_operator.identity_id` 绑定；未绑定则拒绝写操作。

## 2. 权限

- 退货查询/建单：`PURCHASE` 或 `SALES` 模块 `BROWSE/EDIT`。
- 退货审核：`AUDIT`。
- 退货过账/冲正：`EXECUTE/VOID`。
- 退款执行/查询/冲正：`RECEIVABLE_PAYABLE` 模块对应权限。
- 审核人不能是制单人/提交人（服务层强制，非仅隐藏按钮）。

## 3. 输入与 SQL

- 所有外部输入使用 `PreparedStatement` 绑定。
- 查询条件 `NULL` 用 `? IS NULL OR column=?`，不做字符串拼接。
- 数量/金额/日期/原因/状态均做服务层校验。
- 退款幂等键包含退款、账户、金额、日期。
- 过账/冲正使用现有幂等与事务包装。

## 4. 审计

- 建单、提交、审核、过账、撤销、退款、退款冲正均写业务事件和审计。
- 退款审计包含账户、金额、日期、原因。
- 退货审计保留来源单据、来源行、数量、金额。

## 5. 未覆盖

- 未做渗透测试、越权自动化矩阵、并发 GUI 点击。
- GUI 是 JavaFX 控件级自动化，不是 OS 鼠标/人工点击。
- Git Hook `scanner_enobufs` 未取得结论：`NOT_VERIFIED`。
- 独立 Mimosa 结果见 `P4_R4_SECURITY_REVIEW.md`。
