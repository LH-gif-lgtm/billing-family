# A5 — 关键业务真实 GUI 验收

时间：2026-11-03
候选：最终候选复制目录 `%TEMP%\Billing-A5-Audit\Billing`
账本：A1 独立合成账本（3 身份、4 账户、5 账单）

## 1. 本轮真实执行

| # | 流程 | 结果 | 证据 |
| --- | --- | --- | --- |
| 1 | 管理员/成员登录 | PASS | A5 脚本，成员 B 登录 |
| 2 | 成员登录 | PASS | B PIN 135724 |
| 3 | 搜索 102 | PASS | `B_SEARCH_102=True`，104 不出现 |
| 4 | 查看详情 | PASS | `DETAIL_OPEN=True`、金额 67.89 |
| 5 | 报表统计 | PASS | 支出 ¥206.77 |
| 6 | 导出 CSV | PASS | 含 206.77/67.89 |
| 7 | 导出 XLSX | PASS | 含 TXN-A-PRIVATE-102 |
| 8 | 打印预览 | PASS | `PRINT_SCOPE_DIALOG=True`、`PRINT_PREVIEW=True` |
| 9 | A 撤销授权 | PASS | GUI 撤销 + PIN；DB revoked_at |
| 10 | 撤销后 B 重登 | PASS | 102 消失、搜索空、报表 ¥138.88 |
| 11 | 撤销后 CSV | PASS | 不含 67.89/206.77 |
| 12 | 撤销后 XLSX | PASS | 不含 102/67.89 |
| 13 | 管理员不能看成员 PRIVATE | PASS（测试） | `TxnAuthorizationChainTest` |

## 2. 未在本轮 GUI 执行

- 新增收入
- 新增支出
- 编辑账单
- 转账
- 作废/撤销作废
- 创建 PRIVATE 账户/账单（A1 账本由 Service 夹具创建）
- 备份/恢复 GUI（A3 用 CLI）
- 恢复后重启
- 恢复后数据保留

这些由既有自动化测试覆盖，但**本轮没有真实 GUI 点击**，不能写成本轮 PASS。

## 3. 观察

- 首次启动自动备份提示会短暂覆盖右下角，等待其消失后操作稳定；这不是功能缺陷。
- 撤销后报表/导出立即按新权限计算，未发现旧缓存。

## 4. 判定

授权/撤销/报表/导出/打印核心隐私链 **PASS**；完整 20 步 GUI **PARTIAL**（缺少新增/编辑/转账/作废/备份恢复的 GUI 操作）。
