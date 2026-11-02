# PHASE5 FINAL GUI 33-STEP ACCEPTANCE（F1）

> 日期：2026-11-02
> 候选：`%TEMP%\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing`（修复后、真实 EXE）
> 数据：`%TEMP%\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing\data`，全部合成数据
> 结论：**关键记账链 PASS；完整 33 步仅 PARTIAL。**

## 1. 执行方式

- **GUI**：真实 Windows 窗口、真实 UIA/键盘/鼠标操作；
- **GUI-辅助**：真实窗口，但模态对话框无 UIA 子节点，使用对话框截图定位按钮坐标并二次确认结果；
- **Service**：合成数据前置条件或权限隔离由服务/测试证明，不冒充 GUI；
- **NOT TESTED**：未执行，不写成 PASS。

## 2. 33 步矩阵

| # | 步骤 | 证据 | 状态 |
| ---: | --- | --- | --- |
| 1 | 启动 Billing.exe | `f6-final-candidate-login.png`；窗口标题「家庭成员登录」 | PASS |
| 2 | 首次初始化 / schema v2 | CLI `initdb`、`check --full`：20/34/8/2，结构指纹一致 | PASS |
| 3 | 管理员登录 | 真实 UIA PIN 登录，进入「家庭账本 — Billing」 | PASS |
| 4 | 错误凭据 | 本轮未重复点击；既有登录安全测试覆盖 | PARTIAL |
| 5 | 打开首页 | `f3-session-admin-dashboard.png`，总览/导航/本月概览 | PASS |
| 6 | 创建家庭成员 | `f1.F1Seed` 合成，非 GUI 点击 | PARTIAL |
| 7 | 普通成员/访客登录 | 访客 D 真实 GUI 登录 | PARTIAL（仅访客 GUI） |
| 8 | 创建家庭账户 | 合成数据前置；服务层创建 | PARTIAL |
| 9 | 创建私人账户 | 合成数据前置；服务层创建 | PARTIAL |
| 10 | 新增收入 | 真实表单：收入 500，家庭银行卡，工资 | PASS |
| 11 | 新增支出 | 真实表单：支出 150.50，家庭现金，买菜 | PASS |
| 12 | 转账 | 本轮未做 GUI 转账；既有服务测试 | NOT TESTED |
| 13 | 编辑账单 | 99 → 199，保存后列表显示 `-￥199.00` | PASS |
| 14 | 查看详情 | `f1-17-txn-detail.png`，金额/轨迹/时间正确 | PASS |
| 15 | 作废账单 | 作废原因对话框 → 作废；DB 状态 `VOID` | PASS（GUI-辅助） |
| 16 | 撤销作废 | 状态筛选「全部（含已作废）」→ 撤销 → DB 恢复 `NORMAL` | PASS（GUI-辅助） |
| 17 | 搜索 | 关键词「F1 GUI午餐」→ 第 1-1 笔，共 1 笔 | PASS |
| 18 | 筛选 | 状态筛选、分页、重置真实操作 | PASS |
| 19 | 管理员查看家庭公开数据 | 报表收入 12,500 / 支出 2,426.50 / 结余 10,073.50 | PASS |
| 20 | 管理员不能看成员 PRIVATE | 报表/账户合计不含 B/C 私人 33/44；服务权限测试 | PASS（Service+报表） |
| 21 | 授权/撤销后可见性 | 既有 H6/安全测试；本轮未做家庭中心 GUI 点击 | PARTIAL |
| 22 | 打开财务报表中心 | `f1-22-report-overview.png` | PASS |
| 23 | 分类分析 | `f1-24-report-tab-01-category.png` | PASS |
| 24 | 成员分析 | `f1-24-report-tab-02-member.png` | PASS |
| 25 | 结构分析 | `f1-24-report-tab-03-structure.png`，固定 2,000 / 弹性 426.50 | PASS |
| 26 | 账户分析 | `f1-24-report-tab-04-account.png` | PASS |
| 27 | 预算分析 | `f1-24-report-tab-05-budget.png` | PASS |
| 28 | 年度报告 | `f1-24-report-tab-06-annual.png` | PASS |
| 29 | 更换统计期间 | 上一期 → `f1-23-report-previous-period.png` → 回到本期 | PASS |
| 30 | 更换比较期 | 默认「较上一期」；本轮未切换比较模式 | PARTIAL |
| 31 | 导出 CSV | 真实点击，`报表_20261102_092616.csv` 5,623 bytes | PASS |
| 32 | 导出 XLSX | 真实点击，`报表_20261102_092624.xlsx` 12,445 bytes，8 Sheet | PASS |
| 33 | 打印预览 / 作废恢复链 | `f1-27-print-preview.png` 6 页；备份/恢复未点击 | PARTIAL |

## 3. 关键金额一致性

同一时刻屏幕、CSV、XLSX、PDF：

| 项 | 值 |
| --- | --- |
| 收入 | ￥12,500.00 |
| 支出 | ￥2,426.50（2,000 固定 + 426.50 非固定） |
| 结余 | ￥10,073.50 |
| 储蓄率 | 80% |
| 账户合计 | 银行卡 30,500；家庭现金 650.50；管理员私房钱 423；默认现金 0 |

CSV 5,623 bytes，XLSX 12,445 bytes；XLSX 8 个 Sheet：财务总览、分类统计、成员统计、结构分析、账户资金流、预算分析、年度趋势、账单明细。

## 4. 真实 GUI 限制

1. 作废原因对话框自身 HWND 的 UIA 子节点为 0；「作废」按钮通过对话框截图定位坐标点击，随后用 DB 状态 `VOID`/`NORMAL` 二次确认。
2. 部分模态对话框会阻塞 UIA `InvokePattern`，因此「详情」「作废」「备份」使用鼠标点击，不用 Invoke。
3. 账号创建、成员切换、手动备份/恢复、访客写拒绝未在本轮全部点击完成，按 PARTIAL/NOT TESTED 保留。
4. 自动备份提示框在首次进入时出现，已作为真实状态捕获并关闭；手动备份仍未完成。

## 5. 结论

**F1 PARTIAL。** 真实 GUI 已覆盖登录、记账新增/编辑、详情、作废/撤销、搜索、七个报表页签、期间切换、CSV/XLSX、打印预览；但成员/账户创建、成员切换、手动备份/恢复、转账、访客写拒绝仍是服务级或未测，不能写成 33 步 GUI 全部 PASS。
