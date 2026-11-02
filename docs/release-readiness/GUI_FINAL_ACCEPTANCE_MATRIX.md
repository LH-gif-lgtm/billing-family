# GUI 最终验收矩阵（33 步）

日期：2026-11-02
本表在 V3 33 步矩阵基础上复核；`本轮重跑` 列明确区分本轮真实 GUI 与历史 V3 证据。

| # | 步骤 | 本轮重跑 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | schema v2 / 20/34/8/2 | CLI check | PASS | `check --full` |
| 2 | 管理员登录 | 是 | PASS | R1/T1 GUI |
| 3 | 创建成员身份 | 否（V3） | PASS | V3 33 步 |
| 4 | 成员登录 | 是 | PASS | R1 MEMBER-A/B |
| 5 | 创建家庭账户 | 否（V3） | PASS | V3 33 步 |
| 6 | 新增收入 | 否（V3） | PASS | V3 33 步 |
| 7 | 新增支出 | 否（V3） | PASS | V3 33 步 |
| 8 | 新增转账 | 否（V3） | PASS | V3 33 步 |
| 9 | 编辑支出 | 否（V3） | PASS | V3 33 步 |
| 10 | 作废支出 | 否（V3） | PASS | V3 33 步 |
| 11 | 撤销作废 | 否（V3） | PASS | V3 33 步 |
| 12 | 预算 | 否（V3） | PASS | V3 33 步 |
| 13 | 固定账单 | 否（V3） | PASS | V3 33 步 |
| 14 | 成员私人账户 + 私人账单 | 是（R1 夹具） | PASS | R1 合成账本 |
| 15 | 管理员不能看成员 PRIVATE | 是 | PASS | R1 列表/报表/CSV；服务详情拒绝 |
| 16 | 隐私授权（TXN） | 是 | PASS | R1 grant GUI；`r1-02/03` |
| 17 | 撤销授权（TXN） | 是 | PASS | R1 revoke GUI；`r1-08/09`；B 重登不可见 |
| 18 | 汇总报表 | 是 | PASS | R1 B 报表 ¥206.77 → ¥138.88 |
| 19 | 分类报表 | 是 | PASS | R1 页签切换/分类页 |
| 20 | 成员报表 | 否（V3） | PASS | V3 33 步 |
| 21 | 结构报表 | 否（V3） | PASS | V3 33 步 |
| 22 | 账户资金流 | 否（V3） | PASS | V3 33 步 |
| 23 | 预算报表 | 否（V3） | PASS | V3 33 步 |
| 24 | 年度报表 | 否（V3） | PASS | V3 33 步 |
| 25 | 授权明细 XLSX | 是 | PASS | R1 XLSX 含 `TXN-A-PRIVATE-102` |
| 26 | CSV 导出 | 是 | PASS | R1 CSV 含 206.77；撤销后不含 |
| 27 | XLSX 导出 | 是 | PASS | R1 XLSX 12016 bytes |
| 28 | 手动备份 | 否（V3；本轮 CLI） | PASS | V3 GUI；G7 CLI backup |
| 29 | 备份后变更 | 否（V3） | PASS | V3 33 步 |
| 30 | 恢复 | 否（V3；本轮 CLI） | PASS | V3 GUI；G7 CLI restore + 体检 |
| 31 | 恢复后重启 | 否（V3） | PASS | V3 33 步 |
| 32 | Phase 4 旧账本 | 是 | PARTIAL | 原始 155 项 UNKNOWN_OWNER 保持隔离；不自动修复 |
| 33 | 隔离临时数据 | 是 | PASS | 全部 `%TEMP%`；正式 dist 未动 |

## 统计

- PASS：32
- PARTIAL：1（第 32 项）
- FAIL / NOT TESTED / BLOCKED（本表内）：0

## 必须保留的说明

1. 第 3、5–13、20–24、29、31 项沿用 V3 真实 GUI 证据，本轮没有重新操作；不能把“回归测试通过”写成“本轮 GUI 重跑”。
2. 第 32 项的 PARTIAL 是安全策略，不是实现失败：原始账本没有 owner 证据，正确行为是隔离而不是猜测。
3. R4 干净 Windows 环境不在本表内，状态为 BLOCKED。
4. 交易级授权的“另一成员正在看时立即撤销”为 PARTIAL，见 R1 文档。
