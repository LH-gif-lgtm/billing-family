# P4_R3_SECURITY_REVIEW

## 1. Mimosa 独立扫描

```text
scanId: scan-2026-11-07T13-36-26.029Z-f06c4472417a
seal: sha256:9bcc9a7a9b9ccad526e6be878393df3a58452f8b02105c3e21eecd301190060f
findings: 0
依赖风险: 0 个受影响包（completion=completed）
```

## 2. Git Hook

提交前 Git Hook 返回 `scanner_enobufs`，未提供完整 Hook 结论。

- 不宣称 Hook 通过；
- 独立 Mimosa findings=0；
- Hook 完整覆盖未知，记录 `NOT_VERIFIED`。

## 3. SQL

- 应付/付款/应收/收款查询全部参数绑定。
- 订单号、供应商、客户、状态、日期、金额区间、分页均 `?`。
- 统一资金流水 CTE 为固定字面量，无运行时 SQL 拼接。
- 未使用 `String.format`/f-string 组装 SQL。
- 性能测试的固定 SQL 只存在测试代码，全部 PreparedStatement 参数绑定。

## 4. 身份与权限

- 付款/收款/核销由当前 Billing 会话绑定操作员。
- 页面不传 operatorId。
- 停用供应商/客户/资金账户拒绝。
- 跨供应商/跨客户核销拒绝。
- 未绑定/停用/冒用身份拒绝。
- 权限在 Service 层检查。

## 5. 资金安全

- 收款/付款/核销/冲正均事务化。
- 资金账户余额只由流水计算。
- 不允许 UI 修改余额。
- 冲正 GUI 未开放，降低误操作风险。
- 期初余额 `OPENING_BALANCE_UNCONFIRMED`。

## 6. 历史数据

- 未修改 23/25 账套。
- 未把 FC 现金费用转为供应商付款。
- 未虚构历史付款/期初。
- 未运行旧 MDB。

## 7. 结论

```text
SQL 注入：未发现
身份冒用：拒绝
停用主体：拒绝
跨主体核销：拒绝
资金余额 UI 修改：不存在
生产数据写入：无
独立 Mimosa：0
Git Hook：NOT_VERIFIED（scanner_enobufs）
```
