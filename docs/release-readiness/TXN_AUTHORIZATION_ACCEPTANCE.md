# R1 — TXN 级授权完整业务链验收

日期：2026-11-02
结论：**核心授权链 PASS；跨进程“另一成员正在看时立即撤销”与真实打印 PDF 仍为 PARTIAL/NOT TESTED。**

## 1. 合成测试账本

`%TEMP%\Billing-R1-GUI\Billing`，由 `ReleaseReadinessFixture` 生成，明确为合成数据：

- ADMIN：identity 1 / member 1 / PIN 482913
- MEMBER-A：identity 2 / member 2 / PIN 246802
- MEMBER-B：identity 3 / member 3 / PIN 135724
- 账户：家庭共同账户（FAMILY）、管理员私人账户、MEMBER-A 私人账户、MEMBER-B 私人账户
- 账单：
  - `TXN-A-PRIVATE-101` ¥123.45（A，PRIVATE，2026-10-05）
  - `TXN-A-PRIVATE-102` ¥67.89（A，PRIVATE，2026-10-18）
  - `TXN-A-FAMILY-103` ¥50.00（A，FAMILY，2026-10-09）
  - `TXN-B-PRIVATE-104` ¥88.88（B，PRIVATE，2026-10-11）
  - `TXN-ADMIN-PRIVATE-105` ¥99.99（ADMIN，PRIVATE，2026-10-22）
- 初始 0 条授权。

## 2. 20 项验收矩阵

| # | 要求 | 结果 | 证据 |
| --- | --- | --- | --- |
| 1 | MEMBER-A 创建私人账单 | PASS（夹具） | 合成账本；创建走真实 Service |
| 2 | ADMIN 无授权不可见 | PASS | GUI 列表/报表/CSV；`TxnAuthorizationChainTest` |
| 3 | MEMBER-B 无授权不可见 | PASS | GUI 列表；Service 详情抛 AccessDenied |
| 4 | MEMBER-A 在 GUI 授权 MEMBER-B | PASS | `r1-02-grant-form.png`、`r1-03-member-a-granted.png`；DB grant |
| 5 | MEMBER-B 重新登录后可见 | PASS | `r1-04-member-b-list.png`；3 笔（102/104/103） |
| 6 | 列表 | PASS | 同上；分页“第 1-3 笔，共 3 笔” |
| 7 | 详情 | PASS | GUI 双击详情，`DETAIL_HAS_102=True`、`DETAIL_HAS_AMOUNT=True` |
| 8 | 关键词搜索 | PASS | `r1-05-member-b-search.png`；仅 102 |
| 9 | 日期/类型/分类/状态筛选 | PASS（Service）/ PARTIAL（GUI） | Service 测试覆盖四种筛选；GUI 未逐项点日期控件 |
| 10 | 统计与报表 | PASS | `r1-06-member-b-report.png`；10 月支出 ¥206.77 |
| 11 | CSV 导出 | PASS | 文件含 `206.77`，不含未授权的 123.45 |
| 12 | XLSX 导出 | PASS | 含明细 `TXN-A-PRIVATE-102`、`67.89` |
| 13 | 打印 | PARTIAL | `r1-07-member-b-print-preview.png` 预览成功；未生成真实 PDF |
| 14 | MEMBER-A 撤销授权 | PASS | `r1-08/09`；DB `revoked_at=2026-11-02 21:10:48` |
| 15 | B 当前页面立即失去访问 | PARTIAL | B 重新登录/刷新后立即失去；单进程单实例无法同时存在 A 与 B 会话 |
| 16 | 已打开详情不能继续显示 | PARTIAL | 详情监听 session clear / 本进程 permission change 会关闭；跨进程外部撤销未动态验证 |
| 17 | 缓存不能泄露旧数据 | PASS | 报表缓存键含 actor/session/revision；B 撤销后重载排除 |
| 18 | 退出重登仍不可见 | PASS | `r1-10/11/12`；搜索空、报表 ¥138.88 |
| 19 | ADMIN 不能绕过搜索/报表/导出/打印 | PASS（列表/报表/CSV GUI + Service） | `r1-13/14`；CSV 无 67.89/88.88；Service 详情拒绝 |
| 20 | 不同成员缓存不串用 | PASS | `ReportCenterViewModelCacheTest` + A/B/ADMIN 会话切换测试 |

## 3. 撤销后的实际结果

- B 列表：102 消失，104（自己的）与 103（家庭）保留。
- B 搜索 102：结果为“没有符合条件的账单”。
- B 报表：10 月支出从 ¥206.77 降为 ¥138.88。
- B CSV：不含 `67.89` / `206.77`，含 `138.88`。
- B XLSX：不含 `TXN-A-PRIVATE-102` / `67.89`。
- ADMIN：列表只有自己的 105 与家庭 103；报表/CSV 不含 A/B 私人金额。

## 4. 代码修复

本轮新增/修复：

- `SecuritySession.permissionGeneration()` / `notifyPermissionsChanged()` / `onPermissionChanged()`；
- `FamilyCenterController` grant/revoke 成功后通知权限变化；
- `TxnDetailDialog` 在 session clear / 权限变化时自动关闭；
- `TxnListController`、`DashboardController` 在权限变化时失效并重载；
- `ReportCenterController` 权限变化时重新加载；页签缓存比较 `analysisRevision`，旧缓存不再复用；
- `ReportCenterController` 导出前/写文件后双重检查 actor/generation/revision；失败时删除文件；
- `ReportPrintService` 打印按钮执行 `stillAuthorized` 校验；预览在权限变化时关闭；
- `PageController.onHide` + `PageLoader.notifyHidden` + Shell 生命周期，释放页面监听器。

## 5. 自动化测试

`TxnAuthorizationChainTest`：

- 无授权三人隔离；
- 授权后列表/详情/搜索/日期/类型/分类/报表/CSV；
- 撤销后列表/详情/搜索/报表/CSV；
- 压力：100 次列表刷新、100 次报表页签、50 次身份切换、50 次授权撤销、30 次 ERROR 重试。

结果：3/3 PASS。压力输出：

```
STRESS listRefresh=100 reportTabs=100 identitySwitch=50 grantRevoke=50 errorRetry=30
avgMs=1.66 p95Ms=2.07 maxMs=6.44 peakHeapMb=21
```

## 6. 未完成 / 限制

- 单进程单实例，无法同时让 A 与 B 处于登录状态；“A 撤销时 B 正打开详情”只能用外部 DB 修改模拟，本轮未做动态跨进程验证。
- 真实打印只验证预览，未生成 PDF。
- GUI 未逐项操作日期/类型/分类/状态筛选控件；Service 测试已覆盖查询语义。
- 合成账本由 Service 创建，不是通过 GUI 创建；GUI 操作只用于授权/撤销/查询/导出。
