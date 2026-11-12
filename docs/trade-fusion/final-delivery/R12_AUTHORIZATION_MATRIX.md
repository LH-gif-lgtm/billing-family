# R12-04 授权读取契约与安全矩阵

## 端口

Purchase/Sales/Inventory/Settlement/Report/InventoryDecision + 新增 `VoucherReadPort`（列表/详情/导出）。
所有端口只接收 `BusinessQuery`，身份来自 `SessionStore.current()`；拒绝调用方传入 session/operatorId。

## 凭证契约

- 合成凭证 4 张（A/B 两仓，POSTED/REVERSED），借贷合计逐张相等，来源引用 `DEMO-PO/SO/AR` 真实业务单号。
- `VoucherSummary/Line/Detail` 不可变；无 COST 时金额为 null、来源为“受限业务单据”、`amountsMasked=true`，行摘要同样遮蔽。
- 导出独立要求 EXPORT；无 COST 导出金额为 “-”，不泄露来源。
- 仓库过滤在分页与统计前执行；未绑定操作员（operatorId<=0）拒绝。

## 12 类负例（VoucherSecurityTest，全部通过）

| # | 场景 | 结果 |
|---|---|---|
| 1 | 无会话 | NO_SESSION |
| 2 | 伪造 operatorId | MODULE_DENIED |
| 3 | 未绑定商贸操作员 | MODULE_DENIED |
| 4 | 无模块权限 | MODULE_DENIED |
| 5 | 无仓库权限 | WAREHOUSE_DENIED |
| 6 | 单仓查询另一仓 | WAREHOUSE_DENIED（分页 total 仅授权行） |
| 7 | 无 COST 读金额/来源 | 金额 null、来源遮蔽 |
| 8 | 无 EXPORT 导出 | EXPORT_DENIED |
| 9 | 同会话撤权 | 下一次调用 MODULE_DENIED |
| 10 | 分页 total 泄露 | total 为授权后数量（A=2/管理员=4） |
| 11 | 聚合泄露 | 无 COST 时无金额可用于合计 |
| 12 | 关联单号/错误信息泄露 | 来源遮蔽；错误消息不含凭证号 |

## 未覆盖

凭证 JavaFX 拒绝页面（当前由报表/权限页 Stage 覆盖撤权拒绝）；正式总账适配未实现（Gate 0）。
