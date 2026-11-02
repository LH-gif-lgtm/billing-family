# PHASE5-TRUST-CLOSURE P5 — 真实 Windows GUI / 故障验收记录

日期：2026-11-02
环境：Windows 11 10.0.26100，Java 21，1440×900，浅色主题，独立 `%TEMP%` 副本。

## 1. 验收脚本

| 脚本 | 用途 |
| --- | --- |
| `%TEMP%\billing-t1-gui\t1-gui.ps1` | 总览读取失败 + 重试 |
| `%TEMP%\billing-t1-gui\t1-list.ps1` | 账单列表读取失败 + 重试 |
| `%TEMP%\billing-t1-gui\t1-report.ps1` | 报表失败 + 导出/打印禁用 + 重试 |
| `%TEMP%\billing-t3-gui\t3-grant-revoke.ps1` | TXN 授权/撤销 |

故障注入：在临时副本中执行 `DROP VIEW v_txn_detail`，刷新页面后查询真实失败；随后从保存的 `sql` 重建视图，点“重新加载/查询/刷新”恢复。该注入只改变临时副本 schema，不改数据、不触碰真实账本。

## 2. 结果

### T1 总览（`Billing-2.1.0-Trust-GUI`，Phase 4 兼容副本）

| 断言 | 结果 |
| --- | --- |
| 正常显示 4 账户 / 145 账单 / 总资产 ¥130,615.40 | PASS |
| 失败后错误标题出现 | PASS |
| 失败后旧金额 `130,615.40` 不可见 | PASS |
| 失败后“重新加载”按钮存在 | PASS |
| 重试后金额恢复、错误标题消失 | PASS |

截图：`t1-01-dashboard-success.png`、`t1-02-dashboard-error.png`、`t1-03-dashboard-recovered.png`。

### T1 账单列表

| 断言 | 结果 |
| --- | --- |
| 正常分页 | PASS |
| 失败后旧行消失、页脚“读取失败，已隐藏上次结果” | PASS |
| 占位改为“暂时无法读取账单 / 重试” | PASS |
| 重试后分页恢复 | PASS |

截图：`t1-04-txnlist-success.png`、`t1-05-txnlist-error.png`、`t1-06-txnlist-recovered.png`。

### T1 报表 / 导出 / 打印

| 断言 | 结果 |
| --- | --- |
| 正常报表加载，导出 CSV 可用 | PASS |
| 失败后显示“报表读取失败” | PASS |
| 失败后导出 CSV / Excel / 打印 `IsEnabled=false` | PASS |
| 重试后报表恢复 | PASS |

截图：`t1-07-report-success.png`、`t1-08-report-error.png`、`t1-09-report-recovered.png`。

### T3 TXN 授权

| 断言 | 结果 |
| --- | --- |
| 资源下拉列出成员自己的 PRIVATE 账单 | PASS |
| 再次验证 PIN 后 grant 写入 | PASS |
| 撤销危险确认 + PIN 后 grant 置 `revoked_at` | PASS |
| 授权/撤销后页面计数刷新 | PASS |

截图：`t3-01-grant-ready.png`、`t3-02-grant-done.png`、`t3-03-revoke-confirm.png`、`t3-04-revoke-done.png`。

### T2 旧账本

- 原始 Phase 4 账本在 2.1.0 只显示「现金 635.00」；兼容副本显示 4 账户 / 145 账单 —— 既有截图 `v3-phase4-dashboard2.png`、`v3-phase4-accounts2.png`、`v3-phase4-report2.png` 仍有效。
- 本轮新增 CLI 修复副本，`check --full` 通过；未对该副本重新执行 GUI 截图（同构对照，不冒充独立 GUI 验收）。

## 3. 失败注入的真实性

- 不是修改 UI 假数据，也不是 Mock：视图被删除后，应用的真实 SQL 查询抛出 `no such table: v_txn_detail`。
- `UiErrors` 弹出“操作失败”模态框；脚本用 `WM_CLOSE` 关闭对话框后继续断言页面状态。
- 恢复视图后，应用的下一次查询重新编译并成功，证明不是重启或缓存“假装恢复”。

## 4. 未覆盖

- 磁盘 I/O 损坏、文件权限拒绝、连接池耗尽等底层故障未注入。
- T2 CLI 修复副本未做二次 GUI 截图。
- T3 撤销后被授权方的列表/详情/报表/CSV/XLSX/打印未逐项 GUI 点击；由自动化测试覆盖核心查询与报表汇总。
- 150% 大字体/深色主题下的错误状态未逐项截图；页面结构测试仍通过。

## 5. 结论

T1 的桌面失败/恢复路径和 T3 的 TXN 授权/撤销已完成真实 GUI 验收。T2 的 CLI 修复路径有真实 CLI 证据，GUI 行为沿用同构兼容副本证据。所有结论均按实际覆盖范围标注 PASS / PARTIAL。
