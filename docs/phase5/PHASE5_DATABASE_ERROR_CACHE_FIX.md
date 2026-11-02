# PHASE5-TRUST-CLOSURE T1 — 数据库读取失败与旧快照处置

日期：2026-11-02
结论：**核心失败路径 PASS；异步竞态动态压测 PARTIAL（见第 5 节）**

## 1. 问题

读取失败时，总览与账单列表只弹出错误提示，却继续显示上一次成功查询的金额/行。用户会把旧金额误认为本次结果。报告页失败后导出/打印按钮仍保持可用。

## 2. 实现

### 2.1 查询状态

新增 `com.billing.ui.viewmodel.QueryState`：

`IDLE / LOADING / SUCCESS / EMPTY / ERROR / CANCELLED / STALE_SNAPSHOT`

`DashboardViewModel`、`TxnListViewModel` 暴露：

- `stateProperty()` / `state()`
- `lastSuccessAt()`
- `clearForError()` → `ERROR` + 清空快照，不推进最后成功时间
- `invalidate()` → `STALE_SNAPSHOT` + 清空快照

### 2.2 总览

`DashboardController.onShow()` 失败时：

- `viewModel.clearForError()`
- 清空指标卡、图表数据、最近账单、目标卡
- 清空两张饼图的标题（标题中含“本月支出合计 ¥x”，只清 data 会留下旧金额）
- 显示“暂时无法读取家庭财务数据”，提供“重新加载”按钮

### 2.3 账单列表

`TxnListViewModel.clearForError()`：

- 清空行、总数、页数
- 页脚显示“读取失败，已隐藏上次结果 / 本次查询失败，未显示旧数据 / 请检查数据库后重试”

`TxnListController`：

- 失败时占位内容改为“暂时无法读取账单”，动作改为“重试”
- 不再在失败后把占位内容重置为“还没有账单”（避免把错误说成空账本）

### 2.4 报告 / 导出 / 打印

`ReportCenterController`：

- 成功回调返回 `FAILED` / `NO_PERMISSION` 时先 `clearData()` 再 `setBusy(false)`，导出 CSV / Excel / 打印立即禁用
- 查询异常回调按同一顺序处置
- 取消查询同样清空结果并禁用导出/打印，避免用旧报表继续导出

## 3. 自动化测试

| 测试 | 结果 |
| --- | --- |
| `DashboardAndReportUiTest.clearForErrorHidesStaleDashboardAmounts` | PASS：SUCCESS → ERROR 清空卡片/账单，`lastSuccessAt` 不推进；重试恢复 SUCCESS；`invalidate()` 进入 STALE_SNAPSHOT |
| `TxnUiViewModelTest.listClearForErrorAndRecovery` | PASS：SUCCESS → ERROR 清空行，重试恢复；`invalidate()` 清空并进入 STALE_SNAPSHOT |
| `FamilyCollaborationUiTest`（T3 相关） | 5/5 PASS |
| 相关 UI 测试合计 | 10 + 24 + 5 + 6 = 45 tests，0 failures / 0 errors |

## 4. 真实 Windows GUI 证据

使用独立副本 `%TEMP%\Billing-2.1.0-Trust-GUI\Billing`，故障注入方式为**删除报告查询所依赖的视图 `v_txn_detail`**，随后恢复视图。该操作只改临时副本的 schema，不改数据。

| 场景 | 证据 | 结果 |
| --- | --- | --- |
| 总览正常 | `docs/screenshots/phase5-trust-closure/t1-01-dashboard-success.png` | 显示 4 个账户、145 笔账单的汇总（总资产 ¥130,615.40） |
| 总览读取失败 | `t1-02-dashboard-error.png` | 错误横幅出现；指标卡、图表、最近账单全部消失；UIA 断言旧金额 `130,615.40` 不可见；“重新加载”可见 |
| 总览重试恢复 | `t1-03-dashboard-recovered.png` | 金额恢复，错误横幅消失 |
| 账单列表正常 | `t1-04-txnlist-success.png` | 分页正常 |
| 账单列表读取失败 | `t1-05-txnlist-error.png` | 旧行消失；页脚显示读取失败；“暂时无法读取账单”占位 + “重试” |
| 账单列表重试恢复 | `t1-06-txnlist-recovered.png` | 分页与行恢复 |
| 报告正常 | `t1-07-report-success.png` | 报表加载，导出 CSV 可用 |
| 报告读取失败 | `t1-08-report-error.png` | “报表读取失败”；导出 CSV / Excel / 打印均禁用（UIA `IsEnabled=false`） |
| 报告重试恢复 | `t1-09-report-recovered.png` | 报表恢复 |

脚本输出关键行：

```
SUCCESS_AMOUNT=True
ERROR_SEEN=True
ERROR_AMOUNT_VISIBLE=False
ERROR_RETRY_BUTTON=True
RECOVERED_AMOUNT=True
AFTER_ERROR_TITLE=False
LIST_ERROR_SEEN=True
LIST_FIRST_PAGE_VISIBLE=False
LIST_RECOVERED=True
REPORT_ERROR_SEEN=True
ERROR_CSV_ENABLED=False ERROR_PRINT_ENABLED=False
REPORT_RECOVERED=True
```

## 5. 未完全覆盖 / 限制

- **异步竞态动态压测未完成**：报告页已有 `requestTicket` / `sectionTicket` / `SecuritySession.generation()` / actor 身份四重校验，旧任务回调会被丢弃；本轮通过代码审查确认该保护，但没有构造“旧请求晚于新请求返回”的毫秒级真实竞态测试。该项保持 **PARTIAL**，不得写成 PASS。
- 错误注入是“删除视图”的真实 SQL 读取失败，不是磁盘 I/O 损坏或文件权限失败；后者仍属于未测场景。
- 全局状态栏的“数据库正常 / 待确认账单 N 笔”来自启动期/外壳刷新，不会随单页读取失败同步失效；本轮未改动外壳状态栏。页面级金额/行/导出能力已按 T1 要求失效。
- 截图中的错误对话框由 `UiErrors` 弹出；GUI 脚本用 `WM_CLOSE` 关闭对话框后继续断言。

## 6. 结论

T1 的核心要求——失败进入 ERROR、隐藏旧金额、不推进最后成功时间、可重试恢复、导出/打印在失败时禁用——已在真实 Windows GUI 和自动化测试中通过。异步竞态压力测试仍为 PARTIAL，需在后续版本补齐。
