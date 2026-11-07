# P4_R1_R2_APPROVAL_REPORT

## 1. 独立审核页面

`TradeWorkbenchController` 新增独立“采购审核”页签。

展示：

- 单号、日期、供应商、金额、状态。
- 制单人、提交人、审核人、提交时间。
- 查看详情。
- 审核通过。
- 退回修改。

审核人不是页面输入：审核动作从当前 Billing 登录身份绑定的商贸操作员取得。

## 2. 职责分离

服务层与 Repository 双重校验：

- 只有 `DRAFT` 且 `submitted_by` 非空的订单可审核。
- 审核人不能等于制单人。
- 审核人不能等于提交人。
- 审核权限必须为 `PURCHASE:AUDIT`。
- 自审失败不改变订单状态。

`TradeOrderService.approve` 在事务中写订单状态与审计。

## 3. 退回流程

`TradeOrderService.returnForRevision`：

- 仅 `AUDIT` 权限。
- 仅已提交草稿。
- 退回人不能是制单人/提交人。
- 必须填写原因，最长 500 字符。
- 同事务写审计。
- 订单回到未提交草稿，清空 `submitted_by/submitted_at/approved_by/approved_at`。
- 退回人、时间、原因保存在 `biz_audit_event`：
  - action = `order.return`
  - actor = `operator:<id>`
  - change_summary 含 `returnedBy` 与 `reason`。
- 没有新增 Schema 列；使用既有审计表保存历史。

## 4. 历史

`TradeOrderService.history` 读取 `biz_audit_event`：

- `order.create`
- `order.update`
- `order.submit`
- `order.approve`
- `order.return`
- `order.cancel`
- `order.close`

订单详情对话框将 `operator:<id>` 显示为操作员姓名，并翻译动作。

## 5. 验证

### 自动化测试

`TradeOrderApprovalSeparationTest`：1/1 通过。

`TradeTwoIdentityApprovalTest`：2/2 通过：

- 真实 `AuthenticationService` 认证 A/B。
- 真实 `SecuritySession` 切换。
- A 绑定并创建订单。
- A 提交。
- A 自审被拒。
- A 冒用 B operatorId 被拒。
- B 登录后待审核列表可见。
- B 审核成功，数据库记录 `approved_by=B`、`submitted_by=A`。
- A 再次切换后看到 `APPROVED`。
- 未绑定身份不能取得操作员。

`TradeOrderManagementTest` 覆盖退回、再编辑、再提交、再审核，以及退回审计原因。

### GUI E2E

- A 通过真实登录窗口进入。
- A 在“采购审核”页签点击审核通过，弹出审核意见，随后收到“审核人不能与制单人或提交人相同”。
- A 的订单仍为草稿。
- B 通过真实登录窗口进入。
- B 在“采购审核”看到待审核订单，点击审核通过。
- B 审核成功后采购列表显示审核人“商贸用户 2”。

截图：`10-approval-a.png`、`11-self-approve-rejected.png`、`12-approval-b.png`、`12-b-approved.png`。

## 6. 限制

- 退回修改按钮与对话框已实现，退回业务由 Service 测试覆盖；GUI E2E 主链路未执行退回后再由 A 重新提交。
- 没有单独“审核记录”页面；审核历史在订单详情中展示。

## 7. 结论

```text
独立审核页：PASS
待审核列表：PASS
审核通过：PASS（GUI）
自审拒绝：PASS（GUI + Service）
退回修改：PASS（Service + UI 入口）
退回留痕：PASS（审计）
职责分离：PASS
```
