# PHASE5-TRUST-CLOSURE T3 — 账单级 TXN 授权 GUI 验收

日期：2026-11-02
结论：**TXN 授权/撤销 GUI PASS；被授权方跨模块 GUI 端到端 PARTIAL**

## 1. 实现

`FamilyCenterController.reload()` 在原有 ACCOUNT / BUDGET / SAVINGS_GOAL 资源后追加：

- 只列出**当前成员自己拥有**且 `visibility == PRIVATE` 的账单；
- 通过 `FamilySecurityRepository.access(TXN, id)` 校验 owner；
- 标签格式：`账单 · yyyy-MM-dd · 金额 · 备注`；
- 不列出其他成员的 PRIVATE 账单；
- 不列出 FAMILY / PERSONAL_SHARED 账单（无需额外授权）。

授权/撤销仍走既有 `FamilyCollaborationService.grant/revoke`：

- 只有 owner 能授权；
- 操作前必须再次验证当前成员 PIN；
- 撤销必须使用真实 grantId；
- 授权列表刷新后显示“当前有效授权”。

## 2. 真实 Windows GUI 证据

使用独立副本 `%TEMP%\Billing-2.1.0-T3-GUI\Billing`：

- 数据来自 `%TEMP%\Billing-2.1.0-F1-GUI` 的合成账本；
- 成员「验收成员」拥有 1 笔 PRIVATE 账单（`H6 私人`，¥33.00）；
- 测试前先把成员 2 的 PIN 重置为测试值（仅临时副本），并把历史授权置为已撤销。

流程与结果：

| 步骤 | 证据 | 结果 |
| --- | --- | --- |
| 成员登录 | 登录窗口选择「验收成员」→ PIN → 登录 | PASS |
| 家庭中心 → 隐私授权 | `t3-01-grant-ready.png` | 资源下拉出现 `账单 · 2026-11-01 · ¥33.00 · H6 私人`；被授权成员下拉为管理员 |
| 再次验证并授权 | 输入 PIN 后 grant 写入 | PASS；DB 新增 `privacy_grant(id=8, owner_member_id=2, grantee_identity_id=1, TXN, 5, revoked_at=NULL)` |
| 授权后页面 | `t3-02-grant-done.png` | “本人已授予 1 项授权” |
| 撤销 | 选中授权行 → 撤销所选授权 → 危险确认 → PIN | PASS；`revoked_at=2026-11-02 17:32:04` |
| 撤销后页面 | `t3-04-revoke-done.png` | “当前有效授权”为空，撤销按钮禁用 |

关键脚本输出：

```
GRANT_ENABLED=True
REVERIFY_SHOWN=True
GRANTS [... (8, 2, 1, 'TXN', 5, None)]
REVOKE_ENABLED=True
REVOKE_REVERIFY=True
GRANTS [... (8, 2, 1, 'TXN', 5, '2026-11-02 17:32:04')]
```

## 3. 跨模块失效验证（自动化）

`Phase4EIntelligenceUiTest.revokedGrantKeepsPrivateAmountsOutOfAdminScopes` 扩展：

授权生效后（grantee = 管理员）：

- `familyFinanceService.transactions(grantee, query)` 包含该 TXN；
- `ReportViewModel.selectMonth("2026-10")` 的汇总包含 `777.00`。

撤销后：

- `accessControlService.requireView(grantee, TXN, txnId)` 抛 `AccessDeniedException`；
- `familyFinanceService.transaction(grantee, txnId)` 抛 `AccessDeniedException`；
- 列表查询立即不再包含该 TXN（无旧缓存命中）；
- 报表汇总立即不再包含 `777.00`。

结果：`Phase4EIntelligenceUiTest` 28/28 PASS。

说明：

- CSV/XLSX 导出与打印都从同一 `ReportPackage` / `ReportViewModel` 授权查询构建，没有独立的第二套权限读取；
- 本轮没有在真实 GUI 中切换到被授权管理员后逐项点击列表、详情、报表、CSV、XLSX、打印；这部分是 **PARTIAL**，不能写成“GUI 全链路 PASS”。
- 既有 `ReportCenterController.exportReport` 在导出前再次读取当前会话身份并校验 generation；撤销后旧报表结果不会被继续交付。

## 4. 权限边界

- 管理员不会因为角色自动获得成员 PRIVATE 账单；必须由 owner 显式授权。
- 访客没有写权限；TXN 授权入口只对 `canWrite()` 身份可用。
- 授权/撤销都需要 `requireRecentVerification`（5 分钟窗口）；GUI 中通过“再次验证身份”对话框完成。
- 撤销后 `requireView` 立即拒绝；列表、详情、报表查询共用该授权链。
- 本次没有降低任何 PIN/PBKDF2/会话/可见性规则。

## 5. 限制

- GUI 脚本通过 UIA + 鼠标坐标操作；撤销确认框使用 UIA 按钮点击，已验证实际写入。
- 撤销后的 grantee GUI 全链路（列表/详情/报表/CSV/XLSX/打印）未逐项点击；由自动化测试覆盖核心查询与报表汇总。
- 未测试“授权后成员被停用/删除”等身份生命周期组合；既有 `SecuritySession` 清理与 `requireView` 逻辑不在本轮改动范围内。

## 6. 结论

T3 的“桌面 GUI 能对单笔 PRIVATE 账单授权/撤销，且服务端安全边界不被绕过”已达成。跨模块撤销失效在服务/报表层通过测试；完整 grantee GUI 端到端仍为 PARTIAL。
